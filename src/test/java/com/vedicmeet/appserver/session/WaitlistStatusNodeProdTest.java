package com.vedicmeet.appserver.session;

import org.bson.Document;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** GET /user/session/waitlist-status as Node prod 735a12d answers it. */
class WaitlistStatusNodeProdTest {

    @Test
    void countsByDeviceWhenTheUserHasOne() {
        assertEquals(new Document("deviceUsedToken", "dev-9").append("status", "completed"),
                UserSessionReadService.completedWaitlistQuery("dev-9", "u1"));
    }

    @Test
    void fallsBackToUserIdWithoutADevice() {
        assertEquals(new Document("user_id", "u1").append("status", "completed"),
                UserSessionReadService.completedWaitlistQuery(null, "u1"));
    }

    @Test
    void failureDataIsNodesDefaultBlock() {
        Map<String, Object> data = UserSessionReadService.defaultWaitlistStatusData();
        assertEquals(Arrays.asList("totalWalletTransactions", "totalConsultationTaken",
                "isFirstChatAlreadyTakenAndCancelledByUser", "consultancyAccessbilities",
                "alreadyTakenConsultancies", "canceledORMissedConsultancies", "isUserOnCall",
                "userMasterSettings", "isUserAlreadyHasPlaystoreReview", "firstMinimumConsultancyMinutes"),
                new ArrayList<>(data.keySet()));
        assertEquals(0, data.get("totalWalletTransactions"));
        assertEquals(0, data.get("totalConsultationTaken"));
        assertEquals(false, data.get("isFirstChatAlreadyTakenAndCancelledByUser"));
        assertNull(data.get("consultancyAccessbilities"));
        assertEquals(new ArrayList<>(), data.get("alreadyTakenConsultancies"));
        assertEquals(new ArrayList<>(), data.get("canceledORMissedConsultancies"));
        assertEquals(false, data.get("isUserOnCall"));
        assertNull(data.get("userMasterSettings"));
        assertEquals(true, data.get("isUserAlreadyHasPlaystoreReview"));
        assertNull(data.get("firstMinimumConsultancyMinutes"));
    }
}
