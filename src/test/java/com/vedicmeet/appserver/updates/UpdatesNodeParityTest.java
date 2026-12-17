package com.vedicmeet.appserver.updates;

import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.*;
import com.vedicmeet.appserver.cache.CacheService;
import com.vedicmeet.appserver.config.JacksonConfig;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.json.Jackson2ObjectMapperBuilder;
import org.springframework.mock.web.*;
import java.nio.file.*;
import java.nio.file.attribute.FileTime;
import java.nio.charset.StandardCharsets;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

/** Actual Node handlers/helper versus Java handlers/real temp files, modeled cache, no auth/S3 claim. */
class UpdatesNodeParityTest {
    @TempDir Path temporary;
    static ObjectMapper wire(){var builder=new Jackson2ObjectMapperBuilder();new JacksonConfig().mongoJsonCustomizer().customize(builder);return builder.build();}
    static JsonNode fixture()throws Exception{try(var stream=UpdatesNodeParityTest.class.getResourceAsStream("/ota-node-735a12d.json")){assertNotNull(stream);return new ObjectMapper().readTree(stream);}}
    @TestFactory List<DynamicTest> pinnedSourceCases()throws Exception{
        var tests=new ArrayList<DynamicTest>();int index=0;for(JsonNode item:fixture().path("cases")){final int n=index++;tests.add(DynamicTest.dynamicTest(item.path("name").asText(),()->compare(item,temporary.resolve("case-"+n).resolve("update-bundles"))));}return tests;
    }
    @TestFactory List<DynamicTest> sourceSizeFormatting()throws Exception{List<DynamicTest> tests=new ArrayList<>();for(var item:fixture().path("formatting"))tests.add(DynamicTest.dynamicTest(item.path("bytes").asText(),()->assertEquals(item.path("text").asText(),UpdatesService.size(item.path("bytes").asLong()))));return tests;}
    @Test void fixtureProvenanceAndWholeRouteCoverageAreExplicit()throws Exception{var f=fixture();assertEquals("735a12d3fe1001453d4e97cc58448fa77a7cd2f1",f.path("sourceCommit").asText());assertEquals(88,f.path("cases").size());assertEquals(8,f.path("formatting").size());assertTrue(f.path("scope").asText().contains("not real Node middleware/S3/network/mobile"));assertEquals(64,f.path("routerSha256").asText().length());Set<String> routes=new HashSet<>();f.path("cases").forEach(c->routes.add(c.path("method").asText()+" "+c.path("url").asText()));assertEquals(14,routes.size());}
    @SuppressWarnings("unchecked")void compare(JsonNode item,Path root)throws Exception{
        var mapper=wire();Files.createDirectories(root.resolve("themes"));
        for(var entries=item.path("files").fields();entries.hasNext();){var entry=entries.next();Path file=root.resolve(entry.getKey());if(entry.getValue().isObject())Files.createDirectories(file);else{Files.createDirectories(file.getParent());Files.writeString(file,entry.getValue().asText());Files.setLastModifiedTime(file,FileTime.from(java.time.Instant.parse("2026-01-02T03:04:05.678Z")));}}
        var cache=mock(CacheService.class);List<Object> events=new ArrayList<>();Map<String,Object> initial=mapper.convertValue(item.path("cache").isMissingNode()?mapper.createObjectNode():item.path("cache"),Map.class);
        when(cache.get(anyString(),eq(Object.class))).thenAnswer(i->{events.add(List.of("get",i.getArgument(0)));return initial.get(i.getArgument(0));});
        when(cache.set(anyString(),any(),anyLong())).thenAnswer(i->{events.add(List.of("set",(Object)i.getArgument(0),(Object)i.getArgument(2)));return true;});
        when(cache.invalidate(anyString())).thenAnswer(i->{events.add(List.of("invalidate",i.getArgument(0)));return true;});
        var storage=new UpdatesService(cache,root.toString(),item.path("cdn").asText(""),false,"ota","","","","");
        if(item.path("saveFailure").asBoolean()){storage=spy(storage);doThrow(new IllegalStateException("SYNTHETIC_SAVE_FAILURE")).when(storage).writeLocal(startsWith("index."),any(byte[].class));}
        var ops=new UpdatesOperationsService(storage,cache,true,true,true,"java",true,"qa");ops.activation();
        var controller=new UpdatesOperationsController(ops);var manifest=new UpdatesController(storage);var request=new MockHttpServletRequest();request.addHeader("Host","ota.test");request.addHeader("x-forwarded-proto","https");
        Map<String,Object> body=mapper.convertValue(item.path("body").isMissingNode()?mapper.createObjectNode():item.path("body"),Map.class);
        String url=item.path("url").asText(),method=item.path("method").asText();ResponseEntity<?> result;
        if(method.equals("DELETE"))result=controller.clear();
        else if(method.equals("POST"))result=switch(url){case "/generate-manifest"->controller.generate(body,request);case "/theme/upload"->controller.uploadTheme(body,request);case "/upload-android-bundle"->controller.uploadAndroid(uploads(item));case "/upload-ios-bundle"->controller.uploadIos(uploads(item));default->throw new AssertionError(url);};
        else result=switch(url){case "/manifest.json"->manifest.manifest(item.path("query").path("platform").isMissingNode()?null:item.path("query").path("platform").asText());case "/index.android.bundle"->controller.android();case "/index.ios.bundle"->controller.ios();case "/checksum/:platform"->controller.checksum(item.path("params").path("platform").asText());case "/status"->controller.status(request);case "/health"->controller.health();case "/theme/manifest.json"->controller.themeManifest(request);case "/theme/theme.json"->controller.theme(item.path("query").path("version").isMissingNode()?null:item.path("query").path("version").asText());case "/theme/status"->controller.themeStatus();default->throw new AssertionError(url);};
        assertEquals(item.path("response").path("status").asInt(),result.getStatusCode().value());
        Object bodyValue=result.getBody() instanceof byte[] bytes?Map.of("base64",Base64.getEncoder().encodeToString(bytes)):result.getBody();
        JsonNode observed=mapper.readTree(mapper.writeValueAsString(bodyValue));
        if(result.getStatusCode().value()==500)assertEquals("OTA_OPERATION_FAILED",observed.path("error").asText(),"unexpected diagnostics must be redacted");
        assertEquals(normalize(item.path("response").path("body"),root,""),normalize(observed,root,""),"body");
        Map<String,String> headers=new LinkedHashMap<>();result.getHeaders().forEach((k,v)->headers.put(k,v.get(0)));assertEquals(item.path("response").path("headers"),mapper.valueToTree(headers));
        assertEquals(item.path("events"),mapper.readTree(mapper.writeValueAsString(events)),"cache effects");
        var after=mapper.createObjectNode();try(var paths=Files.walk(root)){for(Path file:paths.filter(Files::isRegularFile).toList()){String name=root.relativize(file).toString().replace('\\','/');byte[] bytes=Files.readAllBytes(file);JsonNode value;if(name.endsWith(".json")){try{value=mapper.readTree(bytes);if(value==null||value.isMissingNode())throw new java.io.IOException("NO_JSON_VALUE");}catch(Exception invalid){value=mapper.valueToTree(Map.of("raw",new String(bytes,StandardCharsets.UTF_8)));}}else value=mapper.valueToTree(Map.of("base64",Base64.getEncoder().encodeToString(bytes)));after.set(name,value);}}
        assertEquals(normalize(item.path("filesAfter"),root,"files"),normalize(after,root,"files"),"filesystem effects");
    }
    static MockMultipartFile upload(JsonNode item){return item.has("upload")?new MockMultipartFile("bundle",item.path("uploadName").asText("release.bundle"),"application/octet-stream",item.path("upload").asText().getBytes(StandardCharsets.UTF_8)):null;}
    static org.springframework.web.multipart.MultipartFile[] uploads(JsonNode item){var file=upload(item);return file==null?null:item.path("duplicateBundle").asBoolean()?new org.springframework.web.multipart.MultipartFile[]{file,file}:new org.springframework.web.multipart.MultipartFile[]{file};}
    static JsonNode normalize(JsonNode node,Path root,String context){
        if(node.isObject()){var result=JsonNodeFactory.instance.objectNode();node.fields().forEachRemaining(entry->{String key=entry.getKey();JsonNode value=entry.getValue();
            if(key.equals("error")&&context.isEmpty())result.put(key,"__DOCUMENTED_DIAGNOSTIC_REDACTION__");
            else if((context.equals("server")||context.equals("buildInfo"))&&Set.of("nodeVersion","platform","arch","uptime").contains(key))result.put(key,"__RUNTIME__");
            else if((key.equals("timestamp")&&Set.of("","manifest","manifest.json","themes/manifest.json").contains(context)||key.equals("lastModified")&&Set.of("fileInfo","android","ios").contains(context))&&value.isTextual()){assertTrue(value.asText().matches("\\d{4}-\\d\\d-\\d\\dT\\d\\d:\\d\\d:\\d\\d\\.\\d{3}Z"),"ISO timestamp: "+value);result.put(key,"__CLOCK__");}
            else result.set(key,normalize(value,root,key));});return result;}
        if(node.isArray()){var result=JsonNodeFactory.instance.arrayNode();node.forEach(v->result.add(normalize(v,root,context)));return result;}
        if(node.isTextual()){String value=node.asText().replace('\\','/');String actual=root.toString().replace('\\','/');if(value.startsWith(actual))return TextNode.valueOf("__ROOT__"+value.substring(actual.length()));if(value.startsWith("/synthetic/update-bundles"))return TextNode.valueOf("__ROOT__"+value.substring("/synthetic/update-bundles".length()));}
        return node;
    }
}
