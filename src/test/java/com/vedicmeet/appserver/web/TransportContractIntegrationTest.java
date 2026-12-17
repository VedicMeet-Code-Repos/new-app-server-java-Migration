package com.vedicmeet.appserver.web;

import com.vedicmeet.appserver.auth.ConsultantAuthController;
import com.vedicmeet.appserver.auth.service.ConsultantRegistrationService;
import com.vedicmeet.appserver.config.WebConfig;
import com.vedicmeet.appserver.config.JacksonConfig;
import com.vedicmeet.appserver.media.MediaUploadService;
import com.vedicmeet.appserver.migration.MigrationWrite;
import com.vedicmeet.appserver.migration.MigrationWriteInterceptor;
import com.vedicmeet.appserver.security.*;
import org.bson.Document;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(TransportContractIntegrationTest.ProbeController.class)
@Import({SecurityConfig.class, RoleInterceptor.class, WebConfig.class, JacksonConfig.class, CurrentUserArgumentResolver.class,
        MigrationWriteInterceptor.class, TransportContractIntegrationTest.ProbeController.class,
        ConsultantAuthController.class,com.vedicmeet.appserver.updates.UpdatesOperationsController.class})
class TransportContractIntegrationTest {
    @Autowired MockMvc mvc;
    @MockBean JwtService jwt;
    @MockBean AuthUserService users;
    @MockBean TokenRevocationService revocations;
    @MockBean ConsultantRegistrationService registrations;
    @MockBean MediaUploadService media;
    @MockBean com.vedicmeet.appserver.updates.UpdatesOperationsService ota;
    // MVC slices include global WebMvcConfigurer beans but intentionally exclude @Service.
    @MockBean com.vedicmeet.appserver.session.BookingResponsePublication publication;

    @AfterEach void ordinaryAuthAndTransportResponsesCannotPublishBookings(){verifyNoInteractions(publication);}

    @BeforeEach
    void setup() {
        when(jwt.verify("user-token")).thenReturn(Map.of("role", Role.USER, "_id", "user-id"));
        when(jwt.verify("cons-token")).thenReturn(Map.of("role", Role.CONSULTANT, "_id", "cons-id"));
        when(jwt.verify("sub-admin-token")).thenReturn(Map.of("role", Role.SUB_ADMIN, "_id", "admin-id"));
        when(jwt.verify("admin-token")).thenReturn(Map.of("role", Role.ADMIN, "_id", "admin-id"));
        when(jwt.verify("Bearer user-token")).thenThrow(new IllegalArgumentException("Invalid token"));
        when(jwt.verify("Bearer cons-token")).thenThrow(new IllegalArgumentException("Invalid token"));
        when(jwt.verify("bad")).thenThrow(new IllegalArgumentException("Invalid token"));
        when(users.loadForHttp(any())).thenReturn(new Document("_id", "account"));
    }

