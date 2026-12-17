package com.vedicmeet.appserver.payment;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mongodb.client.MongoCollection;
import com.mongodb.client.model.FindOneAndUpdateOptions;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.mongodb.core.MongoTemplate;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Query/shape tests, not a mock claim that Mongo transactions ran. */
class WebhookMongoContractTest {
    @Test @SuppressWarnings("unchecked") void successAndFailureClaimsBindEveryFinancialFieldAndStatus() {
        MongoTemplate mongo=mock(MongoTemplate.class);MongoCollection<Document> rows=mock(MongoCollection.class);
        when(mongo.getCollection(Collections.TRANSACTIONS)).thenReturn(rows);
        var store=new MongoWalletGateway(mongo,new ObjectMapper());
        var authority=PaymentConfirmationSnapshot.capture(new Document("_id",new ObjectId()).append("userId",new ObjectId())
                .append("orderId","order_TEST").append("status","INITIATED").append("paidAmount","100.00")
                .append("coins",84.75).append("currency","INR").append("paymentMethod","razorpay"));
        store.atomicCompleteVerified(authority,"pay_TEST");store.atomicFailVerified(authority,"pay_TEST");
        ArgumentCaptor<Bson> filters=ArgumentCaptor.forClass(Bson.class),updates=ArgumentCaptor.forClass(Bson.class);
        verify(rows,times(2)).findOneAndUpdate(filters.capture(),updates.capture(),any(FindOneAndUpdateOptions.class));
        for(Bson filter:filters.getAllValues())assertEquals(authority.claimFilter(),filter);
        Document success=((Document)updates.getAllValues().get(0)).get("$set",Document.class);
        assertEquals("COMPLETED",success.get("status"));assertEquals(false,success.get("metaEventFired"));
        assertEquals("pay_TEST",success.get("paymentId"));assertInstanceOf(Date.class,success.get("updatedAt"));
        assertEquals("FAILED",((Document)updates.getAllValues().get(1)).get("$set",Document.class).get("status"));
    }
    @Test @SuppressWarnings("unchecked") void auditMatchesSchemaAndDoesNotLetPayloadOverrideMetadata() {
        MongoTemplate mongo=mock(MongoTemplate.class);MongoCollection<Document> rows=mock(MongoCollection.class);
        when(mongo.getCollection(Collections.PAYMENT_WEBHOOKS)).thenReturn(rows);
        Map<String,Object> body=new LinkedHashMap<>(Map.of("event","payment.captured","entity","event","account_id","TEST-MERCHANT",
                "payload",Map.of("payment",Map.of("entity",Map.of("id","pay_TEST"))),"createdAt","untrusted","updatedAt","untrusted","ignoredExtra","not-a-schema-field"));
        new MongoWalletGateway(mongo,new ObjectMapper()).saveWebhookAudit(body);
        ArgumentCaptor<Document> audit=ArgumentCaptor.forClass(Document.class);verify(rows).insertOne(audit.capture());
        assertInstanceOf(String.class,audit.getValue().get("payload"));assertInstanceOf(Date.class,audit.getValue().get("createdAt"));
        assertInstanceOf(Date.class,audit.getValue().get("updatedAt"));assertEquals(0,audit.getValue().get("__v"));
        assertFalse(audit.getValue().containsKey("ignoredExtra"));assertInstanceOf(Map.class,body.get("payload"));
        assertEquals("untrusted",body.get("createdAt"),"auditing must not rewrite the signed request object");
    }
    @Test void creditedLedgerMatchesActualCachedMongooseDefaultsAndCasts() throws Exception {
        ObjectMapper mapper=new ObjectMapper();JsonNode fixture=mapper.readTree(getClass().getResourceAsStream("/webhook-node-735a12d.json"));
        JsonNode expected=fixture.path("ledger").path("expected");
        var gw=new PaymentWebhookServiceTest.FakeWalletGateway();ObjectId user=new ObjectId(expected.path("userId").asText());
        gw.seedUser(user,0,"test@example.invalid","Haryana");gw.seedTransaction("order_TEST",user,84.75,100);
        var reader=mock(InternalPaymentOrderReader.class);when(reader.unique("order_TEST")).thenReturn(gw.txByOrder("order_TEST"));
        var api=mock(RazorpayPaymentStatusClient.class);
        Map<String,Object> entity=Map.of("id","pay_TEST","order_id","order_TEST","status","captured","captured",true,"amount",10000,"currency","INR");
        when(api.statusDetails("pay_TEST")).thenReturn(new ProviderPaymentStatus(true,PaymentReconciliationService.ReconStatus.SUCCESS,entity));
        new PaymentWebhookService(gw,reader,new PaymentProviderVerifier(null,null,api)).confirmPaymentWithWebhook(
                Map.of("event","payment.captured","payload",Map.of("payment",Map.of("entity",entity))));
        Document ledger=new Document(gw.ledgers.get(0));
        assertEquals(gw.txByOrder("order_TEST").get("_id"),ledger.get("transactionId"));
        assertEquals(user,ledger.get("userId"));assertInstanceOf(Date.class,ledger.get("startDate"));assertInstanceOf(Date.class,ledger.get("endDate"));
        ledger.put("userId",user.toHexString());ledger.put("transactionId",expected.path("transactionId").asText());
        // Dynamic clock/id values are independently typed/bound above, then normalized only for the shape comparison.
        ledger.put("startDate",expected.path("startDate").asText());ledger.put("endDate",expected.path("endDate").asText());
        for(String key:List.of("_id","createdAt","updatedAt","__v"))ledger.remove(key);
        assertEquals(expected,mapper.valueToTree(ledger));
    }
}
