package com.vedicmeet.appserver.media;

import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.*;
import com.google.protobuf.Descriptors.*;
import com.mongodb.client.*;
import com.vedicmeet.appserver.config.AppConstants;
import com.vedicmeet.appserver.config.JacksonConfig;
import com.vedicmeet.appserver.consultant.ConsultantRecordingService;
import livekit.LivekitEgress;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.http.converter.json.Jackson2ObjectMapperBuilder;
import org.springframework.test.util.ReflectionTestUtils;
import org.mockito.ArgumentCaptor;

import java.util.*;
import java.util.concurrent.*;
import java.util.stream.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Real pinned protocol messages + source callbacks; model/provider I/O is synthetic, not native proof. */
class LiveKitEgressProtocolParityTest {
    static final ObjectMapper MAPPER;
    static final JsonNode ROOT;
    static {
        var builder=Jackson2ObjectMapperBuilder.json();new JacksonConfig().mongoJsonCustomizer().customize(builder);MAPPER=builder.build();
        try(var in=LiveKitEgressProtocolParityTest.class.getResourceAsStream("/livekit-egress-node-735a12d.json")){
            ROOT=MAPPER.readTree(Objects.requireNonNull(in));
        }catch(Exception failure){throw new ExceptionInInitializerError(failure);}
    }
    static Stream<JsonNode> cases(){return StreamSupport.stream(ROOT.path("cases").spliterator(),false);}
    static JsonNode named(String name){return cases().filter(c->name.equals(c.path("name").asText())).findFirst().orElseThrow();}
    static Document projected(JsonNode c)throws Exception {
        var provider=new LiveKitServerProvider(true,"wss://provider.test.invalid","synthetic-key","synthetic-signing-secret",10,
                "synthetic-access","synthetic-storage-secret","ap-south-1","test-bucket");
        var info=LivekitEgress.EgressInfo.parseFrom(Base64.getDecoder().decode(c.path("binary").asText()));
        return ReflectionTestUtils.invokeMethod(provider,"document",info);
    }
    @Test void sourceDefaultsAndRequestsMustSurviveSdkProjection()throws Exception {
        assertEquals("735a12d3fe1001453d4e97cc58448fa77a7cd2f1",ROOT.path("sourceCommit").asText());
        assertEquals("2.15.4",ROOT.path("versions").path("livekit-server-sdk").asText());
        assertEquals("1.46.6",ROOT.path("versions").path("@livekit/protocol").asText());
        assertEquals(284,ROOT.path("cases").size());assertEquals(305,ROOT.path("schema").size());
        assertAll(Stream.of("defaults","metadata-and-large-int64","request:roomComposite:file","deprecated-file-result")
                .map(name->(org.junit.jupiter.api.function.Executable)()->{
                    var c=named(name);assertEquals(canonical(c.path("safeWire")),canonical(MAPPER.valueToTree(projected(c))),name);
                }));
    }
    @Test void dockerLockedGenericEgressAndAudioFieldsMustNotBeLostByTheOlderJavaSdk() {
        assertAll(Stream.of("field:livekit.AudioConfig.capture_all","field:livekit.StartEgressRequest.room_name")
                .map(name->(org.junit.jupiter.api.function.Executable)()->{
                    var c=named(name);assertEquals(canonical(c.path("safeWire")),canonical(MAPPER.valueToTree(projected(c))),name);
                }));
    }
    @Test void uriNormalizationMustKeepSourcePercentWhitespaceAndS3Rules() {
        assertAll(Stream.of("result:percent","result:space","result:s3-empty","result:s3-newline","request:roomComposite:file")
                .map(name->(org.junit.jupiter.api.function.Executable)()->{
                    var c=named(name);var f=new Fixture(projected(c));var result=f.service.startRoute(f.actor,input());
                    assertEquals(c.path("start").path("status").asInt(),result.status(),name);
                    var written=ArgumentCaptor.forClass(Document.class);verify(f.waitlists).updateOne(any(Bson.class),written.capture());
                    var expected=c.path("start").path("updates").get(0).path("update").path("$set");
                    var set=written.getValue().get("$set",Document.class);
                    assertEquals(expected.has("recordingUrl"),set.containsKey("recordingUrl"),name+" field presence");
                    if(expected.has("recordingUrl"))assertEquals(expected.get("recordingUrl"),MAPPER.valueToTree(set.get("recordingUrl")),name);
                }));
    }
    @ParameterizedTest(name="{index}") @MethodSource("cases")
    void actualSdkUrlGetterShapeIsNotConfusedWithFlattenedPublicJson(JsonNode c)throws Exception {
        JsonNode view=MAPPER.valueToTree(LiveKitEgressProjection.sourceAccessors(projected(c)));
        var actual=MAPPER.createObjectNode();
        getter(actual,"fileLocation",view,"fileResults",0,"location");getter(actual,"fileName",view,"fileResults",0,"filename");
        getter(actual,"resultLocation",view,"result","value","location");getter(actual,"resultName",view,"result","value","filename");
        getter(actual,"requestFile",view,"request","value","file","filepath");getter(actual,"requestFileOutputs",view,"request","value","fileOutputs",0,"filepath");
        assertEquals(c.path("sdkUrlGetters"),actual,c.path("name").asText());
    }
    static void getter(ObjectNode out,String name,JsonNode value,Object... path){
        for(Object key:path){if(value==null)return;value=key instanceof Integer index?value.get(index):value.get(String.valueOf(key));}
        if(value!=null)out.set(name,value);
    }
    @ParameterizedTest(name="{index}") @MethodSource("cases")
    void sdkJsonMatchesActualNodeProtocolExceptExplicitSecretRedactions(JsonNode c)throws Exception {
        assertEquals(canonical(c.path("safeWire")),canonical(MAPPER.valueToTree(projected(c))),c.path("name").asText());
    }
    @ParameterizedTest(name="{index}") @MethodSource("cases")
    void startCallbackMatchesSourceEnvelopeAndWrites(JsonNode c)throws Exception {
        var f=new Fixture(projected(c));long before=System.currentTimeMillis();
        var result=f.service.startRoute(f.actor,input());long after=System.currentTimeMillis();
        assertEquals(c.path("start").path("status").asInt(),result.status());
        assertEquals(canonical(c.path("start").path("safeBody")),canonical(MAPPER.valueToTree(result.body())),c.path("name").asText());
        assertUpdate(c.path("start").path("updates"),f,before,after);
        verify(f.waitlists).find(any(Bson.class)); // Node 554e0d9 loads the waitlist first, to pick the egress identities
    }
    @ParameterizedTest(name="{index}") @MethodSource("cases")
    void stopCallbackMatchesSourceEnvelopeAndWrites(JsonNode c)throws Exception {
        var f=new Fixture(projected(c));var input=new LinkedHashMap<>(input());input.put("egressId","EG_TEST");
        var result=f.service.stopRoute(f.actor,input);
        assertEquals(c.path("stop").path("status").asInt(),result.status());
        assertEquals(canonical(c.path("stop").path("safeBody")),canonical(MAPPER.valueToTree(result.body())),c.path("name").asText());
        assertUpdate(c.path("stop").path("updates"),f,0,Long.MAX_VALUE);
        var filter=ArgumentCaptor.forClass(Bson.class);verify(f.waitlists).find(filter.capture());
        assertEquals(c.path("stop").path("queries").get(0).path("filter"),MAPPER.valueToTree(filter.getValue()));
        var projection=ArgumentCaptor.forClass(Bson.class);verify(f.query).projection(projection.capture());
        assertEquals(c.path("stop").path("queries").get(0).path("projection"),MAPPER.valueToTree(projection.getValue()));
    }
    static void assertUpdate(JsonNode expected,Fixture f,long before,long after){
        var filter=ArgumentCaptor.forClass(Bson.class);var update=ArgumentCaptor.forClass(Document.class);
        verify(f.waitlists,times(expected.size())).updateOne(filter.capture(),update.capture());
        var rows=MAPPER.createArrayNode();
        for(int i=0;i<update.getAllValues().size();i++){
            Document written=update.getAllValues().get(i);ObjectNode json=MAPPER.valueToTree(written);
            if(written.get("$push") instanceof Document push&&push.get("recordings") instanceof Document recording){
                Object timestamp=recording.get("startedAt");assertInstanceOf(Date.class,timestamp);
                long time=((Date)timestamp).getTime();assertTrue(time>=before&&time<=after,"Timestamp must be the current request instant, not an arbitrary normalized date");
                ((ObjectNode)json.path("$push").path("recordings")).set("startedAt",MAPPER.createObjectNode().put("$runtimeNow",true));
            }
            rows.add(MAPPER.createObjectNode().set("filter",MAPPER.valueToTree(filter.getAllValues().get(i))));
            ((ObjectNode)rows.get(i)).set("update",json);
        }
        assertEquals(canonical(expected),canonical(rows));
    }
    @Test void effectiveSourceProtocolSchemaMatchesDockerLockedNode(){
        Map<String,String> actual=new TreeMap<>();collect(LiveKitEgressProjection.sourceDescriptor(),new HashSet<>(),actual);
        assertEquals(MAPPER.convertValue(ROOT.path("schema"),Map.class),actual);
    }
    @Test void parallelProjectionDoesNotMutateSdkMessageOrShareReturnedDocuments()throws Exception {
        var c=named("credential-destination");
        var info=LivekitEgress.EgressInfo.parseFrom(Base64.getDecoder().decode(c.path("binary").asText()));
        byte[] original=info.toByteArray();var expected=canonical(c.path("safeWire"));
        ExecutorService pool=Executors.newFixedThreadPool(8);
        try{
            List<Future<Document>> futures=new ArrayList<>();
            for(int i=0;i<64;i++)futures.add(pool.submit(()->LiveKitEgressProjection.document(info)));
            List<Document> results=new ArrayList<>();for(var future:futures)results.add(future.get(10,TimeUnit.SECONDS));
            for(var result:results)assertEquals(expected,canonical(MAPPER.valueToTree(result)));
            var first=results.get(0);var s3=first.get("roomComposite",Document.class).get("file",Document.class).get("s3",Document.class);
            assertFalse(s3.containsKey("accessKey"));assertFalse(s3.containsKey("secret"));assertFalse(s3.containsKey("sessionToken"));
            assertFalse(s3.containsKey("metadata"));assertFalse(s3.containsKey("proxy"));
            s3.put("bucket","mutated-caller-copy");first.put("egressId","caller-mutated");
            assertEquals(expected,canonical(MAPPER.valueToTree(results.get(1))));
            assertEquals(expected,canonical(MAPPER.valueToTree(LiveKitEgressProjection.document(info))));
            assertArrayEquals(original,info.toByteArray(),"Source SDK message including synthetic credentials must stay immutable");
        }finally{pool.shutdownNow();}
    }
    @Test void olderRawSdkSchemaDifferenceRemainsExplicitRatherThanHidden(){
        Map<String,String> raw=new TreeMap<>();collect(LivekitEgress.EgressInfo.getDescriptor(),new HashSet<>(),raw);
        assertEquals(299,raw.size());Map<?,?> source=MAPPER.convertValue(ROOT.path("schema"),Map.class);
        Set<String> differences=new TreeSet<>(raw.keySet());differences.addAll(source.keySet().stream().map(String::valueOf).toList());
        differences.removeIf(key->Objects.equals(raw.get(key),source.get(key)));
        assertEquals(Set.of("livekit.AudioConfig#1","livekit.AudioConfig#2","livekit.DataConfig#1",
                "livekit.DataSelector#1","livekit.DataSelector#2","livekit.DataSelector#3","livekit.MediaSource#4",
                "livekit.EgressInfo#29","livekit.StartEgressRequest#1","livekit.StartEgressRequest#2",
                "livekit.StartEgressRequest#3","livekit.StartEgressRequest#4","livekit.StartEgressRequest#5",
                "livekit.StartEgressRequest#6","livekit.StartEgressRequest#7","livekit.StartEgressRequest#8","livekit.StartEgressRequest#9"),differences);
    }
    static void collect(Descriptor descriptor,Set<String> visited,Map<String,String> rows){
        if(!visited.add(descriptor.getFullName()))return;
        for(var f:descriptor.getFields()){
            rows.put(descriptor.getFullName()+"#"+f.getNumber(),f.getName()+"|"+f.getJsonName()+"|"+kind(f)+"|"+f.isRepeated()+"|"+(f.getRealContainingOneof()==null?"":f.getRealContainingOneof().getName()));
            FieldDescriptor value=f.isMapField()?f.getMessageType().findFieldByNumber(2):f;
            if(value.getJavaType()==FieldDescriptor.JavaType.MESSAGE)collect(value.getMessageType(),visited,rows);
            else if(value.getJavaType()==FieldDescriptor.JavaType.ENUM)for(var e:value.getEnumType().getValues())rows.put(value.getEnumType().getFullName()+"#"+e.getNumber(),e.getName());
        }
    }
    static String kind(FieldDescriptor f){return f.isMapField()?"map:"+kind(f.getMessageType().findFieldByNumber(1))+":"+kind(f.getMessageType().findFieldByNumber(2)):
            f.getJavaType()==FieldDescriptor.JavaType.MESSAGE?"message:"+f.getMessageType().getFullName():
            f.getJavaType()==FieldDescriptor.JavaType.ENUM?"enum:"+f.getEnumType().getFullName():"scalar:"+f.toProto().getType().getNumber();}
    static JsonNode canonical(JsonNode node){
        if(node.isNumber())return DecimalNode.valueOf(node.decimalValue().stripTrailingZeros());
        if(node.isObject()){var out=MAPPER.createObjectNode();node.fields().forEachRemaining(e->out.set(e.getKey(),canonical(e.getValue())));return out;}
        if(node.isArray()){var out=MAPPER.createArrayNode();node.forEach(value->out.add(canonical(value)));return out;}return node;
    }
    @SuppressWarnings("unchecked")static Map<String,Object> input(){return MAPPER.convertValue(ROOT.path("body"),Map.class);}
    @SuppressWarnings("unchecked")static class Fixture {
        final MongoTemplate mongo=mock(MongoTemplate.class);
        final MongoCollection<Document> waitlists=mock(MongoCollection.class);
        final FindIterable<Document> query=mock(FindIterable.class);
        final LiveKitProvider provider=mock(LiveKitProvider.class);
        final Document actor=new Document("_id",new ObjectId(ROOT.path("actor").asText()));
        final ConsultantRecordingService service=new ConsultantRecordingService(mongo,provider,new AppConstants("test-bucket","ap-south-1"));
        Fixture(Document result){
            when(mongo.getCollection(AppConstants.Collections.WAITLISTS)).thenReturn(waitlists);
            when(waitlists.find(any(Bson.class))).thenReturn(query);when(query.projection(any(Bson.class))).thenReturn(query);
            when(query.first()).thenReturn(new Document("egressId","EG_TEST"));
            when(provider.activeRecordings(anyString())).thenReturn(List.of());
            when(provider.startRecording(anyString(),any(),anyBoolean())).thenReturn(result);when(provider.startRecording(anyString(),any(),anyBoolean(),any(),any())).thenReturn(result);when(provider.stopRecording(anyString())).thenReturn(result);
        }
    }
}
