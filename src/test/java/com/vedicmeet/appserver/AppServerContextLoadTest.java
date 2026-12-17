package com.vedicmeet.appserver;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;

/**
 * Boots the FULL Spring application context. This is the guard the review flagged as missing: unit
 * tests never start the context, so an {@code @Service}/{@code @Component} with an unsatisfiable
 * dependency (e.g. an interface with no Spring implementation) compiles and passes every unit test yet
 * makes the real application fail to start. This test fails fast on exactly that class of defect.
 *
 * <p>Mongo/Redis are created lazily (they connect on first use, not at context refresh), so this test
 * needs no live datastore. All secrets here are OBVIOUSLY-FAKE test values — never production keys.</p>
 */
@SpringBootTest
@TestPropertySource(properties = {
        // jjwt requires a >=256-bit key; supply a long, clearly-fake secret so JwtService constructs.
        "vedicmeet.jwt.secret=test-only-jwt-secret-do-not-use-0123456789abcdefghij",
        "vedicmeet.crypto.secret-key=test-only-crypto-secret-do-not-use",
        "vedicmeet.chat.server-url=http://localhost:0/api",
        "vedicmeet.socket.enabled=false",
        // Deliberately closed loopback ports: never attach to a developer's Mongo/tunnel.
        "spring.data.mongodb.uri=mongodb://127.0.0.1:1/context-load-test",
        "spring.data.redis.host=127.0.0.1",
        "spring.data.redis.port=1",
        "vedicmeet.aws.upload-enabled=false",
        "vedicmeet.admin-consultant.profile-enabled=false"
})
class AppServerContextLoadTest {
    @org.springframework.beans.factory.annotation.Autowired org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerAdapter mvc;
    @org.springframework.beans.factory.annotation.Autowired com.vedicmeet.appserver.session.BookingResponsePublication publication;
    @org.springframework.beans.factory.annotation.Autowired jakarta.servlet.MultipartConfigElement multipart;

    @Test
    void contextLoads() {
        // Intentionally empty: success == the whole bean graph wired and the context started.
    }
    @Test void multipartTransportCanAdmitTheSourceOtaBundleBoundary(){org.junit.jupiter.api.Assertions.assertEquals(52428800L,multipart.getMaxFileSize());org.junit.jupiter.api.Assertions.assertEquals(54525952L,multipart.getMaxRequestSize());}
    @org.junit.jupiter.api.io.TempDir java.nio.file.Path otaTemporary;
    @org.junit.jupiter.params.ParameterizedTest @org.junit.jupiter.params.provider.ValueSource(strings={"null","\"hello\"","\"\""})
    void otaRawJsonUsesTheActualApplicationConverterChain(String raw)throws Exception{
        var cache=org.mockito.Mockito.mock(com.vedicmeet.appserver.cache.CacheService.class);
        var root=otaTemporary.resolve("update-bundles");java.nio.file.Files.createDirectories(root.resolve("themes"));
        java.nio.file.Files.writeString(root.resolve("manifest.json"),raw);java.nio.file.Files.writeString(root.resolve("themes/theme.json"),raw);
        var storage=new com.vedicmeet.appserver.updates.UpdatesService(cache,root.toString(),"",false,"ota","","","","");
        var operations=new com.vedicmeet.appserver.updates.UpdatesOperationsService(storage,cache,false,false,false,"",false,"qa");
        var probe=org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup(new com.vedicmeet.appserver.updates.UpdatesController(storage),new com.vedicmeet.appserver.updates.UpdatesOperationsController(operations))
                .setMessageConverters(mvc.getMessageConverters().toArray(org.springframework.http.converter.HttpMessageConverter[]::new)).build();
        for(String route:new String[]{"/v2/updates/manifest.json","/v2/updates/theme/theme.json"})probe.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(route))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.content().string(raw))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.content().contentTypeCompatibleWith(org.springframework.http.MediaType.APPLICATION_JSON));
    }
    @Test void bookingPublicationConverterIsInTheActualMvcChain(){org.junit.jupiter.api.Assertions.assertInstanceOf(com.vedicmeet.appserver.session.BookingResponseMessageConverter.class,mvc.getMessageConverters().get(0));}
    @Test void actualMvcSelectsPublicationForTheEnvelope(){var first=mvc.getMessageConverters().stream().filter(c->c.canWrite(com.vedicmeet.appserver.session.BookingResponseEnvelope.class,org.springframework.http.MediaType.APPLICATION_JSON)).findFirst().orElseThrow();org.junit.jupiter.api.Assertions.assertInstanceOf(com.vedicmeet.appserver.session.BookingResponseMessageConverter.class,first);}
    @Test void bookingPublicationUsesASpringTransactionalProxy(){org.junit.jupiter.api.Assertions.assertTrue(org.springframework.aop.support.AopUtils.isAopProxy(publication));}
}
