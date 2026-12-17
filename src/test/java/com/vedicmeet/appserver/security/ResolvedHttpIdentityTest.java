package com.vedicmeet.appserver.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vedicmeet.appserver.admin.AdminCouponsV2Service;
import com.vedicmeet.appserver.admin.AdminGalleryService;
import com.vedicmeet.appserver.content.GalleryController;
import com.vedicmeet.appserver.content.GalleryService;
import com.vedicmeet.appserver.migration.MigrationWriteInterceptor;
import com.vedicmeet.appserver.offer.*;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Real JWT -> filter -> account/role checks -> argument resolver -> real controllers.
 * Account lookup, money services and uploads are mocked; this is not Mongo/provider execution.
 * Source: cached Node 735a12d middle-wares.js assigns req.user from AuthCache, not JWT _id.
 */
class ResolvedHttpIdentityTest {
    static final String ACCOUNT = "000000000000000000000001";
    static final String OTHER = "000000000000000000000002";
    final ObjectMapper json = new ObjectMapper();
    final JwtService jwt = new JwtService("synthetic-identity-test-key-not-a-live-secret");
    final AuthUserService users = mock(AuthUserService.class);
    final TokenRevocationService revoked = mock(TokenRevocationService.class);
    final OfferAnalyticsService analytics = mock(OfferAnalyticsService.class);
    final AdminCouponsV2Service coupons = mock(AdminCouponsV2Service.class);
    final OfferConsumeService consume = mock(OfferConsumeService.class);
    final AdminGalleryService uploads = mock(AdminGalleryService.class);
    final Document account = new Document("_id", new ObjectId(ACCOUNT)).append("status", true);
    MockMvc http;

    @BeforeEach void setup() {
        when(users.loadForHttp(any())).thenReturn(account);
        when(users.tokenVersionValid(any(), any())).thenReturn(true);
        when(consume.applyManualCoupon(any(), any(), any(), any()))
                .thenReturn(Map.of("coupon", new Document("code", "SAVE10")));
        when(uploads.addGallery(anyMap(), any())).thenReturn(Map.of("uploaded", true));
        http = app(true);
    }

    MockMvc app(boolean writes) {
        JwtAuthFilter filter = new JwtAuthFilter(jwt);
        return MockMvcBuilders.standaloneSetup(
                        new OfferController(analytics, mock(OfferEngineService.class), consume, coupons),
                        new GalleryController(mock(GalleryService.class), uploads), new Probe())
                .addFilters(filter)
                .addInterceptors(new RoleInterceptor(users, revoked, filter),
                        new MigrationWriteInterceptor(writes, json))
                .setCustomArgumentResolvers(new CurrentUserArgumentResolver()).build();
    }

    Map<String, Object> phone(String role) {
        Map<String, Object> claims = new LinkedHashMap<>();
        claims.put("role", role); claims.put("phone", "9000000001"); claims.put("phonePrefix", "91");
        return claims;
    }

    void apply(Map<String, Object> claims) throws Exception {
        http.perform(post("/v2/v1/offers/v2/apply-coupon")
                        .header("Authorization", "Bearer " + jwt.sign(claims))
                        .contentType("application/json")
                        .content("{\"code\":\"SAVE10\",\"consultantId\":\"target-consultant\",\"mode\":\"AUDIO\",\"userId\":\"injected-user\",\"_id\":\"injected-account\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.message").value("Coupon applied successfully."))
                .andExpect(jsonPath("$.data.code").value("SAVE10"));
        verify(consume).applyManualCoupon(ACCOUNT, "SAVE10", "target-consultant", "AUDIO");
    }

    @ParameterizedTest @ValueSource(strings = {"user", "consultant", "cons"})
    void phoneOnlyJwtUsesResolvedAccountForCouponNotNullOrBodyIdentity(String role) throws Exception {
        apply(phone(role));
    }

    @Test void emailOnlyUserJwtUsesResolvedAccountForCoupon() throws Exception {
        apply(Map.of("role", Role.USER, "email", "synthetic@example.invalid"));
    }

