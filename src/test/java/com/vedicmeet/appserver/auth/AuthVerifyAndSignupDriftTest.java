package com.vedicmeet.appserver.auth;

import com.vedicmeet.appserver.auth.cache.AuthDocumentCache;
import com.vedicmeet.appserver.auth.dto.LegacyAuthResponse;
import com.vedicmeet.appserver.auth.repository.AuthRepository;
import com.vedicmeet.appserver.auth.service.AuthAppVersionService;
import com.vedicmeet.appserver.auth.service.AuthTokenFactory;
import com.vedicmeet.appserver.auth.service.DeviceService;
import com.vedicmeet.appserver.auth.service.OtpAuthService;
import com.vedicmeet.appserver.auth.service.RegistrationIntegrationService;
import com.vedicmeet.appserver.auth.service.UserAuthService;
import com.vedicmeet.appserver.auth.service.ZodiacCalculator;
import com.vedicmeet.appserver.auth.validation.AuthRequestValidator;
import com.vedicmeet.appserver.auth.provider.SocialIdentityVerifier;
import com.vedicmeet.appserver.config.AppConstants;
import com.vedicmeet.appserver.security.AuthPrincipal;
import com.vedicmeet.appserver.security.AuthUserService;
import com.vedicmeet.appserver.security.JwtAuthFilter;
import com.vedicmeet.appserver.security.TokenRevocationService;
import com.vedicmeet.appserver.web.IpAddressController;
import org.bson.Document;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.bind.annotation.PostMapping;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Node 554e0d9: GET /auth/verify (401, consultant status checks), consultant signup casing, GET /ip-address. */
class AuthVerifyAndSignupDriftTest {

    private static AuthPrincipal principal(String role, String phone, String email) {
        java.util.Map<String, Object> claims = new java.util.HashMap<>();
        claims.put("role", role);
        claims.put("phone", phone);
        claims.put("phonePrefix", "91");
        if (email != null) claims.put("email", email);
        return new AuthPrincipal(claims);
    }

    private final AuthRepository repository = mock(AuthRepository.class);
    private final AuthAppVersionService versions = mock(AuthAppVersionService.class);
    private final UserAuthService users = new UserAuthService(repository, new AuthRequestValidator(),
            mock(OtpAuthService.class), mock(DeviceService.class), mock(AuthTokenFactory.class),
            mock(SocialIdentityVerifier.class), mock(RegistrationIntegrationService.class),
            mock(AuthDocumentCache.class), mock(TokenRevocationService.class), new ZodiacCalculator(),
            new AppConstants("test-bucket", "ap-south-1"), versions, true);

    @Test
    void aBadOrExpiredTokenIs401InvalidOrExpiredToken() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setAttribute(JwtAuthFilter.AUTH_ERROR_ATTR, "invalid");
        UserAuthService stub = mock(UserAuthService.class);
        when(stub.authAppDetails("android", "user")).thenReturn(new Document());

        ResponseEntity<LegacyAuthResponse> response = new MobileAuthController(
                mock(OtpAuthService.class), stub, mock(AuthUserService.class))
                .verify(null, request, "android", "user");

