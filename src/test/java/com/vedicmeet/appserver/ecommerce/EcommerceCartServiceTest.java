package com.vedicmeet.appserver.ecommerce;
import com.mongodb.MongoException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
class EcommerceCartServiceTest {
    EcommerceCartStore store=mock(EcommerceCartStore.class);
    @Test void everyActivationInputIsRequiredBeforeAnyStoreIO(){for(boolean enabled:List.of(false,true))for(boolean writes:List.of(false,true))for(boolean approved:List.of(false,true))for(String owner:List.of("","node","java")){var s=new EcommerceCartService(store,enabled,writes,approved,owner);if(enabled&&writes&&approved&&owner.equals("java"))continue;assertThrows(IllegalArgumentException.class,()->s.execute("quote",Map.of(),null));if(enabled)assertThrows(IllegalStateException.class,s::validateActivation);else s.validateActivation();}verifyNoInteractions(store);}
    @Test void enabledServicePassesTheSameInstantIntoKnownAbortedRetry(){var error=new MongoException(112,"synthetic conflict");error.addLabel("TransientTransactionError");when(store.execute(any(),anyMap(),any(),any())).thenThrow(error).thenReturn(Map.of("ok",true));var s=new EcommerceCartService(store,true,true,true,"java");s.validateActivation();assertEquals(Map.of("ok",true),s.execute("quote",Map.of(),null));var dates=org.mockito.ArgumentCaptor.forClass(Date.class);verify(store,times(2)).execute(eq("quote"),eq(Map.of()),isNull(),dates.capture());assertSame(dates.getAllValues().get(0),dates.getAllValues().get(1));}
    @Test void abortedRetriesAreBounded(){var error=new MongoException(112,"synthetic conflict");error.addLabel("TransientTransactionError");when(store.execute(any(),anyMap(),any(),any())).thenThrow(error);assertThrows(MongoException.class,()->new EcommerceCartService(store,true,true,true,"java").execute("add",Map.of(),null));verify(store,times(3)).execute(any(),anyMap(),any(),any());}
    @ParameterizedTest @ValueSource(booleans={false,true}) void unknownCommitNeverReplaysAnAddEvenWithTransientLabel(boolean transientToo){var error=new MongoException(91,"synthetic unknown commit");error.addLabel("UnknownTransactionCommitResult");if(transientToo)error.addLabel("TransientTransactionError");when(store.execute(any(),anyMap(),any(),any())).thenThrow(error);var failure=assertThrows(EcommerceValues.Rejected.class,()->new EcommerceCartService(store,true,true,true,"java").execute("add",Map.of(),null));assertEquals("CART_COMMIT_OUTCOME_UNKNOWN",failure.getMessage());verify(store).execute(any(),anyMap(),any(),any());}
    @Test void ordinaryDatabaseFailureIsNotRetried(){when(store.execute(any(),anyMap(),any(),any())).thenThrow(new IllegalStateException("synthetic unavailable"));assertThrows(IllegalStateException.class,()->new EcommerceCartService(store,true,true,true,"java").execute("add",Map.of(),null));verify(store).execute(any(),anyMap(),any(),any());}
}
