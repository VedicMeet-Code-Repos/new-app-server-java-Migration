package com.vedicmeet.appserver.admin;

import com.mongodb.client.AggregateIterable;
import com.mongodb.client.FindIterable;
import com.mongodb.client.MongoCollection;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import com.vedicmeet.appserver.notification.AdminNotificationClient;
import com.vedicmeet.appserver.notification.NotificationHttpTransport;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.core.type.TypeReference;
import org.junit.jupiter.api.TestFactory;
import org.junit.jupiter.api.DynamicTest;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.mongodb.core.MongoTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class AdminNotificationServiceTest {
    private final AdminNotificationClient notifications = mock(AdminNotificationClient.class);

    @TestFactory java.util.stream.Stream<DynamicTest> threeActualPinnedAdminMethodsMatchSidecarRequests() throws Exception {
        ObjectMapper mapper=new ObjectMapper();JsonNode fixture;
        try(var input=getClass().getResourceAsStream("/notification-node-735a12d.json")) {
            assertNotNull(input);fixture=mapper.readTree(input);
        }
        List<DynamicTest> tests=new ArrayList<>();
        for(JsonNode c:fixture.path("cases")) {
            String operation=c.path("operation").asText();
            if(!List.of("sendNotification","addScheduledNotification","cancelScheduledNotification").contains(operation))continue;
            tests.add(DynamicTest.dynamicTest(c.path("name").asText(),()->{
                MongoTemplate mongo=mock(MongoTemplate.class);
                MongoCollection<Document> stored=collection(mongo,Collections.SCHEDULED_NOTIFICATIONS);
                NotificationHttpTransport http=mock(NotificationHttpTransport.class);
                JsonNode expected=c.path("expected");
                when(http.exchange(org.mockito.ArgumentMatchers.anyString(),org.mockito.ArgumentMatchers.anyString(),
                        org.mockito.ArgumentMatchers.anyMap(),org.mockito.ArgumentMatchers.anyString(),org.mockito.ArgumentMatchers.anyString()))
                        .thenReturn(new NotificationHttpTransport.Response(200,expected.path("result").toString()));
                var service=new AdminNotificationService(mongo,new AdminMongoSupport(mongo),
                        new AdminNotificationClient(true,true,"https://notification.test.invalid",http,mapper));
                Map<String,Object> input=mapper.convertValue(c.path("input"),new TypeReference<>(){});
                if(expected.has("error")) {
                    assertEquals(expected.path("error").path("message").asText(),assertThrows(IllegalStateException.class,()->service.send(input)).getMessage());
                    verify(stored,never()).insertOne(any(Document.class));verifyNoInteractions(http);return;
                }
                Map<String,Object> actual=switch(operation) {
                    case "sendNotification"->service.send(input);
                    case "addScheduledNotification"->service.schedule(input);
                    default->service.cancelScheduled(Map.of("notificationId",String.valueOf(input.get("notificationId"))));
                };
                assertEquals(expected.path("result"),mapper.valueToTree(actual));
                JsonNode effect=expected.path("effects").get(operation.equals("sendNotification")?1:0);
                ObjectNode want=effect.path("body").deepCopy();
                if(operation.equals("sendNotification")) {
                    var insert=ArgumentCaptor.forClass(Document.class);verify(stored).insertOne(insert.capture());
                    want.put("notificationId",insert.getValue().getObjectId("_id").toHexString());
                    Object title=input.get("title");assertEquals(title==null?null:String.valueOf(title).trim(),insert.getValue().get("title"));
                    assertEquals(0,insert.getValue().get("__v"));
                }
                var body=ArgumentCaptor.forClass(String.class);
                verify(http).exchange(org.mockito.ArgumentMatchers.eq(effect.path("kind").asText()),
                        org.mockito.ArgumentMatchers.eq(effect.path("url").asText()),org.mockito.ArgumentMatchers.eq(Map.of()),
                        org.mockito.ArgumentMatchers.eq("application/json"),body.capture());
                assertEquals(want,mapper.readTree(body.getValue()));
            }));
        }
        return tests.stream();
    }

    @Test
    @SuppressWarnings("unchecked")
    void listUsesInstantFilterUnescapedSearchAndAddsVirtualId() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        MongoCollection<Document> coll = collection(mongo, Collections.SCHEDULED_NOTIFICATIONS);
        FindIterable<Document> find = findReturning(List.of(new Document("_id", new ObjectId()).append("title", "Sale")));
        when(coll.find(any(Bson.class))).thenReturn(find);
        when(coll.countDocuments(any(Bson.class))).thenReturn(1L);
        ArgumentCaptor<Bson> filter = ArgumentCaptor.forClass(Bson.class);

        Map<String, Object> out = service(mongo).list(Map.of("page", "2", "limit", "5", "search", "a+b"));

        verify(coll).find(filter.capture());
        Document params = (Document) filter.getValue();
        assertEquals("instant", params.get("notificationType"));
        assertEquals(new Document("$regex", ".*a+b.*").append("$options", "i"), params.get("title"));
        assertEquals(1L, out.get("total"));
        Document first = (Document) ((List<?>) out.get("list")).get(0);
        assertNotNull(first.get("id"));
    }

    @Test
    void sendPersistsTrimmedCampaignButSendsSourceOriginalPayloadAndSavedId() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        MongoCollection<Document> coll = collection(mongo, Collections.SCHEDULED_NOTIFICATIONS);
        ArgumentCaptor<Document> insert = ArgumentCaptor.forClass(Document.class);

        Map<String,Object> response=Map.of("success",true,"result",Map.of("queued",true));
        when(notifications.instant(any())).thenReturn(response);
        Map<String, Object> out = service(mongo).send(Map.of(
                "title", "  Hi  ",
                "message", "  Body  ",
                "userType", "all",
                "ignored", "drop"));

        verify(coll).insertOne(insert.capture());
        Document saved = insert.getValue();
        assertEquals("Hi", saved.get("title"));
        assertEquals("Body", saved.get("message"));
        assertEquals("all", saved.get("userType"));
        assertEquals("all", saved.get("activeUserType"));
        assertEquals("instant", saved.get("notificationType"));
        assertEquals("scheduled", saved.get("status"));
        assertFalse(saved.containsKey("ignored"));
        assertNotNull(saved.get("createdAt"));
        ArgumentCaptor<Map<String,Object>> request=ArgumentCaptor.forClass(Map.class);
        verify(notifications).requireReady();
        verify(notifications).instant(request.capture());
        assertEquals(Map.of("title","  Hi  ","message","  Body  ","userType","all",
                "activeUserType","all","notificationType","instant",
                "notificationId",saved.getObjectId("_id").toHexString()),request.getValue());
        assertEquals(response,out);
    }

    @Test
    void deleteThrowsWhenNotificationMissing() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        MongoCollection<Document> coll = collection(mongo, Collections.NOTIFICATIONS);
        FindIterable<Document> find = findReturning(List.of());
        when(coll.find(any(Bson.class))).thenReturn(find);

        IllegalStateException error = assertThrows(IllegalStateException.class,
                () -> service(mongo).delete(Map.of("notificationId", "507f1f77bcf86cd799439011")));

        assertEquals("NOTIFICATION_NOT_EXIST", error.getMessage());
        verify(coll, never()).findOneAndDelete(any(Bson.class));
    }

    @Test
    void deleteReturnsEmptyResultAfterFindOneAndDelete() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        MongoCollection<Document> coll = collection(mongo, Collections.NOTIFICATIONS);
        FindIterable<Document> find = findReturning(List.of(new Document("_id", new ObjectId())));
        when(coll.find(any(Bson.class))).thenReturn(find);

        Map<String, Object> out = service(mongo).delete(Map.of("notificationId", "507f1f77bcf86cd799439011"));

        verify(coll).findOneAndDelete(any(Bson.class));
        assertEquals(Map.of(), out);
    }

    @Test
    void adminNotificationReturnsFacetListAndTotal() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        MongoCollection<Document> coll = collection(mongo, Collections.NOTIFICATIONS);
        Document facet = new Document("list", List.of(new Document("_id", new ObjectId()).append("title", "Admin")))
                .append("count", List.of(new Document("total", 7)));
        AggregateIterable<Document> aggregate = aggregateReturning(List.of(facet));
        when(coll.aggregate(anyList())).thenReturn(aggregate);
        ArgumentCaptor<List> pipeline = ArgumentCaptor.forClass(List.class);

        Map<String, Object> out = service(mongo).adminNotification(Map.of("page", "1", "limit", "10"));

        verify(coll).aggregate(pipeline.capture());
        assertEquals(3, pipeline.getValue().size());
        assertEquals(7L, out.get("total"));
        Document first = (Document) ((List<?>) out.get("list")).get(0);
        assertEquals("Admin", first.get("title"));
        assertNotNull(first.get("id"));
    }

    @Test
    void readNotificationPreservesMissingUserArgumentBugWhenDocumentExists() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        MongoCollection<Document> coll = collection(mongo, Collections.NOTIFICATIONS);
        FindIterable<Document> find = findReturning(List.of(new Document("_id", new ObjectId())));
        when(coll.find(any(Bson.class))).thenReturn(find);

        IllegalStateException error = assertThrows(IllegalStateException.class,
                () -> service(mongo).readNotification(Map.of("notificationId", "507f1f77bcf86cd799439011")));

        assertEquals("Cannot read properties of undefined (reading '_id')", error.getMessage());
        verify(coll, never()).findOneAndUpdate(any(Bson.class), any(Bson.class));
    }

    @Test
    void readNotificationReturnsNullWhenDocumentMissingBeforeUserBug() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        MongoCollection<Document> coll = collection(mongo, Collections.NOTIFICATIONS);
        FindIterable<Document> find = findReturning(List.of());
        when(coll.find(any(Bson.class))).thenReturn(find);

        assertNull(service(mongo).readNotification(Map.of("notificationId", "507f1f77bcf86cd799439011")));
    }

    @Test
    void countPreservesUndefinedNotificationCountDeadEndpoint() {
        MongoTemplate mongo = mock(MongoTemplate.class);

        IllegalStateException error = assertThrows(IllegalStateException.class,
                () -> service(mongo).count(Map.of()));

        assertEquals("NotificationService.notificationCount is not a function", error.getMessage());
        verifyNoInteractions(mongo);
    }

    @Test
    void scheduledUsesAggregationPipelineAndTotal() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        MongoCollection<Document> coll = collection(mongo, Collections.SCHEDULED_NOTIFICATIONS);
        AggregateIterable<Document> aggregate = aggregateReturning(List.of(new Document("_id", new ObjectId()).append("title", "Later")));
        when(coll.aggregate(anyList())).thenReturn(aggregate);
        when(coll.countDocuments(any(Bson.class))).thenReturn(3L);
        ArgumentCaptor<List> pipeline = ArgumentCaptor.forClass(List.class);

        Map<String, Object> out = service(mongo).scheduled(Map.of("page", "2", "limit", "2", "search", "x.y"));

        verify(coll).aggregate(pipeline.capture());
        Document match = (Document) ((Document) pipeline.getValue().get(0)).get("$match");
        assertEquals("scheduled", match.get("notificationType"));
        assertEquals(new Document("$regex", ".*x.y.*").append("$options", "i"), match.get("title"));
        assertEquals(3L, out.get("total"));
        assertEquals("Later", ((Document) ((List<?>) out.get("list")).get(0)).get("title"));
    }

    @Test
    void scheduleAndCancelDelegatePersistenceToSidecarAndPreserveItsResults() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        AdminNotificationService service = service(mongo);

        Map<String,Object> accepted=Map.of("success",true,"result",Map.of("queued",true));
        Map<String,Object> rejected=Map.of("success",false,"message","not found");
        when(notifications.schedule(any())).thenReturn(accepted);
        when(notifications.cancel(any())).thenReturn(rejected);
        Map<String, Object> scheduled = service.schedule(Map.of("title", " T ", "message", " M ", "userType", "user"));
        Map<String, Object> cancelled = service.cancelScheduled(Map.of("notificationId", "abc"));

        assertEquals(accepted,scheduled);
        assertEquals(rejected,cancelled);
        verify(notifications).schedule(Map.of("title"," T ","message"," M ","userType","user"));
        verify(notifications).cancel(Map.of("notificationId","abc"));
        verifyNoInteractions(mongo);
    }

    @Test void disabledTransportPreventsEvenTheLocalInstantCampaignInsert() {
        MongoTemplate mongo=mock(MongoTemplate.class);
        org.mockito.Mockito.doThrow(new IllegalStateException("ADMIN_NOTIFICATION_DISABLED")).when(notifications).requireReady();
        assertEquals("ADMIN_NOTIFICATION_DISABLED",assertThrows(IllegalStateException.class,
                ()->service(mongo).send(Map.of("userType","all"))).getMessage());
        verifyNoInteractions(mongo);
        verify(notifications,never()).instant(any());
    }

    @Test
    void pipelinesAreParseableAndMatchNodeShapes() {
        AdminNotificationService service = service(mock(MongoTemplate.class));

        assertDoesNotThrow(() -> service.adminNotificationPipeline(5, 10).forEach(Document::toJson));
        assertDoesNotThrow(() -> service.scheduledPipeline(new Document("notificationType", "scheduled"), 0, 10)
                .forEach(Document::toJson));
        assertEquals(3, service.adminNotificationPipeline(0, 10).size());
        assertEquals(4, service.scheduledPipeline(new Document(), 0, 10).size());
    }

    @SuppressWarnings("unchecked")
    private MongoCollection<Document> collection(MongoTemplate mongo, String name) {
        MongoCollection<Document> coll = mock(MongoCollection.class);
        when(mongo.getCollection(name)).thenReturn(coll);
        return coll;
    }

    @SuppressWarnings("unchecked")
    private FindIterable<Document> findReturning(List<Document> rows) {
        FindIterable<Document> find = mock(FindIterable.class);
        when(find.sort(any(Bson.class))).thenReturn(find);
        when(find.skip(anyInt())).thenReturn(find);
        when(find.limit(anyInt())).thenReturn(find);
        when(find.first()).thenReturn(rows.isEmpty() ? null : rows.get(0));
        doAnswer(inv -> {
            List<Document> target = inv.getArgument(0);
            target.addAll(rows);
            return target;
        }).when(find).into(any());
        return find;
    }

    @SuppressWarnings("unchecked")
    private AggregateIterable<Document> aggregateReturning(List<Document> rows) {
        AggregateIterable<Document> aggregate = mock(AggregateIterable.class);
        doAnswer(inv -> {
            List<Document> target = inv.getArgument(0);
            target.addAll(rows);
            return target;
        }).when(aggregate).into(any());
        return aggregate;
    }

    private AdminNotificationService service(MongoTemplate mongo) {
        return new AdminNotificationService(mongo, new AdminMongoSupport(mongo), notifications);
    }
}
