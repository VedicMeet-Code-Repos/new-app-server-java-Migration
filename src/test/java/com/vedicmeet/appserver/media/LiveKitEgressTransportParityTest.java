package com.vedicmeet.appserver.media;

import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.*;
import com.google.protobuf.Message;
import com.google.protobuf.util.JsonFormat;
import io.livekit.server.EgressServiceClient;
import livekit.LivekitEgress;
import okhttp3.*;
import okio.Buffer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.*;
import java.util.regex.Pattern;
import java.util.stream.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Real SDK serialization and auth, with HTTP intercepted before DNS/socket I/O. */
class LiveKitEgressTransportParityTest {
    static final ObjectMapper MAPPER=new ObjectMapper();
    static final JsonNode ROOT;
    static {try(var in=LiveKitEgressTransportParityTest.class.getResourceAsStream("/livekit-transport-node-735a12d.json")){
        ROOT=MAPPER.readTree(Objects.requireNonNull(in));
    }catch(Exception failure){throw new ExceptionInInitializerError(failure);}}
    static Stream<JsonNode> cases(){return StreamSupport.stream(ROOT.path("cases").spliterator(),false);}
    @ParameterizedTest(name="{index}") @MethodSource("cases")
    void actualSdkHttpRequestResponseAndStopClassificationMatchSource(JsonNode c)throws Exception {
        assertEquals("2.15.4",ROOT.path("versions").path("sdk").asText());
        assertEquals("1.46.6",ROOT.path("versions").path("protocol").asText());assertEquals(34,ROOT.path("cases").size());
        Rig rig=new Rig(c);
        try {
            rig.before=System.currentTimeMillis();Object result=null;
            if(c.path("threw").asBoolean())assertThrows(RuntimeException.class,()->rig.invoke(),c.path("name").asText());
            else result=assertDoesNotThrow(()->rig.invoke(),c.path("name").asText());
            rig.after=System.currentTimeMillis();
            if(!c.path("threw").asBoolean())assertEquals(canonical(c.path("result")),canonical(MAPPER.valueToTree(result)),c.path("name").asText());
            assertEquals(c.path("requests").size(),rig.requests.size(),c.path("name").asText());
            for(int i=0;i<rig.requests.size();i++){
                ObjectNode actual=rig.requests.get(i);if("start".equals(c.path("op").asText()))rig.normalizeRuntimeFilename(actual.path("request"));
                assertEquals(canonical(c.path("requests").get(i)),canonical(actual),c.path("name").asText());
            }
        }finally {rig.client.dispatcher().executorService().shutdownNow();rig.client.connectionPool().evictAll();}
    }
    @Test void enabledProviderMustReuseOneSdkClientInsteadOfConstructingOnePerCall()throws Exception {
        var p=provider();
        try{assertTrue(p.egress()==p.egress(),"Source wrapper owns one client; repeated calls must not allocate independent pools");}
        finally {p.close();}
    }
    @Test void concurrentClientAcquisitionCreatesExactlyOneManagedClientAndCloseIsIdempotent()throws Exception {
        var p=spy(provider());var client=new OkHttpClient.Builder().addInterceptor(chain->{
            throw new AssertionError("Client initialization must not execute HTTP");}).build();
        doReturn(client).when(p).newEgressHttpClient();
        ExecutorService pool=Executors.newFixedThreadPool(8);
        try{
            var ready=new CountDownLatch(1);List<Future<EgressServiceClient>> calls=new ArrayList<>();
            for(int i=0;i<32;i++)calls.add(pool.submit(()->{ready.await();return p.egress();}));
            ready.countDown();var same=calls.get(0).get(10,TimeUnit.SECONDS);
            for(var call:calls)assertSame(same,call.get(10,TimeUnit.SECONDS));
            verify(p,times(1)).newEgressHttpClient();assertEquals(0,client.dispatcher().runningCallsCount());
            p.close();p.close();assertTrue(client.dispatcher().executorService().isShutdown());assertFalse(p.isReady());
            assertEquals("LIVEKIT_NOT_CONFIGURED",assertThrows(IllegalStateException.class,p::egress).getMessage());
        }finally{pool.shutdownNow();p.close();client.dispatcher().executorService().shutdownNow();client.connectionPool().evictAll();}
    }
    @Test void disabledProviderDoesNotConstructClientEvenForDirectAcquisitionOrEmptyStop() {
        var p=spy(new LiveKitServerProvider(false,"http://127.0.0.1:1","synthetic-key","synthetic-secret",10,"","","",""));
        try{
            assertEquals("LIVEKIT_NOT_CONFIGURED",assertThrows(IllegalStateException.class,p::egress).getMessage());
            assertThrows(IllegalStateException.class,()->p.stopRecording(""));verify(p,never()).newEgressHttpClient();
        }finally{p.close();}
    }
    @Test void managedClientDeadlineAndRetryPolicyAreExplicitWithoutSendingRequest() {
        var p=provider();var client=p.newEgressHttpClient();
        try{
            assertEquals(60000,client.callTimeoutMillis());assertEquals(60000,client.connectTimeoutMillis());
            assertEquals(60000,client.readTimeoutMillis());assertEquals(60000,client.writeTimeoutMillis());
            assertFalse(client.retryOnConnectionFailure());assertEquals(0,client.dispatcher().runningCallsCount());
        }finally{p.close();client.dispatcher().executorService().shutdownNow();client.connectionPool().evictAll();}
    }
    @Test void oversizedErrorFailsClosedInsteadOfTreatingUnboundedMessageAsCompletion()throws Exception {
        ObjectNode spec=MAPPER.createObjectNode().put("op","stop").put("id","EG_TEST").put("status",500)
                .put("raw","{\"msg\":\"EGRESS_COMPLETE"+"x".repeat(17000)+"\"}");
        Rig rig=new Rig(spec);
        try{
            var failure=assertThrows(IllegalStateException.class,rig::invoke);
            assertEquals("LIVEKIT_STOP_RECORDING_FAILED_HTTP_500",failure.getMessage());assertNull(failure.getCause());
            assertEquals(1,rig.requests.size());
        }finally{rig.client.dispatcher().executorService().shutdownNow();rig.client.connectionPool().evictAll();}
    }
    static LiveKitServerProvider provider(){
        JsonNode c=ROOT.path("creds");return new LiveKitServerProvider(true,"http://127.0.0.1:1",c.path("apiKey").asText(),c.path("apiSecret").asText(),10,
                c.path("access").asText(),c.path("secret").asText(),c.path("region").asText(),c.path("bucket").asText());
    }
    static final class Rig {
        final JsonNode spec;final List<ObjectNode> requests=new ArrayList<>();
        final OkHttpClient client;final LiveKitServerProvider provider;long before,after;
        Rig(JsonNode spec){
            this.spec=spec;client=new OkHttpClient.Builder().addInterceptor(this::intercept).build();
            var sdk=EgressServiceClient.Companion.createClient("http://127.0.0.1:1",ROOT.path("creds").path("apiKey").asText(),
                    ROOT.path("creds").path("apiSecret").asText(),()->client);
            provider=spy(provider());doReturn(sdk).when(provider).egress();
        }
        Object invoke(){return switch(spec.path("op").asText()){
            case "start"->provider.startRecording(spec.path("room").asText(),spec.hasNonNull("session")?spec.path("session").asText():null,spec.path("video").asBoolean());
            case "list"->provider.activeRecordings(spec.hasNonNull("room")?spec.path("room").asText():null);
            case "stop"->provider.stopRecording(spec.hasNonNull("id")?spec.path("id").asText():null);
            default->throw new IllegalStateException("Unexpected synthetic operation");};}
        Response intercept(Interceptor.Chain chain)throws IOException {
            Request request=chain.request();assertEquals("127.0.0.1",request.url().host());assertEquals(1,request.url().port());
            String method=request.url().pathSegments().get(request.url().pathSize()-1);
            Buffer bytes=new Buffer();Objects.requireNonNull(request.body()).writeTo(bytes);
            byte[] data=bytes.readByteArray();Message body=switch(method){
                case "StartRoomCompositeEgress"->LivekitEgress.RoomCompositeEgressRequest.parseFrom(data);
                case "ListEgress"->LivekitEgress.ListEgressRequest.parseFrom(data);
                case "StopEgress"->LivekitEgress.StopEgressRequest.parseFrom(data);
                default->throw new AssertionError("Unexpected SDK RPC");};
            ObjectNode recorded=MAPPER.createObjectNode().put("path",request.url().encodedPath()).put("method",request.method());
            recorded.set("request",MAPPER.readTree(JsonFormat.printer().alwaysPrintFieldsWithNoPresence().print(body)));
            String auth=request.header("Authorization");recorded.put("authorizationPresent",auth!=null);
            try{
                assertNotNull(auth,"Missing SDK authorization");assertTrue(auth.startsWith("Bearer "),"Unexpected SDK authorization scheme");
                String[] parts=auth.substring(7).split("\\.");assertEquals(3,parts.length);
                JsonNode header=MAPPER.readTree(Base64.getUrlDecoder().decode(parts[0])),claims=MAPPER.readTree(Base64.getUrlDecoder().decode(parts[1]));
                assertEquals("HS256",header.path("alg").asText());
                Mac mac=Mac.getInstance("HmacSHA256");mac.init(new SecretKeySpec(ROOT.path("creds").path("apiSecret").asText().getBytes(StandardCharsets.UTF_8),"HmacSHA256"));
                assertTrue(MessageDigest.isEqual(mac.doFinal((parts[0]+"."+parts[1]).getBytes(StandardCharsets.US_ASCII)),Base64.getUrlDecoder().decode(parts[2])),"Invalid SDK authorization signature");
                assertEquals(ROOT.path("creds").path("apiKey").asText(),claims.path("iss").asText());
                recorded.put("recordGrant",claims.path("video").path("roomRecord").asBoolean());
            }catch(java.security.GeneralSecurityException failure){throw new AssertionError("SDK test signature check failed");}
            // Deliberately never store/log the header or JWT itself.
            requests.add(recorded);
            if(spec.has("io"))throw new IOException(spec.path("io").asText());
            int status=spec.has("status")?spec.path("status").asInt():200;
            String contentType=status==200?"application/protobuf":spec.path("contentType").asText("application/json");
            byte[] response=status==200?Base64.getDecoder().decode(spec.path("responseBinary").asText()):
                    (spec.has("raw")?spec.path("raw").asText():spec.path("error").toString()).getBytes(StandardCharsets.UTF_8);
            return new Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(status).message("Synthetic response")
                    .header("Content-Type",contentType).body(ResponseBody.create(MediaType.parse(contentType),response)).build();
        }
        void normalizeRuntimeFilename(JsonNode request){
            String session=spec.hasNonNull("session")?spec.path("session").asText():null;
            String prefix=session==null||session.isEmpty()?spec.path("room").asText():session,extension=spec.path("video").asBoolean()?"mp4":"ogg";
            List<JsonNode> files=new ArrayList<>();if(request.has("file"))files.add(request.get("file"));request.path("fileOutputs").forEach(files::add);
            assertFalse(files.isEmpty(),"Source expects an encoded output");
            var pattern=Pattern.compile(Pattern.quote("recordings/"+prefix+"-")+"([0-9]+)\\."+extension);
            for(var file:files){var match=pattern.matcher(file.path("filepath").asText());assertTrue(match.matches(),"Unexpected source recording key");
                long timestamp=Long.parseLong(match.group(1));assertTrue(timestamp>=before&&timestamp<=after,"Recording key must use the request's current millisecond instant");
                ((ObjectNode)file).put("filepath","recordings/"+prefix+"-"+ROOT.path("clock").asLong()+"."+extension);
            }
        }
    }
    static JsonNode canonical(JsonNode node){
        if(node.isNumber())return DecimalNode.valueOf(node.decimalValue().stripTrailingZeros());
        if(node.isObject()){var result=MAPPER.createObjectNode();node.fields().forEachRemaining(e->result.set(e.getKey(),canonical(e.getValue())));return result;}
        if(node.isArray()){var result=MAPPER.createArrayNode();node.forEach(v->result.add(canonical(v)));return result;}return node;
    }
}
