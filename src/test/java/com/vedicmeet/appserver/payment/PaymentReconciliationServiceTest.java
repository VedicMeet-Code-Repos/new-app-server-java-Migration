package com.vedicmeet.appserver.payment;

import org.bson.Document;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static com.vedicmeet.appserver.payment.PaymentReconciliationService.ReconStatus;
import static org.junit.jupiter.api.Assertions.*;

/** Pins the faithful reconciliation logic of {@link PaymentReconciliationService} (Node worker). */
class PaymentReconciliationServiceTest {

    private final PaymentReconciliationService svc = new PaymentReconciliationService(new Fake());

    @Test
    void parsePaytm_successCodes() {
        assertEquals(ReconStatus.ERROR, svc.parsePaytmStatus(null));
        assertEquals(ReconStatus.ERROR, svc.parsePaytmStatus(Map.of("success", false)));
        assertEquals(ReconStatus.SUCCESS, svc.parsePaytmStatus(verify("TXN_SUCCESS", "")));
        assertEquals(ReconStatus.SUCCESS, svc.parsePaytmStatus(verify("", "01")));
        assertEquals(ReconStatus.PENDING, svc.parsePaytmStatus(verify("PENDING", "")));
        assertEquals(ReconStatus.PENDING, svc.parsePaytmStatus(verify("", "402")));
        assertEquals(ReconStatus.FAILED, svc.parsePaytmStatus(verify("TXN_FAILURE", "227")));
    }

    @Test
    void mapPhonePe_states() {
        assertEquals(ReconStatus.ERROR, svc.mapPhonePeStatus(null));
        assertEquals(ReconStatus.SUCCESS, svc.mapPhonePeStatus(Map.of("success", true, "data", Map.of("state", "COMPLETED"))));
        assertEquals(ReconStatus.SUCCESS, svc.mapPhonePeStatus(Map.of("success", false, "data", Map.of("state", "paid"))));
        assertEquals(ReconStatus.FAILED, svc.mapPhonePeStatus(Map.of("success", true, "data", Map.of("state", "FAILED"))));
        assertEquals(ReconStatus.PENDING, svc.mapPhonePeStatus(Map.of("success", true, "data", Map.of("state", "CREATED"))));
    }

    @Test
    void processOne_phonePeSuccess_confirmsClaimsAndFiresMeta() {
        Fake s = new Fake();
        s.phonePe = ReconStatus.SUCCESS;
        s.claim = true;
        new PaymentReconciliationService(s).processOne(tx("phonepe"));
        assertTrue(s.confirmed);
        assertTrue(s.metaFired);
    }

    @Test
    void processOne_pending_doesNothingElse() {
        Fake s = new Fake();
        s.phonePe = ReconStatus.PENDING;
        new PaymentReconciliationService(s).processOne(tx("phonepe"));
        assertFalse(s.confirmed);
        assertFalse(s.markedFailed);
    }

    @Test
    void processOne_failed_marksFailed_noConfirm() {
        Fake s = new Fake();
        s.phonePe = ReconStatus.FAILED;
        new PaymentReconciliationService(s).processOne(tx("phonepe"));
        assertTrue(s.markedFailed);
        assertFalse(s.confirmed);
    }

    @Test
    void processOne_successButMetaAlreadyFired_confirmsButNoSecondEvent() {
        Fake s = new Fake();
        s.phonePe = ReconStatus.SUCCESS;
        s.alreadyFired = true;
        new PaymentReconciliationService(s).processOne(tx("phonepe"));
        assertTrue(s.confirmed);
        assertFalse(s.metaFired, "no 2nd Meta event when already fired");
    }

    @Test
    void processOne_unknownGateway_fallsBackPhonePeThenPaytm() {
        Fake s = new Fake();
        s.phonePe = ReconStatus.PENDING;   // phonePe inconclusive
        s.paytm = ReconStatus.SUCCESS;     // paytm says success
        s.claim = true;
        new PaymentReconciliationService(s).processOne(tx(null));
        assertTrue(s.confirmed, "falls back to paytm and confirms");
    }

    @Test void lostPollClaimCannotProbeFailConfirmOrPublish(){
        ReconciliationStore store=org.mockito.Mockito.mock(ReconciliationStore.class);
        new PaymentReconciliationService(store).processOne(tx("phonepe"));
        org.mockito.Mockito.verify(store).claimPoll(org.mockito.ArgumentMatchers.any());org.mockito.Mockito.verifyNoMoreInteractions(store);
    }
    @Test void selectedCandidateIsDeepCopiedBeforeProviderCanMutateTheCaller(){
        Document original=tx("phonepe").append("coins",84.75).append("nested",new Document("value",1));
        Fake s=new Fake(){@Override public ReconStatus phonePeStatus(String o){original.put("coins",999);original.get("nested",Document.class).put("value",9);return ReconStatus.SUCCESS;}
            @Override public void confirmPayment(Document c){assertEquals(84.75,c.get("coins"));assertEquals(1,c.get("nested",Document.class).get("value"));confirmed=true;}};
        new PaymentReconciliationService(s).processOne(original);assertTrue(s.confirmed);
    }
    @Test void disabledPublisherDoesNotBurnMetaClaim(){Fake s=new Fake(){@Override public boolean isMetaPublisherReady(){return false;}@Override public boolean claimMetaEvent(Document c){fail("publisher is disabled");return false;}};s.phonePe=ReconStatus.SUCCESS;new PaymentReconciliationService(s).processOne(tx("phonepe"));assertTrue(s.confirmed);assertFalse(s.metaFired);}

    private Document tx(String gateway) {
        Document d = new Document("_id", "T1").append("orderId", "ORD").append("userId", "U1");
        if (gateway != null) d.append("paymentGateway", gateway);
        return d;
    }

    private Map<String, Object> verify(String status, String code) {
        return Map.of("success", true, "data", Map.of("resultInfo",
                Map.of("resultStatus", status, "resultCode", code)));
    }

    static class Fake implements ReconciliationStore {
        ReconStatus phonePe = ReconStatus.ERROR, paytm = ReconStatus.ERROR;
        boolean claim, alreadyFired, confirmed, markedFailed, metaFired;

        @Override public List<Document> getPendingPayments() { return List.of(); }
        @Override public boolean claimPoll(Document candidate) { return true; }
        @Override public ReconStatus phonePeStatus(String orderId) { return phonePe; }
        @Override public ReconStatus paytmStatus(String orderId) { return paytm; }
        @Override public void markTransactionFailed(Document candidate) { markedFailed = true; }
        @Override public void confirmPayment(Document candidate) { confirmed = true; }
        @Override public boolean isMetaEventFired(Object id) { return alreadyFired; }
        @Override public boolean claimMetaEvent(Document candidate) { return claim; }
        @Override public void fireMetaPurchaseEvent(Document tx) { metaFired = true; }
    }
}
