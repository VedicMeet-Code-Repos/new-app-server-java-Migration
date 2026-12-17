package com.vedicmeet.appserver.payment;

import org.bson.types.ObjectId;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class OngoingSessionExtensionServiceTest {

    @Test
    void convertsRechargeCoinsToSeconds() {
        assertEquals(300, RechargeClockPlan.seconds(100,20));
        org.junit.jupiter.api.Assertions.assertThrows(IllegalStateException.class,()->RechargeClockPlan.seconds(100,0));
    }

    @Test
    @SuppressWarnings("unchecked")
    void noProgressingWaitlistIsANoop() {
        RechargeExtensionStore store=mock(RechargeExtensionStore.class);
        ObjectId user=new ObjectId(),ledger=new ObjectId();
        when(store.stage(ledger,user,100)).thenReturn(0L);
        long result=new OngoingSessionExtensionService(store).extend(user,100,ledger);
        assertEquals(0, result);
        verify(store).stage(ledger,user,100);
    }
}