    @Test void conflictingSignedIdDoesNotOverrideResolvedPhoneAccount() throws Exception {
        Map<String, Object> claims = phone(Role.USER); claims.put("_id", OTHER); apply(claims);
    }

    @Test void alreadyIdBearingJwtStillUsesTheResolvedAccount() throws Exception {
        Map<String, Object> claims = phone(Role.USER); claims.put("_id", ACCOUNT); apply(claims);
    }

    @Test void vmUserAuthHeaderStillResolvesCanonicalIdentity() throws Exception {
        http.perform(post("/v2/v1/offers/v2/apply-coupon").header("vm-user-auth", jwt.sign(phone(Role.USER)))
                        .contentType("application/json").content("{\"code\":\"SAVE10\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.success").value(true));
        verify(consume).applyManualCoupon(ACCOUNT, "SAVE10", null, null);
    }

    @ParameterizedTest @ValueSource(strings = {"user", "consultant"})
    void genuineLegacyHs256TokenNeedsNeitherJtiNorId(String role) throws Exception {
        String token = legacyToken(phone(role));
        assertFalse(jwt.verify(token).containsKey("jti"));
        assertFalse(jwt.verify(token).containsKey("_id"));
        http.perform(post("/v2/v1/offers/v2/apply-coupon").header("Authorization", "Bearer " + token)
                        .contentType("application/json").content("{\"code\":\"SAVE10\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.success").value(true));
        verify(consume).applyManualCoupon(ACCOUNT, "SAVE10", null, null);
    }

    @Test void socketAuthenticationKeepsRawTokenIdentityAndIsNotHydratedByHttpCode() throws Exception {
        var sockets = new com.vedicmeet.appserver.realtime.SocketHandshakeAuthenticator(jwt, revoked);
        AuthPrincipal phoneOnly = sockets.authenticate(legacyToken(phone(Role.USER)));
        assertNull(phoneOnly.getId()); assertNull(phoneOnly.getJti());
        Map<String, Object> claims = phone(Role.USER); claims.put("_id", OTHER);
        assertEquals(OTHER, sockets.authenticate(legacyToken(claims)).getId());
        verifyNoInteractions(users, consume, uploads);
    }

