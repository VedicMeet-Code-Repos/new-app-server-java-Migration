package com.vedicmeet.appserver.consultant;

import com.mongodb.client.FindIterable;
import com.mongodb.client.MongoCollection;
import com.mongodb.client.model.FindOneAndUpdateOptions;
import com.mongodb.client.result.UpdateResult;
import com.vedicmeet.appserver.call.CallIntegrationOutboxService;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.mongodb.MongoTransactionManager;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class ConsultantRefundServiceTest {
    @Test
    @SuppressWarnings({"unchecked", "rawtypes"})
    void refundRecordsTheConsultantDebitUnderConsultantId() {
        ObjectId consultantId = new ObjectId(), userId = new ObjectId(), waitlistId = new ObjectId();
        Document waitlist = new Document("_id", waitlistId).append("status", "completed")
                .append("user_id", userId.toHexString()).append("consultant_id", consultantId.toHexString())
                .append("onCompletion", new Document("amountToDeduct", 100).append("consultantAmount", 70));
        MongoTemplate mongo = mock(MongoTemplate.class);
        MongoCollection<Document> waitlists = mock(MongoCollection.class), users = mock(MongoCollection.class),
                consultants = mock(MongoCollection.class), ledger = mock(MongoCollection.class);
        when(mongo.getCollection(Collections.WAITLISTS)).thenReturn(waitlists);
        when(mongo.getCollection(Collections.USERS)).thenReturn(users);
        when(mongo.getCollection(Collections.CONSULTANTS)).thenReturn(consultants);
        when(mongo.getCollection(Collections.WALLET_TRANSACTIONS)).thenReturn(ledger);
        FindIterable<Document> waitlistFind = mock(FindIterable.class), consultantFind = mock(FindIterable.class);
        when(waitlists.find(any(Bson.class))).thenReturn(waitlistFind);
        when(waitlistFind.first()).thenReturn(waitlist);
        when(waitlists.findOneAndUpdate(any(Bson.class), any(Bson.class), any(FindOneAndUpdateOptions.class)))
                .thenReturn(waitlist);
        when(users.updateOne(any(Bson.class), any(Bson.class))).thenReturn(UpdateResult.acknowledged(1, 1L, null));
        when(consultants.find(any(Bson.class))).thenReturn(consultantFind);
        when(consultantFind.first()).thenReturn(new Document("wallet", 100));
        MongoTransactionManager transaction = mock(MongoTransactionManager.class);
        when(transaction.getTransaction(any())).thenReturn(new SimpleTransactionStatus());

        new ConsultantRefundService(mongo, mock(CallIntegrationOutboxService.class), transaction)
                .refundImmediately(new Document("_id", consultantId), waitlistId.toHexString());

        ArgumentCaptor<List> rows = ArgumentCaptor.forClass(List.class);
        verify(ledger).insertMany(rows.capture());
        Document user = (Document) rows.getValue().get(0);
        Document consultant = (Document) rows.getValue().get(1);
        assertEquals(userId, user.get("userId"));
        assertNull(user.get("consultantId"));
        assertNull(consultant.get("userId"));
        assertEquals(consultantId, consultant.get("consultantId"));
        assertEquals(1, consultant.get("transactionType"));
    }
}
