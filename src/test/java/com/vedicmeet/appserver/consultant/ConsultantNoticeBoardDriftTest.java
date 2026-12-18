package com.vedicmeet.appserver.consultant;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mongodb.client.MongoCollection;
import com.vedicmeet.appserver.auth.cache.AuthDocumentCache;
import com.vedicmeet.appserver.call.CallIntegrationOutboxService;
import com.vedicmeet.appserver.config.AppConstants;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.mongodb.core.MongoTemplate;

import java.util.Date;
import java.util.List;
import java.util.Map;

import static com.vedicmeet.appserver.testsupport.DriftMongoMocks.collection;
import static com.vedicmeet.appserver.testsupport.DriftMongoMocks.find;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Node c450766: a consultant's notice board shows only their own notices or global ones. */
class ConsultantNoticeBoardDriftTest {

    @Test
    void globalNoticesMeanConsultantTypeNoticesWithNoConsultantId() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        MongoCollection<Document> notices = collection(mongo, Collections.NOTICE_BOARDS);
        ObjectId me = new ObjectId();
        Document own = new Document("_id", new ObjectId()).append("isRead", List.of(me));
        Document global = new Document("_id", new ObjectId());
        var stub1 = find(List.of(own, global));
        when(notices.find(any(Bson.class))).thenReturn(stub1);
        when(notices.countDocuments(any(Bson.class))).thenReturn(2L);
        ConsultantSelfService service = new ConsultantSelfService(mongo, new ObjectMapper(),
                mock(AuthDocumentCache.class), mock(CallIntegrationOutboxService.class),
                new AppConstants("test-bucket", "ap-south-1"), 500, 4, 10);

        Map<String, Object> out = service.notices(new Document("_id", me).append("accountName", "Acharya")
                .append("createdAt", new Date(0)), 1, 10);

        ArgumentCaptor<Bson> filter = ArgumentCaptor.forClass(Bson.class);
        verify(notices).find(filter.capture());
        assertEquals(List.of(new Document("consultantId", me),
                new Document("userType", "cons").append("consultantId", null)),
                ((Document) filter.getValue()).get("$or"));
        assertEquals(2L, out.get("total"));
        assertEquals(false, own.get("isNew"));
        assertEquals(true, global.get("isNew"));
        assertEquals("Acharya", global.get("consultantName"));
    }
}
