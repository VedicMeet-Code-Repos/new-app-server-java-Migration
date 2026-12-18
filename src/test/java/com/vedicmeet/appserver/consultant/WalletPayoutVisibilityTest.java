package com.vedicmeet.appserver.consultant;

import com.mongodb.client.MongoCollection;
import com.mongodb.client.model.UpdateOptions;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import com.vedicmeet.appserver.admin.AdminPayoutController;
import com.vedicmeet.appserver.migration.MigrationWrite;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.mongodb.core.MongoTemplate;

import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static com.vedicmeet.appserver.testsupport.DriftMongoMocks.collection;
import static com.vedicmeet.appserver.testsupport.DriftMongoMocks.find;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Node 554e0d9 consultant wallet payout visibility (99034c0): the admin switch and walletPaymentInfo. */
class WalletPayoutVisibilityTest {

    private MongoTemplate mongo;
    private MongoCollection<Document> seeds;
    private MongoCollection<Document> payouts;

    @BeforeEach
    void setup() {
        mongo = mock(MongoTemplate.class);
        seeds = collection(mongo, Collections.SEED_MASTERS);
        payouts = collection(mongo, Collections.CONSULTANT_PAYOUTS);
    }

    private void stored(Document data) {
        var stub1 = find(List.of(new Document("for",
                WalletPayoutVisibility.SETTINGS_KEY).append("data", data)));
        when(seeds.find(any(Bson.class))).thenReturn(stub1);
    }

    @Test
    void noStoredRowMeansHidden() {
        var stub2 = find(List.of());
        when(seeds.find(any(Bson.class))).thenReturn(stub2);
        Map<String, Object> expected = new LinkedHashMap<>();
        expected.put("showOnWallet", false);
        expected.put("month", null);
        expected.put("year", null);
        expected.put("period", null);
        assertEquals(expected, WalletPayoutVisibility.get(mongo));
    }

    @Test
    void periodIsBuiltFromMonthAndYearAndOnlyShownWhenOn() {
        stored(new Document("showOnWallet", true).append("month", " March ").append("year", 2026));
        Map<String, Object> shown = WalletPayoutVisibility.get(mongo);
        assertEquals(true, shown.get("showOnWallet"));
        assertEquals("March 2026", shown.get("period"));

        stored(new Document("showOnWallet", false).append("month", "March").append("year", "2026"));
        Map<String, Object> hidden = WalletPayoutVisibility.get(mongo);
        assertEquals(false, hidden.get("showOnWallet"));
        assertNull(hidden.get("period"));
    }

    @Test
    void turningOnNeedsMonthAndYear() {
        var stub3 = find(List.of());
        when(seeds.find(any(Bson.class))).thenReturn(stub3);
        assertEquals("MONTH_AND_YEAR_REQUIRED", assertThrows(IllegalArgumentException.class,
                () -> WalletPayoutVisibility.set(mongo, Map.of("showOnWallet", true, "month", "March"))).getMessage());
    }

    @Test
    void turningOnStoresThePeriodWithAnUpsert() {
        var stub4 = find(List.of());
        when(seeds.find(any(Bson.class))).thenReturn(stub4);

        Map<String, Object> result = WalletPayoutVisibility.set(mongo,
                Map.of("showOnWallet", true, "month", "March", "year", "2026"));

        assertEquals("March 2026", result.get("period"));
        ArgumentCaptor<Bson> update = ArgumentCaptor.forClass(Bson.class);
        ArgumentCaptor<UpdateOptions> options = ArgumentCaptor.forClass(UpdateOptions.class);
        verify(seeds).updateOne(any(Bson.class), update.capture(), options.capture());
        assertEquals(true, options.getValue().isUpsert());
        Document set = ((Document) update.getValue()).get("$set", Document.class);
        assertEquals(WalletPayoutVisibility.SETTINGS_KEY, set.get("for"));
        assertEquals(true, set.get("data", Document.class).get("showOnWallet"));
    }

    @Test
    void turningOffAnotherMonthLeavesTheShownMonthAlone() {
        stored(new Document("showOnWallet", true).append("month", "March").append("year", "2026"));

        Map<String, Object> result = WalletPayoutVisibility.set(mongo,
                Map.of("showOnWallet", false, "month", "April", "year", "2026"));

        assertEquals(true, result.get("showOnWallet"));
        assertEquals("March 2026", result.get("period"));
    }

    @Test
    void turningOffTheShownMonthHidesIt() {
        stored(new Document("showOnWallet", true).append("month", "March").append("year", "2026"));

        Map<String, Object> result = WalletPayoutVisibility.set(mongo,
                Map.of("showOnWallet", false, "month", "march", "year", "2026"));

        assertEquals(false, result.get("showOnWallet"));
        assertNull(result.get("period"));
    }

    @Test
    void walletInfoIsHiddenUntilAPeriodIsChosen() {
        var stub5 = find(List.of());
        when(seeds.find(any(Bson.class))).thenReturn(stub5);
        assertEquals(WalletPayoutVisibility.empty(),
                WalletPayoutVisibility.consultantInfo(mongo, new ObjectId()));
    }

    @Test
    void walletInfoShowsThePeriodEvenWhenThisConsultantHasNoPayoutRow() {
        stored(new Document("showOnWallet", true).append("month", "March").append("year", "2026"));
        var stub6 = find(List.of());
        when(payouts.find(any(Bson.class))).thenReturn(stub6);

        Map<String, Object> info = WalletPayoutVisibility.consultantInfo(mongo, new ObjectId());

        assertEquals(true, info.get("visible"));
        assertEquals(false, info.get("hasPayoutData"));
        assertEquals("March 2026", info.get("period"));
        assertNull(info.get("paymentAmount"));
    }

    @Test
    void walletInfoCarriesTheAmountDateAndUtrOfThePeriodsPayout() {
        stored(new Document("showOnWallet", true).append("month", "March").append("year", "2026"));
        Date paidOn = new Date();
        var stub7 = find(List.of(new Document("paidAmount", 1234.5)
                .append("monthlyPayoutAmount", 1.0).append("payOutDate", paidOn).append("transactionId", " UTR1 ")));
        when(payouts.find(any(Bson.class))).thenReturn(stub7);

        Map<String, Object> info = WalletPayoutVisibility.consultantInfo(mongo, new ObjectId());

        assertEquals(true, info.get("hasPayoutData"));
        assertEquals(1234.5, info.get("paymentAmount"));
        assertEquals(paidOn, info.get("paymentDate"));
        assertEquals("UTR1", info.get("chequeUtrNumber"));
    }

    @Test
    void anyFailureLeavesTheWalletHiddenInsteadOfFailingIt() {
        when(seeds.find(any(Bson.class))).thenThrow(new IllegalStateException("db down"));
        assertEquals(WalletPayoutVisibility.empty(), WalletPayoutVisibility.consultantInfo(mongo, new ObjectId()));
    }

    @Test
    void adminRoutesExistUnderTheAdminControllerAndTheWriteIsGated() throws Exception {
        assertNotNull(AdminPayoutController.class.getMethod("walletVisibility"));
        assertNotNull(AdminPayoutController.class.getMethod("setWalletVisibility", Map.class)
                .getAnnotation(MigrationWrite.class));
    }
}
