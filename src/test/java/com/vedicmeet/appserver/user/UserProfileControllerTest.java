package com.vedicmeet.appserver.user;

import com.vedicmeet.appserver.crypto.CryptoService;
import com.vedicmeet.appserver.media.MediaUploadService;
import com.vedicmeet.appserver.security.AuthPrincipal;
import com.vedicmeet.appserver.security.AuthUserService;
import com.vedicmeet.appserver.security.CurrentUserArgumentResolver;
import com.vedicmeet.appserver.security.JwtAuthFilter;
import org.bson.Document;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.Map;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class UserProfileControllerTest {
    private final UserProfileService profiles = mock(UserProfileService.class);
    private final AuthUserService users = mock(AuthUserService.class);
    private final CryptoService crypto = mock(CryptoService.class);
    private final MediaUploadService uploads = mock(MediaUploadService.class);
    private final AuthPrincipal principal = new AuthPrincipal(Map.of("role", "user"));
    private final Document actor = new Document("_id", "user");
    private MockMvc http;

    @BeforeEach void setup() {
        when(users.load(principal)).thenReturn(actor);
        when(profiles.updateUser(anyMap(), eq(actor), nullable(String.class))).thenReturn(actor);
        http = MockMvcBuilders.standaloneSetup(new UserController(profiles, users, crypto, uploads))
                .setCustomArgumentResolvers(new CurrentUserArgumentResolver()).build();
    }

    @Test void savesPlainMobileFormFieldsAndImage() throws Exception {
        when(uploads.upload(any(), eq("user"))).thenReturn("uploaded-image");
        http.perform(multipart("/v2/v1/user/update")
                        .file(new MockMultipartFile("profileImage", "photo.png", "image/png", new byte[]{1}))
                        .param("name", "Jane").param("gender", "female").param("email", "jane@example.com")
                        .requestAttr(JwtAuthFilter.PRINCIPAL_ATTR, principal)
                        .with(request -> { request.setMethod("PUT"); return request; }))
                .andExpect(status().isOk()).andExpect(jsonPath("$.success").value(true));
        verify(profiles).updateUser(Map.of("name", "Jane", "gender", "female", "email", "jane@example.com"),
                actor, "uploaded-image");
        verifyNoInteractions(crypto);
    }

    @Test void encryptedFormStillUsesDecryptedFields() throws Exception {
        when(crypto.decryptToMap("encrypted")).thenReturn(Map.of("name", "Jane"));
        http.perform(multipart("/v2/user/update").param("reqData", "encrypted")
                        .requestAttr(JwtAuthFilter.PRINCIPAL_ATTR, principal)
                        .with(request -> { request.setMethod("PUT"); return request; }))
                .andExpect(status().isOk()).andExpect(jsonPath("$.success").value(true));
        verify(profiles).updateUser(Map.of("name", "Jane"), actor, null);
    }
}
