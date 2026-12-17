package com.vedicmeet.appserver.content;

import org.bson.Document;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** commentModel.create(input): the saved comment must look like a Mongoose-created one. */
class ExploreCommentDocumentTest {

    @Test
    void keepsSchemaFieldsAndFillsMongooseDefaults() {
        ObjectId exploreId = new ObjectId();
        ObjectId userId = new ObjectId();
        Date now = new Date();
        Map<String, Object> input = new LinkedHashMap<>();
        input.put("actionType", "comments");
        input.put("exploreId", exploreId.toHexString());
        input.put("comment", "Very helpful");
        input.put("device_info", new Document("os", "android"));

        Document doc = ExploreService.newComment(input, userId, now);

        assertTrue(doc.get("_id") instanceof ObjectId);
        assertEquals(exploreId, doc.get("exploreId"));
        assertEquals(userId, doc.get("userId"));
        assertEquals("Very helpful", doc.get("comment"));
        assertEquals("0", doc.get("type"));
        assertEquals(new ArrayList<>(), doc.get("reply"));
        assertEquals(new ArrayList<>(), doc.get("likes"));
        assertEquals(true, doc.get("status"));
        assertEquals(now, doc.get("createdAt"));
        assertEquals(now, doc.get("updatedAt"));
        assertEquals(0, doc.get("__v"));
        assertFalse(doc.containsKey("actionType"));
        assertFalse(doc.containsKey("device_info"));
        assertEquals(Arrays.asList("_id", "exploreId", "userId", "comment", "type", "reply", "likes",
                "status", "createdAt", "updatedAt", "__v"), new ArrayList<>(doc.keySet()));
    }

    @Test
    void missingCommentDefaultsToEmptyString() {
        Document doc = ExploreService.newComment(new LinkedHashMap<>(), new ObjectId(), new Date());
        assertEquals("", doc.get("comment"));
        assertFalse(doc.containsKey("exploreId"));
    }
}
