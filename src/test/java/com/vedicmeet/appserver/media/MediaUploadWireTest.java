package com.vedicmeet.appserver.media;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.mock.web.MockMultipartFile;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.client.config.ClientOverrideConfiguration;
import software.amazon.awssdk.core.retry.RetryPolicy;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3Configuration;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.http.apache.ApacheHttpClient;
import software.amazon.awssdk.http.apache.ProxyConfiguration;

import javax.imageio.ImageIO;
import java.io.ByteArrayInputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.util.*;
import java.util.stream.Stream;
import static org.junit.jupiter.api.Assertions.*;

/** Real AWS SDK signer/HTTP PUT/GET over loopback only; never AWS credentials or an AWS endpoint. */
class MediaUploadWireTest {
    private HttpServer server;
    private S3Client client;
    private byte[] uploaded;
    private String type, auth, path, acl;
    private int status = 200;
    @AfterEach void stop() { if (client != null) client.close(); if (server != null) server.stop(0); }
    static Stream<Map<String, Object>> fixtures() throws Exception {
        try (var stream = MediaUploadWireTest.class.getResourceAsStream("/media-upload-node-735a12d.json")) {
            assertNotNull(stream);
            Map<String, Object> root = new ObjectMapper().readValue(stream, new TypeReference<>() {});
            assertEquals("735a12d3fe1001453d4e97cc58448fa77a7cd2f1", root.get("sourceCommit"));
            assertEquals("0.34.5", root.get("sharpVersion"), "Use the resolved production pnpm lock, not the package.json minimum");
            return ((List<Map<String, Object>>) root.get("cases")).stream();
        }
    }
    @ParameterizedTest @MethodSource("fixtures") @SuppressWarnings("unchecked")
    void realSdkUploadsLegacyImageContractAndReadsTheExactStoredBytes(Map<String, Object> fixture) throws Exception {
        start();
        MediaUploadService service = new MediaUploadService("ap-south-1", "test-bucket", "Vedic_Meet", client);
        byte[] input = Base64.getDecoder().decode((String) fixture.get("inputBase64"));
        String name = (String) fixture.get("name");
        String key = service.upload(new MockMultipartFile("profileImage", name, (String) fixture.get("contentType"), input), "general");
        assertTrue(key.startsWith("Vedic_Meet/general/")); assertTrue(key.endsWith(name.substring(name.lastIndexOf('.'))));
        assertEquals("/test-bucket/" + key, path); assertEquals(fixture.get("contentType"), type);
        assertTrue(auth.startsWith("AWS4-HMAC-SHA256 Credential=TEST_ONLY_ACCESS/")); assertNull(acl, "Never request public-read or conflict with bucket-owner-enforced ACLs");
        var image = ImageIO.read(new ByteArrayInputStream(uploaded));
        assertEquals(((Number) fixture.get("width")).intValue(), image.getWidth());
        assertEquals(((Number) fixture.get("height")).intValue(), image.getHeight());
        assertEquals(0xff, uploaded[0] & 255); assertEquals(0xd8, uploaded[1] & 255, "Node re-encodes lowercase image extensions as JPEG");
        List<Number> means = (List<Number>) fixture.get("mean");
        int rgb = image.getRGB(image.getWidth()/2, image.getHeight()/2);
        for (int channel = 0; channel < 3; channel++) {
            int value = (rgb >> ((2-channel)*8)) & 255;
            assertEquals(means.get(channel).doubleValue(), value, 3, "JPEG colour semantics must match real sharp for this uniform fixture");
        }
        byte[] readback = client.getObjectAsBytes(GetObjectRequest.builder().bucket("test-bucket").key(key).build()).asByteArray();
        assertArrayEquals(uploaded, readback);
    }
    @Test void rejectedPutDoesNotReturnASuccessfulObjectKey() throws Exception {
        start(); status = 403;
        var service = new MediaUploadService("ap-south-1", "test-bucket", "Vedic_Meet", client);
        assertThrows(RuntimeException.class, () -> service.upload(new byte[]{1,2}, "invoices", ".pdf", "application/pdf"));
    }
    @Test void defaultUploadGateRejectsBeforeResolvingCredentials() {
        var service = new MediaUploadService("", "", "ap-south-1", "test-bucket", "Vedic_Meet");
        assertEquals("Java media upload execution is disabled", assertThrows(IllegalStateException.class,
                () -> service.upload(new byte[]{1}, "invoices", ".pdf", "application/pdf")).getMessage());
    }
    @Test void corruptLowercaseImageNeverMakesAnS3Request() throws Exception {
        start(); var service = new MediaUploadService("ap-south-1", "test-bucket", "Vedic_Meet", client);
        assertThrows(RuntimeException.class, () -> service.upload(new MockMultipartFile("profileImage", "bad.png", "image/png", new byte[]{1,2}), "general"));
        assertNull(uploaded);
    }
    private void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            if ("PUT".equals(exchange.getRequestMethod())) {
                uploaded = exchange.getRequestBody().readAllBytes(); path = exchange.getRequestURI().getPath();
                type = exchange.getRequestHeaders().getFirst("Content-Type"); auth = exchange.getRequestHeaders().getFirst("Authorization");
                acl = exchange.getRequestHeaders().getFirst("x-amz-acl");
                try {
                    String digest = java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("MD5").digest(uploaded));
                    exchange.getResponseHeaders().add("ETag", "\"" + digest + "\"");
                } catch (java.security.NoSuchAlgorithmException unavailable) { throw new IllegalStateException(unavailable); }
                exchange.sendResponseHeaders(status, -1);
            } else { exchange.sendResponseHeaders(200, uploaded.length); exchange.getResponseBody().write(uploaded); }
            exchange.close();
        });
        server.start();
        client = S3Client.builder().region(Region.AP_SOUTH_1)
                .endpointOverride(URI.create("http://127.0.0.1:" + server.getAddress().getPort()))
                .credentialsProvider(StaticCredentialsProvider.create(AwsBasicCredentials.create("TEST_ONLY_ACCESS", "TEST_ONLY_SECRET")))
                .httpClientBuilder(ApacheHttpClient.builder().proxyConfiguration(ProxyConfiguration.builder()
                        .useSystemPropertyValues(false).useEnvironmentVariableValues(false).build()))
                .serviceConfiguration(S3Configuration.builder().pathStyleAccessEnabled(true).chunkedEncodingEnabled(false).build())
                .overrideConfiguration(ClientOverrideConfiguration.builder().retryPolicy(RetryPolicy.none()).apiCallTimeout(java.time.Duration.ofSeconds(10)).build())
                .build();
    }
}
