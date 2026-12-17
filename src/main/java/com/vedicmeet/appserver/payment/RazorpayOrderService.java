package com.vedicmeet.appserver.payment;

import org.springframework.stereotype.Service;

import java.util.Map;

/**
 * Node RazorpayService.createOrder delegates wallet recharge creation to payment-service.
 */
@Service
public class RazorpayOrderService {

    private final RechargePaymentServiceClient gateway;

    public RazorpayOrderService(RechargePaymentServiceClient gateway) {
        this.gateway = gateway;
    }

    public Map<String, Object> createOrder(Object amount, String currency, String userId) {
        return gateway.createWalletOrder(amount, currency, userId);
    }
}
