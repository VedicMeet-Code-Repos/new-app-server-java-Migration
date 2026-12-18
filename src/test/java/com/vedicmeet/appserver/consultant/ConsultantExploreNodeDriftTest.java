package com.vedicmeet.appserver.consultant;

import com.mongodb.client.MongoCollection;
import com.vedicmeet.appserver.cache.CacheService;
import com.vedicmeet.appserver.call.CallIntegrationOutboxService;
import com.vedicmeet.appserver.config.AppConstants;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.mongodb.core.MongoTemplate;

import java.util.List;
import java.util.Map;

import static com.vedicmeet.appserver.testsupport.DriftMongoMocks.collection;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/** Node 554e0d9 consultant explore: uploads wait for approval, list defaults to everything, 40 MB cap. */
class ConsultantExploreNodeDriftTest {

    private MongoCollection<Document> explores;
    private CallIntegrationOutboxService outbox;
    private ConsultantExploreService service;
    private final Document actor = new Document("_id", new ObjectId()).append("accountName", "Acharya");

    @BeforeEach
    void setup() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        explores = collection(mongo, Collections.EXPLORES);
        outbox = mock(CallIntegrationOutboxService.class);
        service = new ConsultantExploreService(mongo, mock(CacheService.class),
                new AppConstants("test-bucket", "ap-south-1"), outbox);
    }

    @Test
    void aConsultantUploadIsSavedHiddenAndNoFollowerIsNotifiedYet() {
        Document post = service.add(actor, Map.of("title", "Reel", "postType", "text"), List.of(), null, null, null);

        ArgumentCaptor<Document> saved = ArgumentCaptor.forClass(Document.class);
        verify(explores).insertOne(saved.capture());
        assertEquals(false, saved.getValue().get("status"));
        assertEquals(false, post.get("status"));
        verify(outbox, never()).enqueue(anyString(), anyString(), any());
    }

    @Test
    void theAddMessageAndSizeCapMatchNode() {
        assertEquals("Video uploaded successfully and is waiting for approval", ConsultantExploreController.ADD_MESSAGE);
        assertEquals(40L * 1024 * 1024, ConsultantExploreController.MAX_VIDEO_BYTES);
    }

    @Test
    void listDefaultsToAllPostsUnlessAllIsExplicitlyFalse() {
        assertTrue(ConsultantExploreController.includeAll(null, null));
        assertTrue(ConsultantExploreController.includeAll(true, false));
        assertTrue(ConsultantExploreController.includeAll(false, true));
        assertFalse(ConsultantExploreController.includeAll(false, false));
        assertFalse(ConsultantExploreController.includeAll(false, null));
    }
}
