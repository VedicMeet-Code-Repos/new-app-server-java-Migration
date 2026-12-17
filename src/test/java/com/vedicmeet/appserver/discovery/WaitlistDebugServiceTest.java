package com.vedicmeet.appserver.discovery;

import com.mongodb.client.MongoCollection;
import com.vedicmeet.appserver.config.AppConstants;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.mongodb.core.MongoTemplate;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Tests for {@link WaitlistDebugService} — the debug waitlist scaffolding
 * (rest-apis/modules/waitlist.js + utils/classes/waitlist.js). Validates the hand-built
 * getUserWaitlists aggregation shape and the addToWaitlist Mongoose-default behaviour, with
 * no live datastore.
 */
class WaitlistDebugServiceTest {

    private static final String MEDIA_URL = "MEDIA_URL_SENTINEL/";

    @Test
    void userWaitlistPipelineIsValidAndInjectsMediaUrl() {
        List<Document> pipeline = WaitlistDebugService.buildUserWaitlistPipeline("user-1", MEDIA_URL);

        assertEquals(4, pipeline.size(), "getUserWaitlists main aggregation is 4 stages");
        assertTrue(pipeline.get(0).containsKey("$match"));
        assertTrue(pipeline.get(1).containsKey("$lookup"));
        assertTrue(pipeline.get(2).containsKey("$lookup"));
        assertTrue(pipeline.get(3).containsKey("$project"));

        Document match = (Document) pipeline.get(0).get("$match");
        assertEquals("user-1", match.get("user_id"));

        Document consultantLookup = (Document) pipeline.get(1).get("$lookup");
        assertEquals(Collections.CONSULTANTS, consultantLookup.get("from"));
        Document busyLookup = (Document) pipeline.get(2).get("$lookup");
        assertEquals(Collections.WAITLISTS, busyLookup.get("from"));

        // Every stage must be BSON-serializable (valid aggregation) and the profileImage $concat
        // must carry the injected media URL + the http(s) regex guard.
        StringBuilder json = new StringBuilder();
        for (Document stage : pipeline) {
            json.append(stage.toJson());
        }
        String flat = json.toString();
        assertTrue(flat.contains(MEDIA_URL), "mediaUrl must be injected into the profileImage $concat");
        assertTrue(flat.contains("$regexMatch"), "profileImage branch keeps the ^https?:// guard");
        assertTrue(flat.contains("$toObjectId"), "consultant $lookup casts consultant_id to ObjectId");
    }

    @Test
    void addToWaitlistAppliesSchemaDefaultsAndReturnsInsertedDoc() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        MongoCollection<Document> coll = collection(mongo, Collections.WAITLISTS);
        WaitlistDebugService service = new WaitlistDebugService(mongo, mock(TimerReadService.class),
                new AppConstants("test-bucket", "test-region"), mock(WaitlistStatusService.class));

        Document input = new Document("user_id", "123456")
                .append("consultant_id", "234567")
                .append("requested_time", 250)
                .append("priority", 1);

        Document saved = service.addToWaitlist(input);

        ArgumentCaptor<Document> captor = ArgumentCaptor.forClass(Document.class);
        verify(coll).insertOne(captor.capture());
        Document doc = captor.getValue();
        assertSame(saved, doc, "addToWaitlist returns the inserted document");

        // Caller-provided values preserved.
        assertEquals("123456", doc.get("user_id"));
        assertEquals("234567", doc.get("consultant_id"));
        assertEquals(250, doc.get("requested_time"));

        // Mongoose schema defaults filled in.
        assertEquals("private_call", doc.get("used_for"));
        assertEquals("waiting", doc.get("status"));
        assertEquals(1, doc.get("priority"));
        assertNull(doc.get("coupon"));
        assertNull(doc.get("onCompletion"));
        assertTrue(doc.get("logs") instanceof List<?> logs && logs.isEmpty());
        assertEquals(0, doc.get("__v"));
        assertTrue(doc.get("_id") instanceof ObjectId);
        assertTrue(doc.containsKey("createdAt"));
        assertTrue(doc.containsKey("updatedAt"));

        // Paths with no schema default and not supplied stay omitted (Mongoose drops unset no-default paths).
        assertFalse(doc.containsKey("session_info"));
        assertFalse(doc.containsKey("orderId"));
        assertFalse(doc.containsKey("request_form"));
        assertFalse(doc.containsKey("timeLap"));
    }

    @SuppressWarnings("unchecked")
    private static MongoCollection<Document> collection(MongoTemplate mongo, String name) {
        MongoCollection<Document> coll = mock(MongoCollection.class);
        when(mongo.getCollection(name)).thenReturn(coll);
        return coll;
    }
}
