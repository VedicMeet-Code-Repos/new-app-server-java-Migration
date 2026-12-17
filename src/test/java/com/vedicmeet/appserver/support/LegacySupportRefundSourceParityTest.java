package com.vedicmeet.appserver.support;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.core.type.TypeReference;
import com.mongodb.client.FindIterable;
import com.mongodb.client.MongoCollection;
import com.vedicmeet.appserver.config.AppConstants;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import com.vedicmeet.appserver.crypto.CryptoUtil;
import com.vedicmeet.appserver.media.MediaUploadService;
import com.vedicmeet.appserver.notification.PushNotificationService;
import com.vedicmeet.appserver.crypto.CryptoService;
import com.vedicmeet.appserver.admin.AdminSupportService;
import com.vedicmeet.appserver.admin.AdminMongoSupport;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;
import org.springframework.data.mongodb.core.MongoTemplate;
import java.util.*;
import java.util.stream.Stream;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Fails if migration silently creates a working money operation where pinned Node throws. */
class LegacySupportRefundSourceParityTest {
    static final String KEY="support-refund-test-only-key-not-real";
    @TestFactory Stream<DynamicTest> actualSourceFailureAndZeroWrites() throws Exception {
        ObjectMapper mapper=new ObjectMapper();JsonNode fixture;
        try(var input=getClass().getResourceAsStream("/support-refund-node-735a12d.json")) {
            assertNotNull(input);fixture=mapper.readTree(input);
        }
        assertTrue(fixture.path("helperMissing").asBoolean());List<DynamicTest> tests=new ArrayList<>();
        for(JsonNode c:fixture.path("cases"))for(boolean admin:new boolean[]{false,true})
            tests.add(DynamicTest.dynamicTest((admin?"admin-":"mobile-")+c.path("name").asText(),()->check(mapper,c,admin)));
        return tests.stream();
    }

    @SuppressWarnings("unchecked") private void check(ObjectMapper mapper,JsonNode c,boolean admin) {
        MongoTemplate mongo=mock(MongoTemplate.class);
        Map<String,MongoCollection<Document>> collections=new HashMap<>();
        when(mongo.getCollection(anyString())).thenAnswer(inv->collections.computeIfAbsent(inv.getArgument(0),n->mock(MongoCollection.class)));
        var forms=mongo.getCollection(Collections.CONSULTANT_FORM_REQUESTS);
        var support=mongo.getCollection(Collections.CUSTOMER_SUPPORT_QUERIES);
        var wallets=mongo.getCollection(Collections.WALLETS);
        var ledgers=mongo.getCollection(Collections.WALLET_TRANSACTIONS);
        Document form=Document.parse(c.path("form").toString());
        var formFind=find(c.path("options").path("noForm").asBoolean()?null:form);
        var supportFind=find(c.path("options").path("noSupport").asBoolean()?null:new Document("_id",form.get("_id")));
        when(forms.find(any(Bson.class))).thenReturn(formFind);
        when(support.find(any(Bson.class))).thenReturn(supportFind);
        when(forms.findOneAndUpdate(any(Bson.class),any(Bson.class),any(com.mongodb.client.model.FindOneAndUpdateOptions.class)))
                .thenReturn(new Document(form).append("isAmountRefunded",true));
        CryptoUtil crypto=new CryptoUtil(KEY);
        when(wallets.find(any(Bson.class))).thenAnswer(inv->{
            Document filter=inv.getArgument(0);boolean user=filter.containsKey("userId");
            boolean missing=c.path("options").path(user?"noUserWallet":"noConsWallet").asBoolean();
            return find(missing?null:new Document("_id",new ObjectId()).append("coins",crypto.encrypt(user?"100":"50")));
        });
        var legacy=new LegacySupportRefundService(mongo,new CryptoService(crypto,mapper));
        SupportService service=new SupportService(mongo,new AppConstants("bucket","ap-south-1"),mock(ChatServerClient.class),
                mock(PushNotificationService.class),mock(MediaUploadService.class),legacy);
        AdminSupportService adminService=new AdminSupportService(mongo,new AdminMongoSupport(mongo),service,mock(ChatServerClient.class),legacy);
        Map<String,Object> input=mapper.convertValue(c.path("input"),new TypeReference<>(){});
        assertEquals(c.path("expected").path("error").path("message").asText(),assertThrows(RuntimeException.class,
                ()->{if(admin)adminService.refund(input);else service.refundAmountToUser(input);}).getMessage());
        Set<String> mutations=Set.of("insertOne","insertMany","updateOne","updateMany","findOneAndUpdate","findOneAndDelete","deleteOne","bulkWrite");
        for(var entry:collections.entrySet())assertTrue(mockingDetails(entry.getValue()).getInvocations().stream()
                .noneMatch(inv->mutations.contains(inv.getMethod().getName())),"No mutation permitted: "+entry.getKey());
        verifyNoInteractions(ledgers);
    }

    @SuppressWarnings("unchecked") static FindIterable<Document> find(Document row) {
        FindIterable<Document> result=mock(FindIterable.class);
        when(result.projection(any(Bson.class))).thenReturn(result);when(result.first()).thenReturn(row);return result;
    }
}
