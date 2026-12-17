package com.vedicmeet.appserver.consultant;

import com.fasterxml.jackson.databind.JsonNode;
import com.mongodb.client.*;
import com.mongodb.client.model.*;
import com.mongodb.client.result.UpdateResult;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.bson.types.ObjectId;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.ArgumentCaptor;
import org.springframework.data.mongodb.core.MongoTemplate;
import java.time.Instant;
import java.util.*;
import java.util.stream.Stream;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static com.vedicmeet.appserver.consultant.NodeOnlineTimeDashboardContractTest.*;

/** Source trace comparison over driver mocks; transactions still require real Mongo tests. */
class NodeOnlineTimeRepairContractTest {
    static Stream<JsonNode> cases(){return NodeOnlineTimeDashboardContractTest.cases();}
    @SuppressWarnings("unchecked") @ParameterizedTest(name="{index} cached repair") @MethodSource("cases")
    void sourceRepairMutationsAndResultRemainBoundToTheActor(JsonNode c)throws Exception{
        MongoTemplate mongo=mock(MongoTemplate.class);MongoCollection<Document> actors=mock(MongoCollection.class),online=mock(MongoCollection.class),daily=mock(MongoCollection.class),waitlists=mock(MongoCollection.class);
        when(mongo.getCollection(Collections.CONSULTANTS)).thenReturn(actors);when(mongo.getCollection(Collections.ONLINE_RECORDS)).thenReturn(online);when(mongo.getCollection(Collections.CONSULTANT_ONLINE_DAILY)).thenReturn(daily);when(mongo.getCollection(Collections.WAITLISTS)).thenReturn(waitlists);
        ObjectId actor=new ObjectId("000000000000000000000001");Document current=new Document("_id",actor);if(!c.get("status").isNull())current.put("sessionsStatus",map(c.get("status")));
        when(actors.findOneAndUpdate(any(Bson.class),any(Bson.class),any(FindOneAndUpdateOptions.class))).thenReturn(current);
        List<Document> sourceRows=rows(c.get("sessionsBefore"));List<Object> effects=new ArrayList<>();
        when(online.find(any(Bson.class))).thenAnswer(inv->{Document q=inv.getArgument(0);FindIterable<Document> it=mock(FindIterable.class,RETURNS_SELF);
            if(q.containsKey("type")){Document open=sourceRows.stream().filter(r->Objects.equals(q.get("type"),r.get("type"))&&r.get("endTime")==null).max(Comparator.comparing(r->r.getString("_id"))).orElse(null);when(it.first()).thenReturn(open);}
            else when(it.into(any())).thenAnswer(i->{Collection<Document> target=i.getArgument(0);target.addAll(rows(c.get("selectedOnline")));return target;});return it;});
        when(waitlists.find(any(Bson.class))).thenAnswer(inv->{FindIterable<Document> it=mock(FindIterable.class,RETURNS_SELF);when(it.into(any())).thenAnswer(i->{Collection<Document> target=i.getArgument(0);target.addAll(rows(c.get("selectedProgress")));return target;});return it;});
        doAnswer(inv->{Document row=inv.getArgument(0);Map<String,Object> trace=new LinkedHashMap<>();trace.put("kind","start");for(String key:List.of("consultantId","type","status","startTime","endTime","durationMinutes","lastFlushedAt","dateKey","meta"))trace.put(key,row.get(key));effects.add(trace);return null;}).when(online).insertOne(any(Document.class));
        when(online.updateOne(any(Bson.class),any(Bson.class))).thenAnswer(inv->{Document q=inv.getArgument(0),update=inv.getArgument(1);assertEquals(actor,q.get("consultantId"));assertTrue(q.containsKey("endTime"));assertNull(q.get("endTime"));Document set=new Document(update.get("$set",Document.class));set.remove("updatedAt");effects.add(Map.of("kind","stop","type",q.get("type"),"set",set));return UpdateResult.acknowledged(1,1L,null);});
        when(daily.updateOne(any(Bson.class),any(Bson.class),any(UpdateOptions.class))).thenAnswer(inv->{Document q=inv.getArgument(0),update=inv.getArgument(1);assertTrue(((UpdateOptions)inv.getArgument(2)).isUpsert());Document insert=update.get("$setOnInsert",Document.class);for(String field:ConsultantOnlineTimeDashboard.MINUTES)if(!update.get("$inc",Document.class).containsKey(field))assertEquals(0,insert.get(field));for(String field:ConsultantOnlineTimeDashboard.COUNTS)if(!update.get("$inc",Document.class).containsKey(field))assertEquals(0,insert.get(field));for(String field:update.get("$inc",Document.class).keySet())assertFalse(insert.containsKey(field));
            effects.add(Map.of("kind","daily","query",q,"update",new Document("$inc",update.get("$inc")).append("$setOnInsert",new Document("consultantId",actor).append("date",q.get("date"))),"options",Map.of("upsert",true,"new",true)));return UpdateResult.acknowledged(1,1L,null);});
        var result=new ConsultantOnlineTimeStore(mongo).dashboard(actor,ConsultantOnlineTimeDashboard.range(map(c.get("query")).get("range")),Date.from(Instant.parse(c.get("time").asText())));
        assertEquals(c.get("mutations"),canonical(effects),c.get("name").asText());assertEquals(c.get("expected").get("data"),canonical(result));
        ArgumentCaptor<Bson> filter=ArgumentCaptor.forClass(Bson.class),write=ArgumentCaptor.forClass(Bson.class);verify(actors).findOneAndUpdate(filter.capture(),write.capture(),any(FindOneAndUpdateOptions.class));Document f=(Document)filter.getValue();assertEquals(actor,f.get("_id"));assertEquals(true,f.get("status"));assertEquals(true,f.get("isAdminVerify"));assertEquals(new Document("$ne",true),f.get("isDeleted"));assertEquals(new Document("$inc",new Document("__v",1)),write.getValue());
        verify(mongo,never()).getCollection(Collections.USERS);verify(mongo,never()).getCollection(Collections.WALLET_TRANSACTIONS);
    }
}
