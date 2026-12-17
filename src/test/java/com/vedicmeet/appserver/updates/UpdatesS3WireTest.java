package com.vedicmeet.appserver.updates;

import com.sun.net.httpserver.HttpServer;
import com.vedicmeet.appserver.cache.CacheService;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import software.amazon.awssdk.auth.credentials.*;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.*;
import software.amazon.awssdk.core.retry.RetryPolicy;
import java.net.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

/** Actual SDK HTTP coding against loopback only, synthetic credentials; NOT AWS delivery proof. */
class UpdatesS3WireTest {
    @TempDir Path temporary;
    @Test void sdkReadsRemoteBytesAndHeadMetadataThroughWhitelistedPrefix()throws Exception{run(200,false);}
    @Test void sdkHttp404FallsBackToLocalBytes()throws Exception{run(404,true);}
    @Test void failedManifestPutRetainsLocalFileWithoutCacheInvalidation()throws Exception{run(500,false);}
    void run(int remoteStatus,boolean local)throws Exception{
        List<String> requests=Collections.synchronizedList(new ArrayList<>());var server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        server.createContext("/",exchange->{try{requests.add(exchange.getRequestMethod()+" "+exchange.getRequestURI().getPath());assertTrue(exchange.getRequestHeaders().getFirst("Authorization").startsWith("AWS4-HMAC-SHA256"));byte[] body=(remoteStatus==200?"remote":"<Error><Code>NotFound</Code></Error>").getBytes(StandardCharsets.UTF_8);exchange.getResponseHeaders().set("Last-Modified","Fri, 02 Jan 2026 03:04:05 GMT");if(exchange.getRequestMethod().equals("HEAD")){exchange.getResponseHeaders().set("Content-Length","6");exchange.sendResponseHeaders(remoteStatus,-1);}else{exchange.getRequestBody().readAllBytes();exchange.sendResponseHeaders(remoteStatus,body.length);exchange.getResponseBody().write(body);}}finally{exchange.close();}});server.start();
        try(var client=S3Client.builder().region(Region.AP_SOUTH_1).endpointOverride(URI.create("http://127.0.0.1:"+server.getAddress().getPort())).serviceConfiguration(S3Configuration.builder().pathStyleAccessEnabled(true).build())
                .credentialsProvider(StaticCredentialsProvider.create(AwsBasicCredentials.create("synthetic-test-key","synthetic-test-secret"))).overrideConfiguration(c->c.apiCallTimeout(Duration.ofSeconds(5)).apiCallAttemptTimeout(Duration.ofSeconds(3)).retryPolicy(RetryPolicy.none())).build()){
            var cache=mock(CacheService.class);Path root=temporary.resolve("update-bundles");var storage=spy(new UpdatesService(cache,root.toString(),"",true,"ota//prefix","test-bucket","ap-south-1","synthetic-test-key","synthetic-test-secret"));doReturn(client).when(storage).s3();
            if(local){Files.createDirectories(root);Files.writeString(root.resolve("index.android.bundle"),"local");}
            if(remoteStatus==500){var service=new UpdatesOperationsService(storage,cache,true,true,true,"java",false,"qa");var response=new UpdatesOperationsController(service).generate(Map.of("version","2"),UpdatesSafetyTest.request());assertEquals(500,response.getStatusCode().value());assertTrue(storage.localExists("manifest.json"));verify(cache,never()).invalidate(anyString());assertTrue(requests.contains("PUT /test-bucket/ota/prefix/manifest.json"));}
            else{assertEquals(local?"local":"remote",new String(storage.readBuffer("index.android.bundle"),StandardCharsets.UTF_8));if(!local){assertEquals(6,storage.stat("index.android.bundle").size());assertTrue(requests.contains("HEAD /test-bucket/ota/prefix/index.android.bundle"));}assertTrue(requests.contains("GET /test-bucket/ota/prefix/index.android.bundle"));}
        }finally{server.stop(0);}
    }
}
