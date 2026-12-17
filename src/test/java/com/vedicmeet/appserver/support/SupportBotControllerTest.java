package com.vedicmeet.appserver.support;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vedicmeet.appserver.crypto.CryptoService;
import com.vedicmeet.appserver.migration.MigrationWriteInterceptor;
import com.vedicmeet.appserver.security.*;
import com.vedicmeet.appserver.web.GlobalExceptionHandler;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class SupportBotControllerTest {
    private final ObjectMapper mapper = new ObjectMapper();
    private SupportBotCatalogService catalogs; private SupportBotReadsService reads;
    private SupportBotQueryService checks; private SupportBotTicketService tickets;
    private AuthUserService users; private CryptoService crypto; private Document actor;
    private final AuthPrincipal principal = new AuthPrincipal(Map.of("role", "user"));
    @BeforeEach void setup() {
        catalogs = mock(SupportBotCatalogService.class); reads = mock(SupportBotReadsService.class);
        checks = mock(SupportBotQueryService.class); tickets = mock(SupportBotTicketService.class);
        users = mock(AuthUserService.class); crypto = mock(CryptoService.class);
        actor = new Document("_id", new ObjectId()); when(users.load(any())).thenReturn(actor); when(users.loadForHttp(any())).thenReturn(actor);
    }
    private MockMvc app(boolean writes, boolean ticket) {
        return MockMvcBuilders.standaloneSetup(new SupportBotController(catalogs, reads, checks, tickets, users, crypto, ticket))
                .setCustomArgumentResolvers(new CurrentUserArgumentResolver()).setControllerAdvice(new GlobalExceptionHandler())
                .addInterceptors(new RoleInterceptor(users), new MigrationWriteInterceptor(writes, mapper)).build();
    }
    @Test void authIsRequiredOnAllEightSurfaces() throws Exception {
        MockMvc mvc = app(true, true);
        for (String path : List.of("/bot/categories", "/bot/subcategories", "/bot/queries", "/bot/recent-consultations", "/bot/recent-payments", "/catalog")) {
            mvc.perform(get("/v2/v1/support" + path)).andExpect(status().isOk()).andExpect(jsonPath("$.message").value("Authorization token required"));
        }
        for (String path : List.of("/queries/Q/check", "/bot/raise-ticket")) mvc.perform(post("/v2/v1/support" + path).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.message").value("Authorization token required"));
        verifyNoInteractions(catalogs, reads, checks, tickets);
    }
    @Test void categoryLanguageHeaderPriorityAndEnvelopeArePreserved() throws Exception {
        when(catalogs.categories("user", "hi")).thenReturn(List.of("Help"));
        app(false, false).perform(get("/v2/v1/support/bot/categories").requestAttr(JwtAuthFilter.PRINCIPAL_ATTR, principal)
                        .header("vm-user-language", "hi").header("app-language", "en").header("app-device-language", "kn"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.result[0]").value("Help"))
                .andExpect(jsonPath("$.message").value("Bot categories fetched successfully"));
        verify(catalogs).categories("user", "hi");
    }
    @Test void missingContentTypeDoesNotPreemptLegacyAuthenticationOrDisabledWriteGate() throws Exception {
        MockMvc mvc = app(false, false);
        for (String suffix : List.of("/queries/Q/check", "/bot/raise-ticket")) {
            mvc.perform(post("/v2/v1/support" + suffix)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.message").value("Authorization token required"));
        }
        mvc.perform(post("/v2/v1/support/bot/raise-ticket").requestAttr(JwtAuthFilter.PRINCIPAL_ATTR, principal))
                .andExpect(status().isOk()).andExpect(header().string("X-VedicMeet-Migration-Write", "disabled"));
        verifyNoInteractions(tickets, checks, catalogs, reads);
    }
    @Test void missingCategoryParametersHaveReal400WithObjectResult() throws Exception {
        MockMvc mvc = app(false, false);
        mvc.perform(get("/v2/v1/support/bot/subcategories").requestAttr(JwtAuthFilter.PRINCIPAL_ATTR, principal))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").value("mainCategory query parameter is required")).andExpect(jsonPath("$.result").isMap());
        mvc.perform(get("/v2/v1/support/bot/queries").requestAttr(JwtAuthFilter.PRINCIPAL_ATTR, principal).param("mainCategory", "A"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").value("mainCategory and subCategory query parameters are required"));
        verifyNoInteractions(catalogs);
    }
    @Test void catalogHasTopLevelPayloadAndActual304EmptyBody() throws Exception {
        MockMvc mvc = app(false, false);
        when(catalogs.catalog("user", "en", null)).thenReturn(new SupportBotCatalogService.Catalog(false, "\"abc\"", Map.of("version", "abc", "categories", List.of())));
        mvc.perform(get("/v2/v1/support/catalog").requestAttr(JwtAuthFilter.PRINCIPAL_ATTR, principal))
                .andExpect(status().isOk()).andExpect(header().string("ETag", "\"abc\""))
                .andExpect(jsonPath("$.version").value("abc")).andExpect(jsonPath("$.categories").isArray()).andExpect(jsonPath("$.result").doesNotExist());
        when(catalogs.catalog("user", "en", "W/\"abc\"")).thenReturn(new SupportBotCatalogService.Catalog(true, "\"abc\"", null));
        mvc.perform(get("/v2/v1/support/catalog").header("if-none-match", "W/\"abc\"").requestAttr(JwtAuthFilter.PRINCIPAL_ATTR, principal))
                .andExpect(status().isNotModified()).andExpect(content().string(""));
    }
    @Test void recentReadsUseActorAndModeFallbackNotRequestUserId() throws Exception {
        when(reads.consultations(actor.get("_id"), "voice")).thenReturn(List.of());
        app(false, false).perform(get("/v2/v1/support/bot/recent-consultations").param("type", "voice").param("userId", "OTHER")
                        .requestAttr(JwtAuthFilter.PRINCIPAL_ATTR, principal))
                .andExpect(status().isOk()).andExpect(jsonPath("$.result").isArray());
        verify(reads).consultations(actor.get("_id"), "voice");
    }
    @Test void recentReadFailureUsesArrayAndOtherReadFailureUsesObject() throws Exception {
        when(reads.payments(any())).thenThrow(new IllegalStateException("synthetic-internal-details"));
        when(catalogs.categories(anyString(), anyString())).thenThrow(new IllegalStateException("synthetic-internal-details"));
        MockMvc mvc = app(false, false);
        mvc.perform(get("/v2/v1/support/bot/recent-payments").requestAttr(JwtAuthFilter.PRINCIPAL_ATTR, principal))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(500)).andExpect(jsonPath("$.result").isArray());
        mvc.perform(get("/v2/v1/support/bot/categories").requestAttr(JwtAuthFilter.PRINCIPAL_ATTR, principal))
                .andExpect(status().isOk()).andExpect(jsonPath("$.result").isMap());
    }
    @Test void checkPassesWholeBodyPreserves404AndDoesNotRequireWriteFlag() throws Exception {
        when(checks.check(eq("Q"), anyMap(), eq(actor.get("_id")), eq("user"))).thenReturn(new SupportBotQueryService.CheckResult(404, Map.of("error", "QUERY_NOT_FOUND", "message", "Support query not found or inactive.")));
        app(false, false).perform(post("/v2/v1/support/queries/Q/check").requestAttr(JwtAuthFilter.PRINCIPAL_ATTR, principal)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"consultationId\":\"\",\"input\":{\"consultationId\":\"nested-is-not-used\"}}"))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.success").value(false)).andExpect(jsonPath("$.error").value("QUERY_NOT_FOUND"));
        verify(checks).check(eq("Q"), argThat(input -> input.containsKey("input") && "".equals(input.get("consultationId"))), eq(actor.get("_id")), eq("user"));
    }
    @ParameterizedTest @ValueSource(strings = {"{\"consultationId\":null}", "{\"transactionId\":[]}", "{\"input\":null}", "{\"input\":[]}"})
    void invalidCheckTypesFailBeforeCheckService(String body) throws Exception {
        app(false, false).perform(post("/v2/v1/support/queries/Q/check").requestAttr(JwtAuthFilter.PRINCIPAL_ATTR, principal)
                        .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isBadRequest());
        verifyNoInteractions(checks);
    }
    @Test void bothTicketGatesBlockBeforeValidationUploadOrThread() throws Exception {
        app(false, true).perform(post("/v2/v1/support/bot/raise-ticket").requestAttr(JwtAuthFilter.PRINCIPAL_ATTR, principal)
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isOk()).andExpect(header().string("X-VedicMeet-Migration-Write", "disabled"));
        app(true, false).perform(post("/v2/v1/support/bot/raise-ticket").requestAttr(JwtAuthFilter.PRINCIPAL_ATTR, principal)
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(503));
        verifyNoInteractions(tickets, crypto);
    }
    @Test void invalidEncryptedInputPreservesValidator500ErrorContractWithoutEchoingCipher() throws Exception {
        when(crypto.decryptToMap("test-invalid-cipher")).thenThrow(new IllegalArgumentException("test-sensitive-internal-cause"));
        app(true, true).perform(post("/v2/v1/support/queries/Q/check").requestAttr(JwtAuthFilter.PRINCIPAL_ATTR, principal)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reqData\":\"test-invalid-cipher\"}"))
                .andExpect(status().isInternalServerError()).andExpect(jsonPath("$.error").value(true))
                .andExpect(jsonPath("$.message").value("Internal server error during validation")).andExpect(jsonPath("$.result").isArray());
        verifyNoInteractions(checks, tickets);
    }
    @Test void multipartAndJsonTicketsKeepSourceSuccessAndDuplicateMessages() throws Exception {
        Map<String, Object> input = Map.of("mainCategory", "A", "subCategory", "B", "selectedQuery", "Question", "selectedQueryCode", "Q");
        when(tickets.raise(eq(input), eq(actor), eq("user"), isNull())).thenReturn(Map.of("ticketId", "T", "status", "open"));
        MockMvc mvc = app(true, true);
        mvc.perform(post("/v2/v1/support/bot/raise-ticket").requestAttr(JwtAuthFilter.PRINCIPAL_ATTR, principal)
                        .contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(input)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.message").value("Support ticket raised successfully"));
        when(tickets.raise(anyMap(), eq(actor), eq("user"), any())).thenReturn(Map.of("ticketId", "T", "isExisting", true));
        mvc.perform(multipart("/v2/v1/support/bot/raise-ticket").file(new MockMultipartFile("file", "test.png", "image/png", new byte[]{1}))
                        .param("mainCategory", "A").param("subCategory", "B").param("selectedQuery", "Question").param("selectedQueryCode", "Q")
                        .requestAttr(JwtAuthFilter.PRINCIPAL_ATTR, principal))
                .andExpect(status().isOk()).andExpect(jsonPath("$.message").value("Existing support ticket returned"));
    }
    @Test void urlencodedFormsReachTheSameReadAndWriteContracts() throws Exception {
        when(checks.check(eq("Q"), anyMap(), eq(actor.get("_id")), eq("user"))).thenReturn(new SupportBotQueryService.CheckResult(200, Map.of("outcome", "ok")));
        when(tickets.raise(anyMap(), eq(actor), eq("user"), isNull())).thenReturn(Map.of("ticketId", "T"));
        MockMvc mvc = app(true, true);
        mvc.perform(post("/v2/v1/support/queries/Q/check").contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .param("consultationId", "").requestAttr(JwtAuthFilter.PRINCIPAL_ATTR, principal))
                .andExpect(status().isOk()).andExpect(jsonPath("$.outcome").value("ok"));
        mvc.perform(post("/v2/v1/support/bot/raise-ticket").contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .param("mainCategory", "A").param("subCategory", "B").param("selectedQuery", "Question").param("selectedQueryCode", "Q")
                        .requestAttr(JwtAuthFilter.PRINCIPAL_ATTR, principal))
                .andExpect(status().isOk()).andExpect(jsonPath("$.result.ticketId").value("T"));
    }
}
