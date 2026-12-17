package com.vedicmeet.appserver.ecommerce;

import org.bson.Document;
import org.junit.jupiter.api.*;
import org.springframework.transaction.annotation.Transactional;
import java.lang.reflect.Modifier;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static com.vedicmeet.appserver.ecommerce.EcommerceCancelPlan.*;
import static com.vedicmeet.appserver.ecommerce.CheckoutFixture.*;

class EcommerceCancelPlanTest {
    @Test void numericProviderIdsAreStrictlyPositiveSafeIntegers(){for(Object value:List.of("12.5","-1","0","NaN","9007199254740992"))assertThrows(EcommerceValues.Rejected.class,()->providerId(new Document("shiprocketOrderId",value)));assertEquals("12345",providerId(new Document("shiprocketOrderId","12345.0")));assertEquals("",providerId(new Document()));}
    @Test void emptyAndWhitespaceReasonKeepSourceDefaultButStructuredOrUnboundedInputIsRejected(){assertEquals("Cancelled by admin",reason(null));assertEquals("Cancelled by admin",reason("  "));assertEquals("return item",reason(" return item "));for(Object raw:List.of(Map.of("x",1),List.of("x"),"x".repeat(501)))assertThrows(EcommerceValues.Rejected.class,()->reason(raw));}
    @Test void missingRoleFailsClosed(){assertThrows(EcommerceValues.Rejected.class,()->new Admin(CancelFixture.ADMIN,null,null).validate());}
    @Test void ledgerSourceUsesCallersOverrideRatherThanHelperDefault(){Document ledger=refundLedger(new Document("userId",USER).append("_id",ORDER).append("orderNo","VED-TEST"),100,NOW);assertEquals("ecommerce_cancel",((Document)ledger.get("meta")).get("source"));assertEquals(0,ledger.get("transactionType"));assertEquals("ecommerce",ledger.get("transactionFor"));}
    @Test void unrelatedCreditWithoutSourceDoesNotThrowNullPointerAndDoesNotHideOriginalDebit(){var r=new CancelFixture.Rig(CancelFixture.fixture("wallet paid ordinary"));Document debit=r.core.rows("wallet_transactions").get(0);List<Document> rows=new ArrayList<>(List.of(debit,new Document("transactionType",0).append("meta",new Document())));assertDoesNotThrow(()->refundEvidence(r.order(),refund(r.order()),rows));}
    @Test void refundRequiresMatchingDebitAndRejectsDuplicateExistingRefund(){var r=new CancelFixture.Rig(CancelFixture.fixture("wallet paid ordinary"));List<Document> rows=r.core.rows("wallet_transactions");assertThrows(EcommerceValues.Rejected.class,()->refundEvidence(r.order(),refund(r.order()),List.of()));var other=EcommerceOnlinePlan.copy(rows.get(0));other.put("userId",new org.bson.types.ObjectId());assertThrows(EcommerceValues.Rejected.class,()->refundEvidence(r.order(),refund(r.order()),List.of(other)));var duplicate=refundLedger(r.order(),refund(r.order()),NOW);assertThrows(EcommerceValues.Rejected.class,()->refundEvidence(r.order(),refund(r.order()),List.of(rows.get(0),duplicate)));}
    @Test void publicFinancialRootsRequireMongoTransactionsAndTrustedTransitionIsNotPublic()throws Exception{for(var m:EcommerceCancelStore.class.getDeclaredMethods())if(List.of("prepare","dispatch","complete").contains(m.getName())){var tx=m.getAnnotation(Transactional.class);assertNotNull(tx,m.getName());assertEquals("mongoTransactionManager",tx.transactionManager());}assertFalse(Modifier.isPublic(EcommerceOrderFinanceStore.class.getDeclaredMethod("transition",Document.class,Date.class).getModifiers()));}
    @Test void missingRecordedAdminRoleRequiresReviewRatherThanNullPointer(){var r=new CancelFixture.Rig(CancelFixture.fixture("wallet paid ordinary"));r.store.prepare(ORDER,"reason",r.admin(),NOW);r.command().remove("adminRole");assertEquals("CANCELLATION_REVIEW_REQUIRED",assertThrows(EcommerceValues.Rejected.class,()->r.store.load(ORDER)).getMessage());}
}