        assertEquals(401, response.getStatusCode().value());
        assertFalse(response.getBody().isSuccess());
        assertEquals("Invalid or expired token", response.getBody().getMessage());
        assertNull(response.getBody().getData());
    }

    @Test
    void aMissingAccountIsHttp200WithSuccessFalseAndTheNodeMessage() {
        UserAuthService stub = mock(UserAuthService.class);
        AuthPrincipal consultant = principal(com.vedicmeet.appserver.security.Role.CONSULTANT, "9000000010", null);
        when(stub.verifyCurrent(consultant, "android", "cons"))
                .thenThrow(new UserAuthService.AccountNotFound("Consultant not found"));

        ResponseEntity<LegacyAuthResponse> response = new MobileAuthController(
                mock(OtpAuthService.class), stub, mock(AuthUserService.class))
                .verify(consultant, new MockHttpServletRequest(), "android", "cons");

        assertEquals(200, response.getStatusCode().value());
        assertFalse(response.getBody().isSuccess());
        assertEquals("Consultant not found", response.getBody().getMessage());
    }

    @Test
    void aConsultantMustBeVerifiedActiveAndNotDeleted() {
        when(versions.details("android", "cons")).thenReturn(new Document("APP_VERSION", "1"));
        AuthPrincipal token = principal(com.vedicmeet.appserver.security.Role.CONSULTANT, "9000000010", null);
        Document consultant = new Document("name", "Acharya").append("profileImage", "p.png");
        when(repository.findVerifiedActiveConsultantByPhone("9000000010", "91")).thenReturn(consultant);

        Map<String, Object> data = users.verifyCurrent(token, "android", "cons");

        assertEquals(true, data.get("hasRecentExploreContent"));
        assertEquals("Acharya", ((Document) data.get("consultant")).getString("name"));
        assertTrue(((Document) data.get("consultant")).getString("profileImage").endsWith("p.png"));

        when(repository.findVerifiedActiveConsultantByPhone("9000000010", "91")).thenReturn(null);
        assertEquals("Consultant not found", assertThrows(UserAuthService.AccountNotFound.class,
                () -> users.verifyCurrent(token, "android", "cons")).getMessage());
    }

    @Test
    void aUserIsLookedUpByEmailWhenTheTokenHasOneElseByPhone() {
        when(versions.details("android", "user")).thenReturn(new Document());
        Document byEmail = new Document("name", "E"), byPhone = new Document("name", "P");
        when(repository.findActiveUserByDetailsEmail("a@b.c")).thenReturn(byEmail);
        when(repository.findActiveUserByPhone("9000000001", "91")).thenReturn(byPhone);

        assertEquals("E", ((Document) users.verifyCurrent(principal(com.vedicmeet.appserver.security.Role.USER, "9000000001", "a@b.c"),
                "android", "user").get("user")).getString("name"));
        assertEquals("P", ((Document) users.verifyCurrent(principal(com.vedicmeet.appserver.security.Role.USER, "9000000001", null),
                "android", "user").get("user")).getString("name"));

        when(repository.findActiveUserByPhone("9000000001", "91")).thenReturn(null);
        assertEquals("User not found", assertThrows(UserAuthService.AccountNotFound.class,
                () -> users.verifyCurrent(principal(com.vedicmeet.appserver.security.Role.USER, "9000000001", null), "android", "user")).getMessage());
    }

    @Test
    void anAdminTokenOnlyGetsTheAppDetails() {
        when(versions.details("android", "user")).thenReturn(new Document("APP_VERSION", "1"));
        Map<String, Object> data = users.verifyCurrent(principal(com.vedicmeet.appserver.security.Role.ADMIN, null, null), "android", "user");
        assertEquals(Set.of("appDetails"), data.keySet());
    }

    @Test
    void consultantSignupAnswersToBothCasings() throws Exception {
        for (Class<?>[] params : List.of(
                new Class<?>[]{com.vedicmeet.appserver.auth.dto.AuthRequests.ConsultantSignupRequest.class},
                new Class<?>[]{Map.class, org.springframework.web.multipart.MultipartFile.class})) {
            String name = params.length == 1 ? "signUpJson" : "signUpMultipart";
            var method = ConsultantAuthController.class.getMethod(name, params);
            List<String> paths = Arrays.asList(method.getAnnotation(PostMapping.class).value());
            assertEquals(List.of("/v2/v1/cons/signUp", "/v2/v1/cons/signup"), paths);
        }
    }

    @Test
    void ipAddressEchoesTheForwardedHeaderAsSentElseTheSocketAddressWithoutACodeField() {
        @SuppressWarnings("unchecked")
        Map<String, Object> viaProxy = IpAddressController.body("1.2.3.4, 10.0.0.1", "10.0.0.9");
        assertEquals(Map.of("ipAddress", "1.2.3.4, 10.0.0.1"), viaProxy.get("data"));
        assertEquals(true, viaProxy.get("success"));
        assertFalse(viaProxy.containsKey("code"));
        assertEquals("IP address retrieved successfully", viaProxy.get("message"));
        assertEquals(Map.of("ipAddress", "10.0.0.9"), IpAddressController.body(null, "10.0.0.9").get("data"));
        assertEquals(Map.of("ipAddress", "10.0.0.9"), IpAddressController.body("", "10.0.0.9").get("data"));
    }
}
