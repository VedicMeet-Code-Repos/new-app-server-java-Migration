package com.vedicmeet.appserver.payment;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mongodb.client.MongoCollection;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import com.vedicmeet.appserver.integrations.MetaConversionsClient;
import com.vedicmeet.appserver.migration.MigrationWriteInterceptor;
import com.vedicmeet.appserver.security.*;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class PaymentEntryWiringTest {
    private final ObjectId user = new ObjectId();
    private final AuthPrincipal principal = new AuthPrincipal(Map.of("_id", user.toHexString(), "role", "user"));
    private PaymentOrderService orders;
    private VerifiedPaymentConfirmationService confirms;
    private AuthUserService users;
    private MobilePaymentController controller;

    @BeforeEach void setup() {
        orders = mock(PaymentOrderService.class); confirms = mock(VerifiedPaymentConfirmationService.class);
        users = mock(AuthUserService.class);
        controller = new MobilePaymentController(orders, confirms, mock(PaymentFromWalletService.class),
                mock(MembershipPurchaseService.class), mock(PaymentHistoryService.class), users);
        when(users.load(any())).thenReturn(new Document("_id", user));
        when(users.loadForHttp(any())).thenReturn(new Document("_id", user));
        when(orders.decryptIfNeeded(any())).thenAnswer(call -> call.getArgument(0));
    }
    private MockMvc app(boolean writes) {
        return MockMvcBuilders.standaloneSetup(controller)
                .setCustomArgumentResolvers(new CurrentUserArgumentResolver())
                .addInterceptors(new RoleInterceptor(users), new MigrationWriteInterceptor(writes, new ObjectMapper())).build();
    }
    @Test void mobileHttpSuccessUsesVerifiedFacadeAndPreservesEnvelopeAndFlag() throws Exception {
        when(confirms.mobile("ORDER", user, "REFERENCE", true)).thenReturn(new GatewayStore.ConfirmResult(true, "Payment confirmed successfully"));
        app(true).perform(post("/v2/v1/payment/confirm").requestAttr(JwtAuthFilter.PRINCIPAL_ATTR, principal)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"orderId\":\"ORDER\",\"paymentId\":\"REFERENCE\",\"eventQueuedFired\":true,\"userId\":\"untrusted\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.success").value(true)).andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.message").value("Payment confirmed successfully")).andExpect(jsonPath("$.result.success").value(true));
        verify(confirms).mobile("ORDER", user, "REFERENCE", true);
        verify(orders, never()).assertOrderOwner(anyString(), any());
    }
    @Test void mobileFinancialFailureRetainsHttp200SoftError() throws Exception {
        when(confirms.mobile(anyString(), any(), anyString(), anyBoolean())).thenThrow(new InternalPaymentService.Rejected("Payment amount does not match"));
        app(true).perform(post("/v2/v1/payment/confirm").requestAttr(JwtAuthFilter.PRINCIPAL_ATTR, principal)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"orderId\":\"ORDER\",\"paymentId\":\"P\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.success").value(false)).andExpect(jsonPath("$.code").value(500))
                .andExpect(jsonPath("$.message").value("Payment amount does not match")).andExpect(jsonPath("$.result").isMap());
    }
    @Test void mobileNoAuthOrDisabledWritesCannotReachPaymentService() throws Exception {
        app(true).perform(post("/v2/v1/payment/confirm").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.success").value(false));
        app(false).perform(post("/v2/v1/payment/confirm").requestAttr(JwtAuthFilter.PRINCIPAL_ATTR, principal)
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isOk()).andExpect(header().string("X-VedicMeet-Migration-Write", "disabled"));
        verifyNoInteractions(confirms, orders);
    }
    @Test void mongoCallbackStoreBindsGatewayAndHasNoUnverifiedFallback() {
        MongoGatewayStore store = new MongoGatewayStore(mock(MongoTemplate.class), confirms);
        when(confirms.callback("O", "P", "phonepe")).thenReturn(new GatewayStore.ConfirmResult(true, "ok"));
        when(confirms.callback("O", "P", "paytm")).thenReturn(new GatewayStore.ConfirmResult(true, "ok"));
        GatewayService service = new GatewayService(store);
        assertEquals(true, service.phonePeCallback(Map.of("state", "COMPLETED", "merchantOrderId", "O", "paymentDetails", List.of(Map.of("transactionId", "P")))).get("success"));
        assertEquals(true, service.paytmCallback(Map.of("ORDERID", "O", "STATUS", "TXN_SUCCESS", "TXNID", "P")).get("success"));
        verify(confirms).callback("O", "P", "phonepe"); verify(confirms).callback("O", "P", "paytm");
        assertThrows(IllegalStateException.class, () -> store.confirmPayment("O", "P"));
    }
    @Test @SuppressWarnings("unchecked") void reconciliationUsesVerifiedFacadeAndStatusGuardedWrites() {
        MongoTemplate mongo = mock(MongoTemplate.class); MongoCollection<Document> txs = mock(MongoCollection.class);
        when(mongo.getCollection(Collections.TRANSACTIONS)).thenReturn(txs);
        MongoReconciliationStore store = new MongoReconciliationStore(mongo, confirms, mock(PhonePeGatewayClient.class),
                mock(PaytmGatewayClient.class), mock(MetaConversionsClient.class));
        ObjectId id = new ObjectId(); Document candidate=new Document("_id",id).append("userId",user).append("orderId","O").append("paymentGateway","phonepe").append("status","INITIATED").append("metaEventRetryCount",0);
        store.confirmPayment(candidate); verify(confirms).reconciliation(candidate);
        store.markTransactionFailed(candidate);
        ArgumentCaptor<Bson> filter = ArgumentCaptor.forClass(Bson.class);
        verify(txs).updateOne(filter.capture(), any(Bson.class));
        assertEquals(PaymentConfirmationSnapshot.capture(candidate).claimFilter().append("metaEventRetryCount",1L), filter.getValue());
        assertFalse(store.claimMetaEvent(candidate));
        verify(txs).findOneAndUpdate(filter.capture(), any(Bson.class), any(com.mongodb.client.model.FindOneAndUpdateOptions.class));
        assertEquals(new Document("$in", List.of("COMPLETED", "paid")), ((Document) filter.getValue()).get("status"));
    }
}
