package com.vedicmeet.appserver.payment;

import org.bson.Document;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ReconciliationAdmissionTest {
    @ParameterizedTest @ValueSource(strings={"query","claim","phonepe","failure","paytm","confirm","metaRead","metaReady","metaClaim","send"})
    void lossAfterBlockingStepEscapesBatchInsteadOfConsumingAnotherRow(String step){
        Trace store=new Trace(step);var service=new PaymentReconciliationService(store);
        assertThrows(ReconciliationExecution.Stopped.class,()->service.runReconciliation(store.execution));
        assertEquals(step,store.calls.get(store.calls.size()-1));assertTrue(store.claims<=1,"no second row");
        if(!step.equals("send"))assertFalse(store.calls.contains("send"));
        if(Set.of("query","claim","phonepe","failure","paytm").contains(step))assertFalse(store.calls.contains("confirm"));
    }
    @Test void lossDuringSecondVerifiedProviderLookupCannotEnterMoneyTransaction(){
        var orders=mock(InternalPaymentOrderReader.class);var providers=mock(PaymentProviderVerifier.class);var core=mock(PaymentConfirmService.class);AtomicBoolean lost=new AtomicBoolean();
        Document row=new Document("_id",new ObjectId()).append("userId",new ObjectId()).append("orderId","TEST").append("status","INITIATED");
        when(orders.unique("TEST")).thenReturn(row);when(providers.gateway(row)).thenReturn("phonepe");doAnswer(c->{lost.set(true);return null;}).when(providers).verify(row,"TEST","TEST",true);
        assertThrows(ReconciliationExecution.Stopped.class,()->new VerifiedPaymentConfirmationService(orders,providers,core).reconciliation(row,()->{if(lost.get())throw new ReconciliationExecution.Stopped();}));verifyNoInteractions(core);
    }
    @Test void managedMongoBridgeCannotDropExecutionAdmission(){
        var service=mock(VerifiedPaymentConfirmationService.class);var bridge=new MongoReconciliationStore(mock(org.springframework.data.mongodb.core.MongoTemplate.class),service,mock(PhonePeGatewayClient.class),mock(PaytmGatewayClient.class),mock(com.vedicmeet.appserver.integrations.MetaConversionsClient.class));
        Document candidate=new Document("orderId","TEST");ReconciliationExecution execution=()->{};bridge.confirmPayment(candidate,execution);verify(service).reconciliation(same(candidate),same(execution));verify(service,never()).reconciliation(any(Document.class));
    }
    @Test void ordinaryOneRowFailureStillContinuesButLeaseLossDoesNot(){
        Trace store=new Trace("none"){@Override public boolean claimPoll(Document c){if(claims++==0)throw new IllegalStateException("synthetic-row-error");return false;}};
        assertEquals(1,new PaymentReconciliationService(store).runReconciliation(store.execution));assertEquals(2,store.claims);
    }
    @Test void providerReadinessIsConfigurationOnlyAndPaytmNeedsNoCallbackForStatus(){
        PaymentHttpTransport forbidden=(m,u,h,c,b)->{throw new AssertionError("no HTTP for readiness");};var mapper=new com.fasterxml.jackson.databind.ObjectMapper();
        assertFalse(new PhonePeGatewayClient(forbidden,mapper,false,"test","test","https://phonepe.test/auth","https://phonepe.test/status").isStatusReady());
        assertTrue(new PhonePeGatewayClient(forbidden,mapper,true,"test","test","https://phonepe.test/auth","https://phonepe.test/status").isStatusReady());
        assertTrue(new PaytmGatewayClient(forbidden,mapper,true,"test","test","https://paytm.test","","").isStatusReady());
    }
    static class Trace implements ReconciliationStore {
        final String step;final AtomicBoolean stopped=new AtomicBoolean();final List<String> calls=new ArrayList<>();int claims;
        final ReconciliationExecution execution=()->{if(stopped.get())throw new ReconciliationExecution.Stopped();};
        Trace(String step){this.step=step;}void at(String point){calls.add(point);if(step.equals(point))stopped.set(true);}
        public List<Document> getPendingPayments(){at("query");return List.of(new Document("_id","1").append("orderId","TEST").append("paymentGateway",step.equals("paytm")?"":"phonepe"),new Document("_id","2").append("orderId","TEST2").append("paymentGateway","phonepe"));}
        public boolean claimPoll(Document c){claims++;at("claim");return true;}
        public PaymentReconciliationService.ReconStatus phonePeStatus(String o){at(step.equals("failure")?"failure":"phonepe");return step.equals("paytm")?PaymentReconciliationService.ReconStatus.PENDING:step.equals("failure")?PaymentReconciliationService.ReconStatus.FAILED:PaymentReconciliationService.ReconStatus.SUCCESS;}
        public PaymentReconciliationService.ReconStatus paytmStatus(String o){at("paytm");return PaymentReconciliationService.ReconStatus.SUCCESS;}
        public void markTransactionFailed(Document c){at("markFailed");}public void confirmPayment(Document c){at("confirm");}
        public boolean isMetaEventFired(Object id){at("metaRead");return false;}public boolean isMetaPublisherReady(){at("metaReady");return true;}
        public boolean claimMetaEvent(Document c){at("metaClaim");return true;}public void fireMetaPurchaseEvent(Document c){at("send");}
    }
}
