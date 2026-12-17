package com.vedicmeet.appserver.ecommerce;
import com.mongodb.*;
import org.bson.BsonDocument;
import org.bson.Document;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import static com.vedicmeet.appserver.ecommerce.CheckoutFixture.*;
class EcommerceCodServiceTest {
    EcommerceCodStore store=mock(EcommerceCodStore.class);EcommerceCartService carts=mock(EcommerceCartService.class);EcommerceCartEngine.Actor actor=new EcommerceCartEngine.Actor(USER,"user");
    EcommerceCodService ready(){return new EcommerceCodService(store,carts,true,true,true,"java",CLOCK,()->42);}
    MongoWriteException duplicate(String field){return new MongoWriteException(new WriteError(11000,"synthetic duplicate",BsonDocument.parse("{keyPattern:{"+field+":1}}")),new ServerAddress("127.0.0.1",1));}
    @Test void ownFeatureWriteReviewAndOwnerAreAllRequired(){for(boolean enabled:List.of(false,true))for(boolean writes:List.of(false,true))for(boolean approved:List.of(false,true))for(String owner:List.of("","node","java")){if(enabled&&writes&&approved&&owner.equals("java"))continue;var s=new EcommerceCodService(store,carts,enabled,writes,approved,owner,CLOCK,()->42);assertThrows(EcommerceValues.Rejected.class,()->s.create(body(),actor));if(enabled)assertThrows(RuntimeException.class,s::validateActivation);else s.validateActivation();}verifyNoInteractions(store,carts);}
    @Test void cartConcernMustAlsoBeOwnedBeforeAnyIndexOrTransactionIO(){doThrow(new EcommerceValues.Rejected("cart disabled")).when(carts).requireOwnership();assertThrows(EcommerceValues.Rejected.class,()->ready().create(body(),actor));verifyNoInteractions(store);}
    @Test void enabledStartupAndEveryCommandVerifyActualUniqueIndex(){when(store.commit(anyMap(),any(),any(),anyString(),any())).thenReturn(Map.of("ok",true));var service=ready();service.validateActivation();assertEquals(Map.of("ok",true),service.create(body(),actor));var order=inOrder(carts,store);order.verify(carts).requireOwnership();order.verify(store).verifyUniqueOrderIndex();order.verify(carts).requireOwnership();order.verify(store).verifyUniqueOrderIndex();order.verify(store).commit(eq(body()),eq(actor),eq(NOW),eq(number()),any());}
    @Test void onlyKnownOrderNumberCollisionRetriesWithAnotherSixDigitCandidate(){var collision=duplicate("orderNo");when(store.commit(anyMap(),any(),any(),anyString(),any())).thenThrow(collision).thenReturn(Map.of("ok",true));assertEquals(Map.of("ok",true),ready().create(body(),actor));var candidates=ArgumentCaptor.forClass(String.class);var times=ArgumentCaptor.forClass(Date.class);verify(store,times(2)).commit(anyMap(),any(),times.capture(),candidates.capture(),any());assertEquals(List.of(number(),"VED-000042"),candidates.getAllValues());assertSame(times.getAllValues().get(0),times.getAllValues().get(1));}
    @Test void unrelatedDuplicateKeyDoesNotReplayCheckoutEvenWithTransientLabel(){var duplicate=duplicate("userId");duplicate.addLabel("TransientTransactionError");when(store.commit(anyMap(),any(),any(),anyString(),any())).thenThrow(duplicate);assertThrows(MongoWriteException.class,()->ready().create(body(),actor));verify(store).commit(anyMap(),any(),any(),anyString(),any());}
    @Test void unknownCommitAlwaysWinsOverTransientAndDuplicateLabels(){var error=duplicate("orderNo");error.addLabel("TransientTransactionError");error.addLabel("UnknownTransactionCommitResult");when(store.commit(anyMap(),any(),any(),anyString(),any())).thenThrow(error);assertEquals("CHECKOUT_COMMIT_OUTCOME_UNKNOWN",assertThrows(EcommerceValues.Rejected.class,()->ready().create(body(),actor)).getMessage());verify(store).commit(anyMap(),any(),any(),anyString(),any());}
    @Test void knownAbortedTransactionRetriesAreBoundedAtFive(){var error=new MongoException(112,"synthetic abort");error.addLabel("TransientTransactionError");when(store.commit(anyMap(),any(),any(),anyString(),any())).thenThrow(error);assertThrows(MongoException.class,()->ready().create(body(),actor));verify(store,times(5)).commit(anyMap(),any(),any(),anyString(),any());}
    @Test void ordinaryFailureDoesNotRetryAndInvalidActorOrMethodNeverQueriesIndexes(){when(store.commit(anyMap(),any(),any(),anyString(),any())).thenThrow(new IllegalStateException("synthetic failure"));assertThrows(IllegalStateException.class,()->ready().create(body(),actor));verify(store).commit(anyMap(),any(),any(),anyString(),any());clearInvocations(store);assertThrows(EcommerceValues.Rejected.class,()->ready().create(Map.of("paymentMethod","WALLET"),actor));assertThrows(EcommerceValues.Rejected.class,()->ready().create(body(),null));verifyNoInteractions(store);}
    @Test void driverStyleEmptyDetailsNeedsTheVerifiedPhysicalIndexName(){when(store.verifyUniqueOrderIndex()).thenReturn(Set.of("reviewed_order_no"));var error=new MongoWriteException(new WriteError(11000,"E11000 duplicate key error collection: synthetic.orders index: reviewed_order_no dup key: {orderNo: 'test'}",new BsonDocument()),new ServerAddress("127.0.0.1",1));when(store.commit(anyMap(),any(),any(),anyString(),any())).thenThrow(error).thenReturn(Map.of("ok",true));assertEquals(Map.of("ok",true),ready().create(body(),actor));verify(store,times(2)).commit(anyMap(),any(),any(),anyString(),any());assertFalse(EcommerceCodService.orderNumberCollision(error,Set.of("some_other_index")));assertFalse(EcommerceCodService.orderNumberCollision(duplicate("userId"),Set.of("reviewed_order_no")));}
    @Test void knownAbortYieldsOutsideTransactionBeforeEachFreshRetry(){
        var error=new MongoException(112,"synthetic abort");error.addLabel("TransientTransactionError");
        when(store.commit(anyMap(),any(),any(),anyString(),any())).thenThrow(error).thenThrow(error).thenReturn(Map.of("ok",true));
        var pauses=new ArrayList<Integer>();var service=new EcommerceCodService(store,carts,true,true,true,"java",CLOCK,()->42,attempt->{assertFalse(org.springframework.transaction.support.TransactionSynchronizationManager.isActualTransactionActive());pauses.add(attempt);return true;});
        assertEquals(Map.of("ok",true),service.create(body(),actor));assertEquals(List.of(0,1),pauses);verify(store,times(3)).commit(anyMap(),any(),any(),anyString(),any());
    }
    @Test void stoppedBackoffPreservesOriginalAbortWithoutAnotherCheckout(){
        var error=new MongoException(112,"synthetic abort");error.addLabel("TransientTransactionError");when(store.commit(anyMap(),any(),any(),anyString(),any())).thenThrow(error);
        var service=new EcommerceCodService(store,carts,true,true,true,"java",CLOCK,()->42,attempt->false);
        assertSame(error,assertThrows(MongoException.class,()->service.create(body(),actor)));verify(store).commit(anyMap(),any(),any(),anyString(),any());
    }
}
