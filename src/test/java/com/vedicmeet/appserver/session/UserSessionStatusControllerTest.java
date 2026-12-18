package com.vedicmeet.appserver.session;

import com.vedicmeet.appserver.consultant.ConsultantSessionExtrasController;
import com.vedicmeet.appserver.consultant.ConsultantUserStatsService;
import com.vedicmeet.appserver.security.AuthPrincipal;
import com.vedicmeet.appserver.security.Role;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/** HTTP contract of the Node 554e0d9 routes: always HTTP 200 {success:false} except where Node uses 401/500. */
class UserSessionStatusControllerTest {

    private final UserSessionStatusService service = mock(UserSessionStatusService.class);
    private final UserSessionStatusController controller = new UserSessionStatusController(service);
    private final AuthPrincipal user = new AuthPrincipal(Map.of("role", Role.USER, "_id", "u1"));

    @Test
    void missingWaitlistIdIsNodesSuccessFalseMessage() {
        for (Object falsy : new Object[]{null, "", 0, false}) {
            Map<String, Object> body = new java.util.HashMap<>();
            body.put("waitlistID", falsy);
            var response = controller.privateSessionStatus(user, body);
            assertEquals(false, response.get("success"));
            assertEquals("waitlistID is required", response.get("message"));
        }
        assertEquals("waitlistID is required", controller.privateSessionStatus(user, null).get("message"));
        verifyNoInteractions(service);
    }

    @Test
    void successUsesTheStateMessageAndWrapsTheData() {
        when(service.privateSessionStatus(eq("u1"), eq("W1"), anyLong())).thenReturn(Map.of("status", "accepted"));
        var response = controller.privateSessionStatus(user, Map.of("waitlistID", "W1"));
        assertEquals(true, response.get("success"));
        assertEquals("state", response.get("message"));
        assertEquals(Map.of("status", "accepted"), response.get("data"));
    }

    @Test
    void unknownWaitlistAndFailuresAreHttp200Failures() {
        when(service.privateSessionStatus(eq("u1"), eq("W2"), anyLong())).thenReturn(null);
        assertEquals(false, controller.privateSessionStatus(user, Map.of("waitlistID", "W2")).get("success"));
        when(service.privateSessionStatus(eq("u1"), eq("W3"), anyLong())).thenThrow(new IllegalStateException("redis down"));
        var failed = controller.privateSessionStatus(user, Map.of("waitlistID", "W3"));
        assertEquals(false, failed.get("success"));
        assertEquals("redis down", failed.get("message"));
    }

    @Test
    void lastDisconnectedConsultantAnswers200WithDataOrNull() {
        when(service.lastDisconnectedConsultant("u1")).thenReturn(Map.of("consultantId", "c9"));
        var ok = controller.lastDisconnectedConsultant(user);
        assertEquals(200, ok.getStatusCode().value());
        assertEquals(Map.of("success", true, "data", Map.of("consultantId", "c9")), ok.getBody());

        when(service.lastDisconnectedConsultant("u1")).thenReturn(null);
        assertNull(controller.lastDisconnectedConsultant(user).getBody().get("data"));
    }

    @Test
    void lastDisconnectedConsultantUsesNodeStatusCodes() {
        var noUser = controller.lastDisconnectedConsultant(new AuthPrincipal(Map.of("role", Role.USER)));
        assertEquals(401, noUser.getStatusCode().value());
        assertEquals("Unauthorized", noUser.getBody().get("message"));
        when(service.lastDisconnectedConsultant("u1")).thenThrow(new IllegalStateException("db"));
        var failed = controller.lastDisconnectedConsultant(user);
        assertEquals(500, failed.getStatusCode().value());
        assertEquals(false, failed.getBody().get("success"));
        assertNull(failed.getBody().get("data"));
    }

    @Test
    void consultantUserStatsUsesNodeUnauthorizedAndErrorCodes() {
        ConsultantSessionExtrasController extras = new ConsultantSessionExtrasController(
                mock(com.vedicmeet.appserver.security.AuthUserService.class),
                mock(com.vedicmeet.appserver.consultant.ConsultantDirectCallService.class),
                mock(com.vedicmeet.appserver.consultant.ConsultantStoreCouponService.class), true, true, true);
        ConsultantUserStatsService stats = mock(ConsultantUserStatsService.class);
        extras.setUserStats(stats);
        String id = new ObjectId().toHexString();
        AuthPrincipal cons = new AuthPrincipal(Map.of("role", Role.CONSULTANT, "_id", id));

        when(stats.userStats(any(ObjectId.class), any(), any())).thenReturn(Map.of("total", 0L));
        var ok = extras.userStats(cons, null, null, null, null, null, null, null);
        assertEquals(200, ok.getStatusCode().value());
        assertEquals(Map.of("success", true, "data", Map.of("total", 0L)), ok.getBody());

        assertEquals(401, extras.userStats(new AuthPrincipal(Map.of("role", Role.CONSULTANT)),
                null, null, null, null, null, null, null).getStatusCode().value());
        when(stats.userStats(any(ObjectId.class), any(), any())).thenThrow(new IllegalStateException("x"));
        assertEquals(500, extras.userStats(cons, null, null, null, null, null, null, null).getStatusCode().value());
    }
}