    @Test void otaReleaseRequiresAdminThroughTheRealJwtFilterAndRemainsWriteDisabled()throws Exception{
        for(String path:new String[]{"generate-manifest","upload-android-bundle","upload-ios-bundle","theme/upload","clear"}){
            var absent=path.equals("clear")?delete("/v2/updates/"+path):post("/v2/updates/"+path);
            mvc.perform(absent.contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isOk()).andExpect(jsonPath("$.message").value("Authorization token required"));
            var subAdmin=path.equals("clear")?delete("/v2/updates/"+path):post("/v2/updates/"+path);
            mvc.perform(subAdmin.header("authorization","Bearer sub-admin-token").contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isOk()).andExpect(jsonPath("$.message").value("Invalid token"));
            var admin=path.equals("clear")?delete("/v2/updates/"+path):post("/v2/updates/"+path);
            mvc.perform(admin.header("authorization","Bearer admin-token").contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isOk()).andExpect(header().string("X-VedicMeet-Migration-Write","disabled"));
        }
        verifyNoInteractions(ota);
    }
    @Test
    void bodyParserPrecedesAuthenticationAndRouting() throws Exception {
        mvc.perform(post("/v2/user/probe").contentType(MediaType.APPLICATION_JSON).content("{bad"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.code").doesNotExist()).andExpect(jsonPath("$.result").doesNotExist());
        mvc.perform(post("/v2/unknown").contentType(MediaType.APPLICATION_JSON).content("null"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(users, jwt);
    }

    @Test
    void userPrefixUsesOnlyRawVmHeaderEvenWhenAuthorizationConflicts() throws Exception {
        mvc.perform(get("/v2/user/probe").header("authorization", "user-token"))
                .andExpect(status().isOk())
                .andExpect(content().json("{\"success\":false,\"message\":\"Authorization token required\"}", true));
        mvc.perform(get("/v2/user/probe").header("authorization", "bad").header("vm-user-auth", "user-token"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.success").value(true));
        mvc.perform(get("/v2/user/probe").header("vm-user-auth", "Bearer user-token"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().json("{\"success\":false,\"message\":\"Invalid token\"}", true));
    }

    @Test
    void sharedPrefixAcceptsConsultantButUserPrefixDoesNot() throws Exception {
        mvc.perform(get("/v2/v1/user/probe").header("authorization", "Bearer cons-token"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.success").value(true));
        mvc.perform(get("/v2/user/probe").header("vm-user-auth", "cons-token"))
                .andExpect(status().isOk())
                .andExpect(content().json("{\"success\":false,\"message\":\"Invalid token\"}", true));
    }

    @Test
    void consultantPrefixDoesNotStripBearerAndDoesNotAcceptUserRole() throws Exception {
        mvc.perform(get("/v2/cons/probe").header("vm-user-auth", "cons-token"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.success").value(true));
        mvc.perform(get("/v2/cons/probe").header("authorization", "Bearer cons-token"))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/v2/cons/probe").header("authorization", "user-token"))
                .andExpect(status().isOk())
                .andExpect(content().json("{\"success\":false,\"message\":\"Invalid token\"}", true));
    }

    @Test
    void missingSharedConsultantAccountUsesAuthorizationMiddlewareMessage() throws Exception {
        when(users.loadForHttp(any())).thenReturn(null);
        mvc.perform(get("/v2/v1/user/probe").header("authorization", "cons-token"))
                .andExpect(content().json("{\"success\":false,\"message\":\"User not found\"}", true));
        mvc.perform(get("/v2/cons/probe").header("authorization", "cons-token"))
                .andExpect(content().json("{\"success\":false,\"message\":\"Consultant not found\"}", true));
    }

    @Test
    void migrationWriteGateStillBlocksAuthenticatedWrites() throws Exception {
        mvc.perform(post("/v2/v1/user/probe").header("authorization", "cons-token")
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isOk()).andExpect(header().string("X-VedicMeet-Migration-Write", "disabled"))
                .andExpect(jsonPath("$.success").value(false));
    }

    @Test
    void subAdminCanReachApprovalWriteGateButOnlyViaAuthorizationHeader() throws Exception {
        mvc.perform(put("/v2/admin/consultant/approve").header("authorization", "Bearer sub-admin-token")
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isOk()).andExpect(header().string("X-VedicMeet-Migration-Write", "disabled"));
        mvc.perform(put("/v2/admin/consultant/approve").header("vm-user-auth", "sub-admin-token")
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(content().json("{\"success\":false,\"message\":\"Authorization token required\"}", true));
        mvc.perform(put("/v2/admin/consultant/approve").header("authorization", "cons-token")
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(content().json("{\"success\":false,\"message\":\"Invalid token\"}", true));
        verifyNoInteractions(registrations, media);
    }

    @Test
    void jsonIsReplayedToControllerAndOversizedJsonIsRejected() throws Exception {
        mvc.perform(post("/v2/echo").contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"test\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.name").value("test"));
        mvc.perform(post("/v2/echo").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"p\":\"" + "x".repeat(NodeBodyParserFilter.LIMIT_BYTES) + "\"}"))
                .andExpect(status().isPayloadTooLarge());
    }

    @Test
    void explicitNullsAreRetainedButAbsentFieldsAreNotInvented() throws Exception {
        mvc.perform(post("/v2/echo").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"explicit\":null,\"nested\":{\"value\":null}}"))
                .andExpect(status().isOk())
                .andExpect(content().json("{\"explicit\":null,\"nested\":{\"value\":null}}", true));
        mvc.perform(get("/v2/document"))
                .andExpect(content().json("{\"explicit\":null,\"nested\":{\"value\":null}}", true));
    }

    @Test
    void unmatchedRouteAndWrongMethodUseMigratedCatchAll() throws Exception {
        mvc.perform(get("/v2/not-registered"))
                .andExpect(status().isOk())
                .andExpect(content().json("{\"success\":false,\"message\":\"Incorrect route\"}", true));
        mvc.perform(delete("/v2/echo"))
                .andExpect(status().isOk())
                .andExpect(content().json("{\"success\":false,\"message\":\"Incorrect route\"}", true));
        mvc.perform(get("/not-registered")).andExpect(status().isNotFound());
    }

    @RestController
    static class ProbeController {
        @GetMapping({"/v2/user/probe", "/v2/v1/user/probe"})
        @RequireRole(Role.USER)
        public Map<String, Object> read() { return Map.of("success", true); }

        @GetMapping("/v2/cons/probe")
        @RequireRole(Role.CONSULTANT)
        public Map<String, Object> consultant() { return Map.of("success", true); }

        @PostMapping({"/v2/user/probe", "/v2/v1/user/probe"})
        @RequireRole(Role.USER)
        @MigrationWrite
        public Map<String, Object> write() { throw new AssertionError("Write gate bypassed"); }

        @PostMapping("/v2/echo")
        public Map<String, Object> echo(@RequestBody Map<String, Object> body) { return body; }

        @GetMapping("/v2/document")
        public Document document() {
            return new Document("explicit", null).append("nested", new Document("value", null));
        }
    }
}
