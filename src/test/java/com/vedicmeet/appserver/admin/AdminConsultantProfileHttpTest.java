package com.vedicmeet.appserver.admin;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vedicmeet.appserver.migration.MigrationWriteInterceptor;
import com.vedicmeet.appserver.security.*;
import com.vedicmeet.appserver.web.ValidationException;
import org.bson.Document;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.Map;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class AdminConsultantProfileHttpTest {
    private final AdminConsultantService service = mock(AdminConsultantService.class);
    private final AuthPrincipal admin = new AuthPrincipal(Map.of("role", Role.ADMIN));
    private MockMvc mvc(boolean writes) {
        AuthUserService accounts = mock(AuthUserService.class); when(accounts.loadForHttp(any())).thenReturn(new Document("status", true));
        return MockMvcBuilders.standaloneSetup(new AdminConsultantController(service))
                .addInterceptors(new RoleInterceptor(accounts), new MigrationWriteInterceptor(writes, new ObjectMapper())).build();
    }
    @Test void multipartCreatePassesRealFileAndRepeatedFieldsWithoutChangingSuccessEnvelope() throws Exception {
        MockMultipartFile file = new MockMultipartFile("profileImage", "sample.png", "image/png", new byte[]{1});
        when(service.addConsultant(anyMap(), any())).thenReturn(new Document("_id", "test-consultant"));
        mvc(true).perform(multipart("/v2/admin/consultant/add").file(file).param("email", "test@example.com").param("language", "one", "two")
                        .requestAttr(JwtAuthFilter.PRINCIPAL_ATTR, admin))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(200)).andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.message").value("Consultant created successfully")).andExpect(jsonPath("$.result._id").value("test-consultant"));
        verify(service).addConsultant(argThat(body -> java.util.List.of("one", "two").equals(body.get("language"))), eq(file));
    }
    @Test void multipartPutUsesTheUpdateServiceAndPreservesTheFile() throws Exception {
        MockMultipartFile file = new MockMultipartFile("profileImage", "sample.png", "image/png", new byte[]{1});
        when(service.updateConsultant(anyMap(), any())).thenReturn(new Document("_id", "test-consultant"));
        mvc(true).perform(multipart(HttpMethod.PUT, "/v2/admin/consultant/update").file(file).param("consultantId", "test-id")
                        .requestAttr(JwtAuthFilter.PRINCIPAL_ATTR, admin)).andExpect(status().isOk()).andExpect(jsonPath("$.success").value(true));
        verify(service).updateConsultant(argThat(body -> "test-id".equals(body.get("consultantId"))), eq(file));
    }
    @Test void jsonAndFormRequestsRemainSupported() throws Exception {
        when(service.addConsultant(anyMap())).thenReturn(new Document("_id", "test-consultant"));
        MockMvc mvc = mvc(true);
        mvc.perform(post("/v2/admin/consultant/add").contentType(MediaType.APPLICATION_JSON).content("{\"email\":\"test@example.com\"}")
                .requestAttr(JwtAuthFilter.PRINCIPAL_ATTR, admin)).andExpect(jsonPath("$.success").value(true));
        mvc.perform(post("/v2/admin/consultant/add").contentType(MediaType.APPLICATION_FORM_URLENCODED).param("email", "test@example.com")
                .requestAttr(JwtAuthFilter.PRINCIPAL_ATTR, admin)).andExpect(jsonPath("$.success").value(true));
    }
    @Test void joiFailureHasHttp400AndExactArrayResultEnvelope() throws Exception {
        when(service.addConsultant(anyMap())).thenThrow(new ValidationException("\"email\" is required"));
        mvc(true).perform(post("/v2/admin/consultant/add").contentType(MediaType.APPLICATION_JSON).content("{}")
                        .requestAttr(JwtAuthFilter.PRINCIPAL_ATTR, admin)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(400)).andExpect(jsonPath("$.error").value(false)).andExpect(jsonPath("$.result").isArray());
    }
    @Test void logicalFailureUsesNodeSimpleFailureWithoutExtraCodeOrResult() throws Exception {
        when(service.addConsultant(anyMap())).thenThrow(new IllegalArgumentException("EMAIL_EXIST"));
        mvc(true).perform(post("/v2/admin/consultant/add").contentType(MediaType.APPLICATION_JSON).content("{}")
                        .requestAttr(JwtAuthFilter.PRINCIPAL_ATTR, admin)).andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("This Email is already in use")).andExpect(jsonPath("$.code").doesNotExist())
                .andExpect(jsonPath("$.result").doesNotExist());
    }
    @Test void noContentTypeStillRoutesToRequiredBodyValidation() throws Exception {
        when(service.addConsultant(isNull())).thenThrow(new ValidationException("\"email\" is required"));
        mvc(true).perform(post("/v2/admin/consultant/add").requestAttr(JwtAuthFilter.PRINCIPAL_ATTR, admin))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").value("\"email\" is required"));
    }
    @Test void globalWriteGateStopsMultipartBeforeAnyServiceOrProvider() throws Exception {
        mvc(false).perform(multipart("/v2/admin/consultant/add").file(new MockMultipartFile("profileImage", "sample.png", "image/png", new byte[]{1}))
                        .requestAttr(JwtAuthFilter.PRINCIPAL_ATTR, admin)).andExpect(header().string("X-VedicMeet-Migration-Write", "disabled"));
        verifyNoInteractions(service);
    }
    @Test void duplicateProfileFilesFailWithoutSelectingOneOrMutatingAnAccount() throws Exception {
        for (HttpMethod method : java.util.List.of(HttpMethod.POST, HttpMethod.PUT)) {
            String path = method == HttpMethod.POST ? "/v2/admin/consultant/add" : "/v2/admin/consultant/update";
            mvc(true).perform(multipart(method, path)
                            .file(new MockMultipartFile("profileImage", "one.png", "image/png", new byte[]{1}))
                            .file(new MockMultipartFile("profileImage", "two.png", "image/png", new byte[]{2}))
                            .requestAttr(JwtAuthFilter.PRINCIPAL_ATTR, admin))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.success").value(false))
                    .andExpect(jsonPath("$.message").value("Only one profileImage file is supported"))
                    .andExpect(jsonPath("$.code").doesNotExist());
        }
        verifyNoInteractions(service);
    }
    @Test void userRoleCannotMutateAdminConsultants() throws Exception {
        mvc(true).perform(post("/v2/admin/consultant/add").contentType(MediaType.APPLICATION_JSON).content("{}")
                        .requestAttr(JwtAuthFilter.PRINCIPAL_ATTR, new AuthPrincipal(Map.of("role", Role.USER))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.message").value("Invalid token")); verifyNoInteractions(service);
    }
}
