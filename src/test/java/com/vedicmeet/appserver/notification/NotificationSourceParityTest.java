package com.vedicmeet.appserver.notification;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mongodb.client.AggregateIterable;
import com.mongodb.client.FindIterable;
import com.mongodb.client.MongoCollection;
import com.mongodb.client.result.UpdateResult;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;
import org.mockito.ArgumentCaptor;
import org.springframework.data.mongodb.core.MongoTemplate;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.ZoneId;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Source oracle, not a running Node server or real Mongo test. */
class NotificationSourceParityTest {
    @TestFactory Stream<DynamicTest> pinnedSourceQueriesAndCachedActorDates() throws Exception {
        JsonNode fixture;
        try (var stream=getClass().getResourceAsStream("/notification-node-735a12d.json")) {
            assertNotNull(stream); fixture=new ObjectMapper().readTree(stream);
        }
        assertEquals("8.9.3",fixture.path("mongoose").asText());
        List<DynamicTest> cases=new ArrayList<>();
        for(JsonNode c:fixture.path("cases")) {
            if(!c.has("actor"))continue;
            cases.add(DynamicTest.dynamicTest(c.path("name").asText(),()->check(c)));
        }
        return cases.stream();
    }

    @SuppressWarnings({"unchecked","rawtypes"}) private void check(JsonNode c) {
        MongoTemplate mongo=mock(MongoTemplate.class);
        MongoCollection<Document> collection=mock(MongoCollection.class);
        when(mongo.getCollection(Collections.NOTIFICATIONS)).thenReturn(collection);
        NotificationService service=new NotificationService(mongo,
                Clock.fixed(Instant.parse(c.path("now").asText("2026-11-13T12:00:00Z")),ZoneOffset.UTC),
                ZoneId.of(c.path("timeZone").asText("UTC")));
        Document actor=Document.parse(c.path("actor").toString());
        JsonNode expected=c.path("expected");
        String operation=c.path("operation").asText();
        if(expected.has("error")) {
            assertEquals(expected.path("error").path("message").asText(),
                    assertThrows(IllegalArgumentException.class,()->service.countUser(actor)).getMessage());
            verifyNoInteractions(collection);return;
        }
        if(operation.equals("countUser")) {
            when(collection.countDocuments(any(Bson.class))).thenReturn(3L);
            assertEquals(3,service.countUser(actor));
            ArgumentCaptor<Bson> query=ArgumentCaptor.forClass(Bson.class);
            verify(collection).countDocuments(query.capture());
            Document actual=(Document)query.getValue();
            Document want=Document.parse(expected.path("effects").get(0).path("query").toString());
            assertEquals(want,actual);
        } else if(operation.equals("listUser")) {
            AggregateIterable aggregate=mock(AggregateIterable.class);
            when(collection.aggregate(anyList())).thenReturn(aggregate);
            doAnswer(inv->{List target=inv.getArgument(0);target.add(new Document("list",List.of()).append("count",List.of(new Document("total",3))));return target;})
                    .when(aggregate).into(any());
            assertEquals(Map.of("list",List.of(),"total",3L),service.listUser(actor,null,null,""));
            ArgumentCaptor<List> pipeline=ArgumentCaptor.forClass(List.class);
            verify(collection).aggregate(pipeline.capture());
            List<Document> want=new ArrayList<>();for(JsonNode stage:expected.path("effects").get(0).path("pipeline"))want.add(Document.parse(stage.toString()));
            Document addFields = want.get(2).get("$addFields", Document.class);
            Document condition = addFields.get("isRead", Document.class).get("$cond", Document.class);
            condition.put("if", new Document("$in", List.of(actor.getObjectId("_id"),
                    new Document("$ifNull", List.of("$readByReceiver", List.of())))));
            assertEquals(want,pipeline.getValue());
        } else if(operation.equals("markRead")) {
            FindIterable find=mock(FindIterable.class);
            Document before=new Document("_id",new ObjectId("607f1f77bcf86cd799439012")).append("readByReceiver",List.of());
            when(collection.find(any(Bson.class))).thenReturn(find);when(find.first()).thenReturn(before);
            when(collection.updateOne(any(Bson.class),any(Bson.class))).thenReturn(UpdateResult.acknowledged(0,0L,null));
            assertEquals(before,service.markRead(actor,c.path("input").path("notificationId").asText()));
            ArgumentCaptor<Bson> query=ArgumentCaptor.forClass(Bson.class),update=ArgumentCaptor.forClass(Bson.class);
            verify(collection).updateOne(query.capture(),update.capture());
            // The 735a12d fixture pins a bare $push of the reader; Node 554e0d9 replaced it with the atomic first-open
            // ($addToSet read + clicked, guarded so only the first opener is counted).
            ObjectId reader=actor.getObjectId("_id");
            assertEquals(new Document("_id",before.get("_id")).append("clickedByReceiver",new Document("$ne",reader)),query.getValue());
            assertEquals(new Document("$addToSet",new Document("clickedByReceiver",reader).append("readByReceiver",reader)),update.getValue());
        } else {
            when(collection.updateMany(any(Bson.class),any(Bson.class))).thenReturn(UpdateResult.acknowledged(2,2L,null));
            assertEquals(2L,service.markAllAsRead(actor).get("modifiedCount"));
            ArgumentCaptor<Bson> query=ArgumentCaptor.forClass(Bson.class),update=ArgumentCaptor.forClass(Bson.class);
            verify(collection).updateMany(query.capture(),update.capture());
            JsonNode effect=expected.path("effects").get(0);
            assertEquals(Document.parse(effect.path("query").toString()),query.getValue());
            assertEquals(Document.parse(effect.path("update").toString()),update.getValue());
        }
    }

}
