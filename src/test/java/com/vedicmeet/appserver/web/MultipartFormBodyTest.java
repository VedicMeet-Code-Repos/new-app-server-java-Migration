package com.vedicmeet.appserver.web;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vedicmeet.appserver.auth.MobileAuthController;
import com.vedicmeet.appserver.auth.dto.AuthRequests;
import com.vedicmeet.appserver.auth.service.OtpAuthService;
import com.vedicmeet.appserver.auth.service.UserAuthService;
import com.vedicmeet.appserver.config.MultipartConfig;
import com.vedicmeet.appserver.security.AuthUserService;
import com.vedicmeet.appserver.security.CurrentUserArgumentResolver;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.autoconfigure.http.HttpMessageConvertersAutoConfiguration;
import org.springframework.boot.autoconfigure.jackson.JacksonAutoConfiguration;
import org.springframework.boot.autoconfigure.web.servlet.DispatcherServletAutoConfiguration;
import org.springframework.boot.autoconfigure.web.servlet.MultipartAutoConfiguration;
import org.springframework.boot.autoconfigure.web.servlet.ServletWebServerFactoryAutoConfiguration;
import org.springframework.boot.autoconfigure.web.servlet.WebMvcAutoConfiguration;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.web.servlet.context.ServletWebServerApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

/** Real HTTP requests through embedded Tomcat, because MockMvc does not consume the multipart stream. */
class MultipartFormBodyTest {

    private static final String B = "----app";
    private final ObjectMapper json = new ObjectMapper();
    private org.springframework.context.ConfigurableApplicationContext app;
    private UserAuthService users;
    private String base;

    @BeforeEach
    void start() {
        app = new SpringApplicationBuilder(App.class).properties("server.port=0", "spring.main.banner-mode=off",
                "spring.config.location=optional:classpath:/none/", "logging.level.root=ERROR").run();
        users = app.getBean(UserAuthService.class);
        base = "http://127.0.0.1:" + ((ServletWebServerApplicationContext) app).getWebServer().getPort();
    }

    @AfterEach
    void stop() { app.close(); }

    @Test
    void logoutFromThisDeviceAcceptsTheAppsFormData() throws Exception {
        String reply = send("PUT", "/v2/auth/log_out", form("logOutFrom", "single", "userType", "user",
                "fcmToken", "fcm-1", "deviceToken", ""));

        assertEquals("Logout successfully", json.readTree(reply).get("message").asText(), reply);
        ArgumentCaptor<AuthRequests.LogoutRequest> request = ArgumentCaptor.forClass(AuthRequests.LogoutRequest.class);
        verify(users).logout(request.capture(), any(), any());
        assertEquals("single", request.getValue().logOutFrom);
        assertEquals("user", request.getValue().userType);
        assertEquals("fcm-1", request.getValue().fcmToken);
        assertEquals("", request.getValue().deviceToken);
    }

    @Test
    void mapRoutesReceiveOnlyTheTextFields() throws Exception {
        String body = field("name", "नमस्ते") + field("tag", "a") + field("tag", "b")
                + "--" + B + "\r\nContent-Disposition: form-data; name=\"image\"; filename=\"x.png\"\r\n"
                + "Content-Type: image/png\r\n\r\nPNG\r\n--" + B + "--\r\n";

        assertEquals(json.readTree("{\"name\":\"नमस्ते\",\"tag\":[\"a\",\"b\"]}"),
                json.readTree(send("POST", "/echo?name=query", body)));
    }

    @Test
    void typedFieldsAreConverted() throws Exception {
        assertEquals("5:true", send("POST", "/typed", form("rating", "5", "follow", "true")));
    }

    @Test
    void badTypedFieldIsReportedAsAFailure() throws Exception {
        assertTrue(send("POST", "/typed", form("rating", "abc")).contains("\"success\":false"));
    }

    @Test
    void routesWithTheirOwnMultipartHandlerAreUntouched() throws Exception {
        assertEquals("own:1", send("POST", "/own", form("a", "1")));
    }

    @Test
    void getWithAMultipartHeaderButNoBodyIsAnswered() throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create(base + "/list?page=2"))
                .header("Content-Type", "multipart/form-data").GET().build();
        assertEquals("page:2", HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString()).body());
    }

    @Test
    void jsonStillWorks() throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create(base + "/echo"))
                .header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString("{\"a\":1}")).build();
        assertEquals("{\"a\":1}", HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString()).body());
    }

    private String send(String method, String path, String body) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create(base + path))
                .header("Content-Type", "multipart/form-data; boundary=" + B)
                .method(method, HttpRequest.BodyPublishers.ofString(body)).build();
        return HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString()).body();
    }

    private static String form(String... pairs) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < pairs.length; i += 2) out.append(field(pairs[i], pairs[i + 1]));
        return out.append("--").append(B).append("--\r\n").toString();
    }

    private static String field(String name, String value) {
        return "--" + B + "\r\nContent-Disposition: form-data; name=\"" + name + "\"\r\n\r\n" + value + "\r\n";
    }

    @Configuration
    @ImportAutoConfiguration({ServletWebServerFactoryAutoConfiguration.class, DispatcherServletAutoConfiguration.class,
            MultipartAutoConfiguration.class, JacksonAutoConfiguration.class,
            HttpMessageConvertersAutoConfiguration.class, WebMvcAutoConfiguration.class})
    @Import({MultipartConfig.class, MultipartFormBody.class, GlobalExceptionHandler.class, Routes.class})
    static class App implements WebMvcConfigurer {
        @Override public void addArgumentResolvers(List<HandlerMethodArgumentResolver> resolvers) {
            resolvers.add(new CurrentUserArgumentResolver());
        }
        @Bean UserAuthService users() { return mock(UserAuthService.class); }
        @Bean MobileAuthController auth(UserAuthService users) {
            return new MobileAuthController(mock(OtpAuthService.class), users, mock(AuthUserService.class));
        }
    }

    @RestController
    static class Routes {
        static class Typed { public Integer rating; public Boolean follow; }
        @PostMapping("/echo") public Map<String, Object> echo(@RequestBody(required = false) Map<String, Object> body) { return body; }
        @PostMapping("/typed") public String typed(@RequestBody Typed body) { return body.rating + ":" + body.follow; }
        @GetMapping("/list") public String list(@RequestParam int page) { return "page:" + page; }
        @PostMapping("/own") public String ownJson(@RequestBody Map<String, Object> body) { return "json"; }
        @PostMapping(value = "/own", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
        public String own(@RequestParam Map<String, String> form) { return "own:" + form.get("a"); }
    }
}
