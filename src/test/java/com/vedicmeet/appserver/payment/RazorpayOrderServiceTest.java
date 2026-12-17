package com.vedicmeet.appserver.payment;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class RazorpayOrderServiceTest {

    @Test
    void createOrderForwardsRawAmountToThePaymentServiceInsteadOfTheLegacySdk() {
        RechargePaymentServiceClient gw = mock(RechargePaymentServiceClient.class);
        Map<String, Object> expected = Map.of("id", "order_TEST123");
        when(gw.createWalletOrder("199.99", null, "user-1")).thenReturn(expected);
        RazorpayOrderService svc = new RazorpayOrderService(gw);

        Map<String, Object> order = svc.createOrder("199.99", null, "user-1");

        assertSame(expected, order);
        verify(gw).createWalletOrder("199.99", null, "user-1");
    }

    @Test
    void createOrder_honoursExplicitCurrency() {
        RechargePaymentServiceClient gw = mock(RechargePaymentServiceClient.class);
        new RazorpayOrderService(gw).createOrder(50, "USD", "u2");
        verify(gw).createWalletOrder(50, "USD", "u2");
    }
}