    @Test void consultantCouponReadReceivesCanonicalCaller() throws Exception {
        when(analytics.consultantCoupons(ACCOUNT)).thenReturn(java.util.List.of());
        http.perform(get("/v2/v1/offers/consultant/coupons")
                        .header("Authorization", "Bearer " + legacyToken(phone(Role.CONSULTANT))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.success").value(true));
        verify(analytics).consultantCoupons(ACCOUNT);
    }

    @Test void consultationCouponValidationReceivesCanonicalCaller() throws Exception {
        when(coupons.validateCouponForConsultation("SAVE10", "target-consultant", ACCOUNT, "AUDIO"))
                .thenReturn(Map.of("coupon", new Document("code", "SAVE10")));
        http.perform(post("/v2/v1/offers/v2/validate-coupon")
                        .header("Authorization", "Bearer " + legacyToken(phone(Role.USER)))
                        .contentType("application/json")
                        .content("{\"code\":\"SAVE10\",\"context\":\"CONSULTATION\",\"consultantId\":\"target-consultant\",\"mode\":\"AUDIO\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.success").value(true));
        verify(coupons).validateCouponForConsultation("SAVE10", "target-consultant", ACCOUNT, "AUDIO");
    }

    /** Independent Node/jsonwebtoken-compatible encoding: deliberately no Java sign() or jti. */
    String legacyToken(Map<String, Object> original) throws Exception {
        var encoder = java.util.Base64.getUrlEncoder().withoutPadding();
        Map<String, Object> claims = new LinkedHashMap<>(original);
        long now = java.time.Instant.now().getEpochSecond();
        claims.put("iat", now); claims.put("exp", now + 3600);
        String header = encoder.encodeToString("{\"alg\":\"HS256\",\"typ\":\"JWT\"}".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        String input = header + "." + encoder.encodeToString(json.writeValueAsBytes(claims));
        javax.crypto.Mac mac = javax.crypto.Mac.getInstance("HmacSHA256");
        mac.init(new javax.crypto.spec.SecretKeySpec(
                "synthetic-identity-test-key-not-a-live-secret".getBytes(java.nio.charset.StandardCharsets.UTF_8), "HmacSHA256"));
        return input + "." + encoder.encodeToString(mac.doFinal(input.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
    }

    @ParameterizedTest @ValueSource(strings = {"user", "consultant"})
    void galleryUploadUsesResolvedUploaderWithoutInvokingS3(String role) throws Exception {
        http.perform(multipart("/v2/v1/gallery/add").param("galleryType", "image")
                        .param("consultantId", OTHER).header("Authorization", "Bearer " + jwt.sign(phone(role))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.success").value(true));
        var body = org.mockito.ArgumentCaptor.forClass(Map.class);
        verify(uploads).addGallery(body.capture(), isNull());
        assertEquals(ACCOUNT, body.getValue().get("consultantId"));
    }

    @ParameterizedTest @ValueSource(strings = {"user", "consultant", "admin", "sub-admin"})
    void resolvedIdNeverRewritesSignedClaimsOrTokenVersion(String role) throws Exception {
        Map<String, Object> claims = phone(role); claims.put("_id", OTHER);
        claims.put("jti", "synthetic-jti"); claims.put("tokenVersion", 7);
        http.perform(get("/v2/identity-probe").header("Authorization", "Bearer " + jwt.sign(claims)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.id").value(ACCOUNT))
                .andExpect(jsonPath("$.claimId").value(OTHER)).andExpect(jsonPath("$.role").value(role))
                .andExpect(jsonPath("$.phone").value("9000000001"))
                .andExpect(jsonPath("$.jti").value("synthetic-jti"))
                .andExpect(jsonPath("$.version").value(7));
    }

    @Test void publicOptionalPrincipalIsNotHydratedOrGivenAQueryIdentity() throws Exception {
        Map<String, Object> claims = phone(Role.USER); claims.put("_id", OTHER);
        http.perform(get("/v2/public-identity-probe").param("_id", ACCOUNT)
                        .header("Authorization", "Bearer " + jwt.sign(claims)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.id").value(OTHER));
        verifyNoInteractions(users);
    }

    @Test void absentPrincipalIsStillNullOnAnOptionalPublicRoute() throws Exception {
        http.perform(get("/v2/public-identity-probe")).andExpect(status().isOk())
                .andExpect(jsonPath("$.absent").value(true));
    }

    @Test void missingAuthCannotBeReplacedByBodyIdentity() throws Exception {
        http.perform(post("/v2/v1/offers/v2/apply-coupon").contentType("application/json")
                        .content("{\"code\":\"SAVE10\",\"userId\":\"" + ACCOUNT + "\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.message").value("Authorization token required"));
        verifyNoInteractions(users, consume, uploads);
    }

    @Test void invalidSignatureStillReturns401BeforeAccountLookup() throws Exception {
        String token = new JwtService("a-different-synthetic-key").sign(phone(Role.USER));
        http.perform(get("/v2/identity-probe").header("Authorization", "Bearer " + token))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.message").value("Invalid token"));
        verifyNoInteractions(users, consume, uploads);
    }

    @Test void expiredJwtStillReturns401() throws Exception {
        http.perform(get("/v2/identity-probe").header("Authorization", "Bearer " + jwt.sign(phone(Role.USER), -1)))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(users, consume, uploads);
    }

    @Test void revokedJwtNeverGetsAResolvedAccountOrCallsBusinessLogic() throws Exception {
        when(revoked.isRevoked(any())).thenReturn(true);
        http.perform(get("/v2/identity-probe").header("Authorization", "Bearer " + jwt.sign(phone(Role.USER))))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(users, consume, uploads);
    }

    @Test void staleTokenVersionIsRejectedBeforeControllerArgumentResolution() throws Exception {
        when(users.tokenVersionValid(any(), any())).thenReturn(false);
        Map<String, Object> claims = phone(Role.USER); claims.put("tokenVersion", 8);
        http.perform(get("/v2/identity-probe").header("Authorization", "Bearer " + jwt.sign(claims)))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(consume, uploads);
    }

    @Test void missingAccountKeepsNode200FailureAndDoesNotConsumeCoupon() throws Exception {
        when(users.loadForHttp(any())).thenReturn(null);
        http.perform(post("/v2/v1/offers/v2/apply-coupon").header("Authorization", "Bearer " + jwt.sign(phone(Role.USER)))
                        .contentType("application/json").content("{\"code\":\"SAVE10\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.message").value("User not found"));
        verifyNoInteractions(consume, uploads);
    }

    @Test void adminRoleDoesNotGainAccessToMobileCouponWrite() throws Exception {
        http.perform(post("/v2/v1/offers/v2/apply-coupon").header("Authorization", "Bearer " + jwt.sign(phone(Role.ADMIN)))
                        .contentType("application/json").content("{\"code\":\"SAVE10\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.message").value("Invalid token"));
        verifyNoInteractions(users, consume, uploads);
    }

    @Test void disabledMigrationGateStillPreventsBothMoneyAndUploadServiceCalls() throws Exception {
        http = app(false); String token = jwt.sign(phone(Role.USER));
        http.perform(post("/v2/v1/offers/v2/apply-coupon").header("Authorization", "Bearer " + token)
                        .contentType("application/json").content("{\"code\":\"SAVE10\"}"))
                .andExpect(status().isOk()).andExpect(header().string("X-VedicMeet-Migration-Write", "disabled"));
        http.perform(multipart("/v2/v1/gallery/add").param("galleryType", "image")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andExpect(header().string("X-VedicMeet-Migration-Write", "disabled"));
        verifyNoInteractions(consume, uploads);
    }

    @Test void resolvedCopyKeepsRawPrincipalAndClaimsUnchanged() {
        Map<String, Object> claims = phone(Role.USER); claims.put("_id", OTHER);
        claims.put("email", "synthetic@example.invalid"); claims.put("jti", "synthetic-jti");
        claims.put("tokenVersion", 7); claims.put("exp", 12345L);
        AuthPrincipal raw = new AuthPrincipal(claims);
        var request = new org.springframework.mock.web.MockHttpServletRequest();
        request.setAttribute(JwtAuthFilter.PRINCIPAL_ATTR, raw);
        request.setAttribute(AuthUserService.AUTH_DOCUMENT_ATTR, account);
        AuthPrincipal resolved = resolve(request);
        assertNotSame(raw, resolved); assertEquals(ACCOUNT, resolved.getId());
        assertEquals(OTHER, raw.getId()); assertSame(claims, resolved.getClaims());
        assertSame(raw, request.getAttribute(JwtAuthFilter.PRINCIPAL_ATTR));
        assertEquals("91", resolved.getPhonePrefix()); assertEquals(raw.getEmail(), resolved.getEmail());
        assertEquals(12345L, resolved.getClaims().get("exp"));
    }

    @Test void missingTrustedAccountIdNeverFallsBackToConflictingSignedId() {
        var request = new org.springframework.mock.web.MockHttpServletRequest();
        AuthPrincipal raw = new AuthPrincipal(Map.of("role", Role.USER, "_id", OTHER));
        request.setAttribute(JwtAuthFilter.PRINCIPAL_ATTR, raw);
        request.setAttribute(AuthUserService.AUTH_DOCUMENT_ATTR, new Document("status", true));
        assertNull(resolve(request).getId());
        assertEquals(OTHER, raw.getId());
    }

    @Test void canonicalStringAccountIdIsSupportedWithoutRequiringAnObjectIdCast() {
        var request = new org.springframework.mock.web.MockHttpServletRequest();
        request.setAttribute(JwtAuthFilter.PRINCIPAL_ATTR, new AuthPrincipal(phone(Role.USER)));
        request.setAttribute(AuthUserService.AUTH_DOCUMENT_ATTR, new Document("_id", ACCOUNT));
        assertEquals(ACCOUNT, resolve(request).getId());
    }

    @Test void absentAccountDocumentReturnsTheSameUnresolvedPrincipal() {
        var request = new org.springframework.mock.web.MockHttpServletRequest();
        AuthPrincipal raw = new AuthPrincipal(phone(Role.USER));
        request.setAttribute(JwtAuthFilter.PRINCIPAL_ATTR, raw);
        assertSame(raw, resolve(request));
    }

    @Test void realRevocationServiceStillChecksAndRevokesTheSameSignedJtiAfterResolution() {
        var cache = mock(com.vedicmeet.appserver.cache.CacheService.class);
        var service = new TokenRevocationService(cache);
        Map<String, Object> claims = new LinkedHashMap<>(phone(Role.USER));
        claims.put("jti", "synthetic-revoked-jti");
        claims.put("exp", java.time.Instant.now().getEpochSecond() + 3600);
        var request = new org.springframework.mock.web.MockHttpServletRequest();
        AuthPrincipal raw = new AuthPrincipal(claims);
        request.setAttribute(JwtAuthFilter.PRINCIPAL_ATTR, raw);
        request.setAttribute(AuthUserService.AUTH_DOCUMENT_ATTR, account);
        AuthPrincipal resolved = resolve(request);
        when(cache.get("auth:revoked:synthetic-revoked-jti", Boolean.class)).thenReturn(true);
        assertTrue(service.isRevoked(raw)); assertTrue(service.isRevoked(resolved));
        service.revoke(resolved);
        verify(cache).set(eq("auth:revoked:synthetic-revoked-jti"), eq(true),
                longThat(ttl -> ttl > 3500 && ttl <= 3600));
        assertNull(raw.getId()); assertEquals(ACCOUNT, resolved.getId());
    }

    @Test void realTokenVersionCheckIsIdenticalForRawAndResolvedPrincipals() {
        var service = new AuthUserService(mock(org.springframework.data.mongodb.core.MongoTemplate.class));
        var request = new org.springframework.mock.web.MockHttpServletRequest();
        AuthPrincipal raw = new AuthPrincipal(Map.of("role", Role.USER, "tokenVersion", 7));
        request.setAttribute(JwtAuthFilter.PRINCIPAL_ATTR, raw);
        request.setAttribute(AuthUserService.AUTH_DOCUMENT_ATTR, account);
        AuthPrincipal resolved = resolve(request);
        assertTrue(service.tokenVersionValid(resolved, new Document("authTokenVersion", 7)));
        assertFalse(service.tokenVersionValid(resolved, new Document("authTokenVersion", 8)));
        assertEquals(service.tokenVersionValid(raw, new Document("authTokenVersion", 7)),
                service.tokenVersionValid(resolved, new Document("authTokenVersion", 7)));
    }

    AuthPrincipal resolve(org.springframework.mock.web.MockHttpServletRequest request) {
        return (AuthPrincipal) new CurrentUserArgumentResolver().resolveArgument(null, null,
                new org.springframework.web.context.request.ServletWebRequest(request), null);
    }

    @RestController static class Probe {
        @GetMapping("/v2/identity-probe")
        @RequireRole({Role.USER, Role.CONSULTANT, Role.ADMIN, Role.SUB_ADMIN})
        Map<String, Object> protectedIdentity(@CurrentUser AuthPrincipal principal) { return view(principal); }
        @GetMapping("/v2/public-identity-probe")
        Map<String, Object> publicIdentity(@CurrentUser AuthPrincipal principal) { return view(principal); }
        Map<String, Object> view(AuthPrincipal principal) {
            if (principal == null) return Map.of("absent", true);
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("id", principal.getId()); result.put("claimId", principal.getClaims().get("_id"));
            result.put("role", principal.getRole()); result.put("phone", principal.getPhone());
            result.put("jti", principal.getJti()); result.put("version", principal.getTokenVersion());
            return result;
        }
    }
}
