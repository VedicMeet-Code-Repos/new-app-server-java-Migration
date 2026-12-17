package com.vedicmeet.appserver.session;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vedicmeet.appserver.security.AuthPrincipal;
import com.vedicmeet.appserver.security.AuthUserService;
import com.vedicmeet.appserver.security.CurrentUserArgumentResolver;
import com.vedicmeet.appserver.security.JwtAuthFilter;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Real MVC binding/serialization with fake storage/providers; authentication is tested separately. */
class ConsultationHttpContractTest {
    private MockMvc mvc;
    private UserSessionReadService reads;
    private UserSessionCommandService commands;
    private SessionBookingService bookings;
    private AuthPrincipal principal;

    @BeforeEach
    void setup() {
        AuthUserService users = mock(AuthUserService.class);
        reads = mock(UserSessionReadService.class);
        commands = mock(UserSessionCommandService.class);
        bookings = mock(SessionBookingService.class);
        // Mockito returns empty Maps by default. The real read service returns null for no row.
        when(reads.progressCall(anyString())).thenReturn(null);
        when(reads.todayQuickQuery(anyString(), anyString())).thenReturn(null);
        principal = new AuthPrincipal(Map.of("role", "user", "phone", "7000000001", "phonePrefix", "91"));
        when(users.load(principal)).thenReturn(new Document("_id", new ObjectId()));
        when(bookings.chatServerReady()).thenReturn(true);
        var controller = new UserSessionController(reads, users, bookings, mock(BookingHttpResponseService.class), mock(BookingResponsePublication.class), mock(UserSessionCouponService.class),
                mock(UserFixedSessionBookingService.class), commands,
                true, true, true, true, true, true, true);
        mvc = MockMvcBuilders.standaloneSetup(controller)
                .setCustomArgumentResolvers(new CurrentUserArgumentResolver()).build();
    }

    @ParameterizedTest
    @ValueSource(strings = {"/v2/user/session", "/v2/v1/user/session"})
    void missingProgressPreservesHttp200BusinessError(String base) throws Exception {
        mvc.perform(post(base + "/get-progress-call")
                        .requestAttr(JwtAuthFilter.PRINCIPAL_ATTR, principal))
                .andExpect(status().isOk())
                .andExpect(content().json("{\"success\":false,\"message\":\"No call in progress\"}", true));
    }

    @ParameterizedTest
    @ValueSource(strings = {"/v2/user/session", "/v2/v1/user/session"})
    void quickQueryDailyLimitRetainsStringCodeAndMessage(String base) throws Exception {
        when(commands.createQuickQuery(any(), any())).thenThrow(new UserSessionCommandService.DailyQueryLimitException());
        mvc.perform(post(base + "/create-query").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"queryText\":\"Career?\"}")
                        .requestAttr(JwtAuthFilter.PRINCIPAL_ATTR, principal))
                .andExpect(status().isOk()).andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.code").value("DAILY_LIMIT"))
                .andExpect(jsonPath("$.message").value("You have already submitted a query today. You can submit again tomorrow."));
    }

    @Test
    void chatTimeoutPreservesEmptyDataAndBusinessFailure() throws Exception {
        when(reads.consultantFollowUps(anyString())).thenThrow(new IllegalStateException("Chat request timed out"));
        mvc.perform(get("/v2/user/session/consultant-follow-up-messages")
                        .requestAttr(JwtAuthFilter.PRINCIPAL_ATTR, principal))
                .andExpect(status().isOk())
                .andExpect(content().json("{\"success\":false,\"message\":\"Chat request timed out\",\"data\":[]}", true));
    }

    @Test
    void unavailableBookingPreservesHttp200Business400AndErrorMessage() throws Exception {
        when(bookings.book(any(), any())).thenThrow(new SessionBookingService.ConsultantUnavailableException("Unavailable"));
        mvc.perform(post("/v2/user/session/book").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"sessionMeta\":{\"mode\":\"chat\",\"consultantId\":\"fake\"}}")
                        .requestAttr(JwtAuthFilter.PRINCIPAL_ATTR, principal))
                .andExpect(status().isOk())
                .andExpect(content().json("{\"success\":false,\"message\":\"Unavailable\",\"code\":400,\"error\":\"Unavailable\"}", true));
    }

    @Test
    void rechargeExtensionPreservesLegacyMisspelling() throws Exception {
        when(commands.rechargeStatus(any(), any())).thenReturn("successfull_extended");
        mvc.perform(post("/v2/user/session/recharge-status").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"extend\",\"waitlistId\":\"fake\"}")
                        .requestAttr(JwtAuthFilter.PRINCIPAL_ATTR, principal))
                .andExpect(status().isOk())
                .andExpect(content().json("{\"success\":true,\"data\":\"successfull_extended\"}", true));
    }

    @Test
    void noQuickQueryRetainsNodeFailureRatherThanEmptySuccess() throws Exception {
        mvc.perform(get("/v2/user/session/today-quick-query")
                        .requestAttr(JwtAuthFilter.PRINCIPAL_ATTR, principal))
                .andExpect(status().isOk())
                .andExpect(content().json("{\"success\":false,\"message\":\"No query found\"}", true));
    }
}
