package com.vedicmeet.appserver.session;

import org.apache.catalina.startup.Tomcat;
import org.apache.tomcat.util.scan.StandardJarScanner;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.test.context.TestComponent;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.*;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;
import org.springframework.web.servlet.DispatcherServlet;
import org.springframework.web.servlet.config.annotation.*;
import java.net.URI;
import java.net.http.*;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.any;

/** Real loopback Tomcat/MVC response framing; publication is deliberately mocked/blocked. */
class BookingResponseServletTest {
    @TempDir Path temporary;

    @TestConfiguration(proxyBeanMethods=false) @EnableWebMvc
    @Import({BookingResponseWebConfig.class,BookingResponseConverterInstaller.class})
    static class Web implements WebMvcConfigurer {
        @Override public void configureMessageConverters(List<HttpMessageConverter<?>> converters){converters.add(BookingResponseConverterTest.json());}
        @Bean Probe probe(BookingResponseEnvelope body){return new Probe(body);}
    }
    @TestComponent @RestController static class Probe {
        final BookingResponseEnvelope body;
        Probe(BookingResponseEnvelope body){this.body=body;}
        @GetMapping("/probe") Object get(){return body;}
    }

    @Test void clientCanFinishReadingResponseWhilePublicationIsStillBlocked()throws Exception{
        var rig=new BookingResponsePublicationTest.Rig();
        var body=BookingResponseConverterTest.body(rig);
        var publication=mock(BookingResponsePublication.class);
        var entered=new CountDownLatch(1);var release=new CountDownLatch(1);
        doAnswer(i->{entered.countDown();if(!release.await(30,TimeUnit.SECONDS))throw new IllegalStateException("TEST_PUBLICATION_NOT_RELEASED");return null;}).when(publication).publish(any());
        var application=new AnnotationConfigWebApplicationContext();
        application.addBeanFactoryPostProcessor(factory->{factory.registerSingleton("publication",publication);factory.registerSingleton("bookingBody",body);});
        application.register(Web.class);
        var server=new Tomcat();server.setBaseDir(temporary.toString());server.setPort(0);
        server.getConnector().setProperty("address","127.0.0.1");
        var context=server.addContext("",temporary.toString());context.setParentClassLoader(getClass().getClassLoader());
        ((StandardJarScanner)context.getJarScanner()).setScanClassPath(false);
        var servlet=Tomcat.addServlet(context,"mvc",new DispatcherServlet(application));servlet.setLoadOnStartup(1);context.addServletMappingDecoded("/","mvc");
        CompletableFuture<HttpResponse<String>> response=null;
        try{
            server.start();
            var client=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).version(HttpClient.Version.HTTP_1_1).build();
            response=client.sendAsync(HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+server.getConnector().getLocalPort()+"/probe")).timeout(Duration.ofSeconds(20)).GET().build(),HttpResponse.BodyHandlers.ofString());
            assertTrue(entered.await(10,TimeUnit.SECONDS),"MVC did not reach publication");
            assertEquals(1,release.getCount(),"Test must observe an unfinished publication");
            var finished=response.get(3,TimeUnit.SECONDS);
            assertEquals(200,finished.statusCode());
            var json=new com.fasterxml.jackson.databind.ObjectMapper().readTree(finished.body());
            assertEquals(2,json.size());assertTrue(json.path("success").asBoolean());
            assertEquals(BookingResponsePublicationTest.W,json.path("data").path("_id").asText());
            assertEquals("HELD",rig.call.get("status")); // mock publication cannot prove datastore behavior
            assertFalse(finished.body().contains("responseId"));
            assertFalse(finished.body().contains("Ticket"));
        }finally{
            release.countDown();
            if(response!=null){try{response.get(5,TimeUnit.SECONDS);}catch(Exception ignored){response.cancel(true);}}
            try{server.stop();}finally{server.destroy();application.close();}
        }
    }
}
