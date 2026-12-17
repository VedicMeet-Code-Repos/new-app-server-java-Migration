package com.vedicmeet.appserver.ecommerce;
import com.mongodb.*;
import org.junit.jupiter.api.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import static com.vedicmeet.appserver.ecommerce.CheckoutFixture.*;
class EcommerceWalletServiceTest {
    EcommerceWalletStore store=mock(EcommerceWalletStore.class);EcommerceCodStore checkout=mock(EcommerceCodStore.class);EcommerceCodService admission=mock(EcommerceCodService.class);EcommerceCartEngine.Actor actor=new EcommerceCartEngine.Actor(USER,"user");
    @BeforeEach void setup(){when(checkout.verifyUniqueOrderIndex()).thenReturn(Set.of("orderNo_1"));when(store.commit(anyMap(),any(),any(),anyString(),any(),any())).thenReturn(Map.of("ok",true));}
    EcommerceWalletService service(boolean enabled,boolean approved){return new EcommerceWalletService(store,checkout,admission,enabled,approved,CLOCK,()->123456);}
    @Test void defaultsAndReviewMustBothPassBeforeAnyIndexOrMoneyIO(){service(false,false).validateActivation();assertThrows(EcommerceValues.Rejected.class,()->service(false,true).pay(Map.of(),actor));assertThrows(EcommerceValues.Rejected.class,()->service(true,false).validateActivation());verifyNoInteractions(checkout,store,admission);}
    @Test void existingCartCheckoutGlobalOwnershipIsRequired(){doThrow(new EcommerceValues.Rejected("disabled")).when(admission).requireOwnership();assertThrows(EcommerceValues.Rejected.class,()->service(true,true).pay(Map.of(),actor));verifyNoInteractions(checkout,store);}
    @Test void guestAndConsultantRejectedBeforeIndexOrMoney(){for(var invalid:Arrays.asList(null,new EcommerceCartEngine.Actor(USER,"consultant")))assertThrows(EcommerceValues.Rejected.class,()->service(true,true).pay(Map.of(),invalid));verifyNoInteractions(checkout,store);}
    @Test void missingUniqueIndexPreventsTransaction(){when(checkout.verifyUniqueOrderIndex()).thenThrow(new IllegalStateException("review"));assertThrows(IllegalStateException.class,()->service(true,true).pay(Map.of(),actor));verifyNoInteractions(store);}
    @Test void sourceNumberAndCommandTimeUsedAfterAdmission(){assertEquals(Map.of("ok",true),service(true,true).pay(Map.of(),actor));var order=inOrder(admission,checkout,store);order.verify(admission).requireOwnership();order.verify(checkout).verifyUniqueOrderIndex();order.verify(store).commit(eq(Map.of()),eq(actor),eq(NOW),eq(number()),any(),any());}
    @Test void knownAbortRetriesFreshTransaction(){MongoException error=new MongoException("synthetic");error.addLabel("TransientTransactionError");when(store.commit(anyMap(),any(),any(),anyString(),any(),any())).thenThrow(error).thenReturn(Map.of("ok",true));service(true,true).pay(Map.of(),actor);verify(store,times(2)).commit(anyMap(),any(),eq(NOW),anyString(),any(),any());}
    @Test void ambiguousCommitOverridesAbortAndNeverReplaysWallet(){MongoException error=new MongoException("synthetic");error.addLabel("TransientTransactionError");error.addLabel("UnknownTransactionCommitResult");when(store.commit(anyMap(),any(),any(),anyString(),any(),any())).thenThrow(error);assertEquals("CHECKOUT_COMMIT_OUTCOME_UNKNOWN",assertThrows(EcommerceValues.Rejected.class,()->service(true,true).pay(Map.of(),actor)).getMessage());verify(store).commit(anyMap(),any(),any(),anyString(),any(),any());}
    @Test void transientRetryBudgetIsBounded(){MongoException error=new MongoException("synthetic");error.addLabel("TransientTransactionError");when(store.commit(anyMap(),any(),any(),anyString(),any(),any())).thenThrow(error);assertThrows(MongoException.class,()->service(true,true).pay(Map.of(),actor));verify(store,times(5)).commit(anyMap(),any(),any(),anyString(),any(),any());}
    @Test void businessFailuresNeverTriggerBlindRetry(){when(store.commit(anyMap(),any(),any(),anyString(),any(),any())).thenThrow(new EcommerceWalletPlan.Insufficient(0,100));assertThrows(EcommerceWalletPlan.Insufficient.class,()->service(true,true).pay(Map.of(),actor));verify(store).commit(anyMap(),any(),any(),anyString(),any(),any());}
}
