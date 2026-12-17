package com.vedicmeet.appserver.payment;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mongodb.client.FindIterable;
import com.mongodb.client.MongoCollection;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import com.vedicmeet.appserver.integrations.MetaConversionsClient;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.ArgumentCaptor;
import org.springframework.data.mongodb.core.MongoTemplate;
import java.util.*;
import java.util.stream.Stream;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Source-derived pure/dispatch traces, not running Node HTTP or Mongo execution. */
class NodeReconciliationContractTest {
    private static final Map<String,Object> FIXTURE=fixture();
    @SuppressWarnings("unchecked") private static Map<String,Object> fixture(){try(var in=NodeReconciliationContractTest.class.getResourceAsStream("/payment-reconciliation-node-735a12d.json")){return new ObjectMapper().readValue(in,Map.class);}catch(Exception e){throw new ExceptionInInitializerError(e);}}
    @SuppressWarnings("unchecked") static Stream<Map<String,Object>> phoneCases(){return ((List<Map<String,Object>>)FIXTURE.get("phoneCases")).stream();}
    @SuppressWarnings("unchecked") static Stream<Map<String,Object>> paytmCases(){return ((List<Map<String,Object>>)FIXTURE.get("paytmCases")).stream();}
    @SuppressWarnings("unchecked") static Stream<Map<String,Object>> flows(){return ((List<Map<String,Object>>)FIXTURE.get("flows")).stream();}
    @ParameterizedTest @MethodSource("phoneCases") @SuppressWarnings("unchecked")
    void sourcePhoneMapping(Map<String,Object> c){var s=new PaymentReconciliationService(new Trace());assertEquals(c.get("expected"),s.mapPhonePeStatus((Map<String,Object>)c.get("input")).name().toLowerCase(Locale.ROOT));}
    @ParameterizedTest @MethodSource("paytmCases") @SuppressWarnings("unchecked")
    void sourcePaytmMapping(Map<String,Object> c){var s=new PaymentReconciliationService(new Trace());assertEquals(c.get("expected"),s.parsePaytmStatus((Map<String,Object>)c.get("input")).name().toLowerCase(Locale.ROOT));}
    @ParameterizedTest @MethodSource("flows") @SuppressWarnings("unchecked")
    void sourceProviderFallbackAndMetaDecisionOrder(Map<String,Object> c){
        Trace t=new Trace();Map<String,Object> opts=(Map<String,Object>)c.get("options");var parser=new PaymentReconciliationService(t);
        t.phone=parser.mapPhonePeStatus((Map<String,Object>)opts.get("phone"));t.paytm=parser.parsePaytmStatus((Map<String,Object>)opts.get("paytm"));t.already=Boolean.TRUE.equals(opts.get("alreadyFired"));t.claim=!Boolean.FALSE.equals(opts.get("claim"));t.confirmError=Boolean.TRUE.equals(opts.get("confirmError"));
        Document tx=new Document("_id","T1").append("orderId","ORDER").append("userId","U1");if(c.get("gateway")!=null)tx.put("paymentGateway",c.get("gateway"));
        new PaymentReconciliationService(t).processOne(tx);assertEquals(c.get("calls"),t.calls);
    }
    @Test @SuppressWarnings("unchecked") void sourceQuerySortLimitRemainExact(){
        MongoTemplate mongo=mock(MongoTemplate.class);MongoCollection<Document> coll=mock(MongoCollection.class);FindIterable<Document> found=mock(FindIterable.class);
        when(mongo.getCollection(Collections.TRANSACTIONS)).thenReturn(coll);when(coll.find(any(Bson.class))).thenReturn(found);when(found.sort(any(Bson.class))).thenReturn(found);when(found.limit(anyInt())).thenReturn(found);
        new MongoReconciliationStore(mongo,mock(VerifiedPaymentConfirmationService.class),mock(PhonePeGatewayClient.class),mock(PaytmGatewayClient.class),mock(MetaConversionsClient.class)).getPendingPayments();
        var expected=new ObjectMapper().valueToTree(FIXTURE.get("query"));var q=org.mockito.ArgumentCaptor.forClass(Bson.class);verify(coll).find(q.capture());assertEquals(expected.get("filter"),new ObjectMapper().valueToTree(q.getValue()));verify(found).sort(eq(Document.parse(expected.get("sort").toString())));verify(found).limit(expected.get("limit").asInt());
    }
    static class Trace implements ReconciliationStore {
        List<String> calls=new ArrayList<>();PaymentReconciliationService.ReconStatus phone,paytm;boolean already,claim=true,confirmError;
        public List<Document> getPendingPayments(){return List.of();}public boolean claimPoll(Document c){calls.add("claimPoll");return true;}
        public PaymentReconciliationService.ReconStatus phonePeStatus(String o){calls.add("phonepe");return phone;}
        public PaymentReconciliationService.ReconStatus paytmStatus(String o){calls.add("paytm");return paytm;}
        public void markTransactionFailed(Document c){calls.add("markFailed");}public void confirmPayment(Document c){calls.add("confirm:ORDER");if(confirmError)throw new IllegalStateException("synthetic-error");}
        public boolean isMetaEventFired(Object id){calls.add("isMetaFired");return already;}public boolean claimMetaEvent(Document c){calls.add("claimMeta");return claim;}
        public void fireMetaPurchaseEvent(Document tx){calls.add("fireMeta");}
    }
}
