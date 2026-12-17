package com.vedicmeet.appserver.discovery;

import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.*;
import com.mongodb.client.*;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import com.vedicmeet.appserver.config.JacksonConfig;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.*;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.http.converter.json.Jackson2ObjectMapperBuilder;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

/** Actual source-method observations, including exact typed queries; does not execute Mongo. */
class ConsultantListNodeParityTest {
    static final ObjectMapper JSON=new ObjectMapper();
    static JsonNode fixture()throws Exception {
        try(var stream=ConsultantListNodeParityTest.class.getResourceAsStream("/consultant-list-node-735a12d.json")) {
            assertNotNull(stream);return JSON.readTree(stream);
        }
    }
    @TestFactory List<DynamicTest> sourceMethodCases()throws Exception {
        List<DynamicTest> tests=new ArrayList<>();
        for(JsonNode item:fixture().path("cases"))tests.add(DynamicTest.dynamicTest(item.path("name").asText(),()->compare(item)));
        return tests;
    }
    @Test void immutableSourceAndLimitsAreDeclared()throws Exception {
        JsonNode f=fixture();assertEquals("735a12d3fe1001453d4e97cc58448fa77a7cd2f1",f.path("sourceCommit").asText());
        assertEquals("utils/classes/user.js",f.path("sourceFile").asText());
        assertEquals("15765674ece0dd4bea93f9e0eb75c9c9cb5e91923e7a6aacbfde15aadef41453",f.path("methodSha256").asText());
        assertEquals(170,f.path("cases").size());assertTrue(f.path("scope").asText().contains("not a real Mongo aggregate"));
    }
    @SuppressWarnings("unchecked") void compare(JsonNode item)throws Exception {
        MongoTemplate mongo=mock(MongoTemplate.class);
        MongoCollection<Document> waitlists=mock(MongoCollection.class),settings=mock(MongoCollection.class),consultants=mock(MongoCollection.class),reviews=mock(MongoCollection.class);
        when(mongo.getCollection(Collections.WAITLISTS)).thenReturn(waitlists);
        when(mongo.getCollection(Collections.SEED_MASTERS)).thenReturn(settings);
        when(mongo.getCollection(Collections.CONSULTANTS)).thenReturn(consultants);
        when(mongo.getCollection(Collections.REVIEW_AND_RATINGS)).thenReturn(reviews);
        List<Object> events=new ArrayList<>();
        FindIterable<Document> busy=mock(FindIterable.class),master=mock(FindIterable.class);
        List<Document> busyRows=documents(item.path("busy").isMissingNode()?JSON.createArrayNode():item.path("busy"));
        when(waitlists.find(any(Bson.class))).thenAnswer(i->{
            Document query=i.getArgument(0);events.add(Arrays.asList("find","waitlists",query,new Document("consultant_id",1)));return busy;
        });
        when(busy.projection(any(Bson.class))).thenAnswer(i->{assertEquals(new Document("consultant_id",1),i.getArgument(0));return busy;});
        when(busy.into(any())).thenAnswer(i->{Collection<Document> out=i.getArgument(0);out.addAll(busyRows);return out;});
        when(settings.find(any(Bson.class))).thenAnswer(i->{events.add(List.of("findOne","seed_masters",(Object)i.getArgument(0)));return master;});
        JsonNode defaultMaster=JSON.readTree("{\"data\":{\"AddReviews\":{\"vip\":\"25\"}}}");
        when(master.first()).thenReturn((Document)hydrate(item.has("settings")?item.path("settings"):defaultMaster));
        List<Document> list=documents(item.has("list")?item.path("list"):JSON.readTree("[{\"_id\":{\"$oid\":\"111111111111111111111111\"},\"extras\":{\"group\":\"vip\"}},{\"_id\":{\"$oid\":\"222222222222222222222222\"}}]"));
        Document facet=item.has("facet")?(Document)hydrate(item.path("facet")):new Document("list",list).append("count",List.of(new Document("total",13)));
        AggregateIterable<Document> page=mock(AggregateIterable.class),reviewPage=mock(AggregateIterable.class);
        when(consultants.aggregate(anyList())).thenAnswer(i->{
            List<Document> pipeline=i.getArgument(0);events.add(List.of("aggregate","consultants",pipeline));
            if(item.path("fail").asText().equals("list"))throw new IllegalStateException("SYNTHETIC_LIST_FAILURE");
            assertSortOrder(item,pipeline);return page;
        });
        when(page.first()).thenReturn(facet);
        when(reviews.aggregate(anyList())).thenAnswer(i->{events.add(List.of("aggregate","review_and_ratings",(Object)i.getArgument(0)));
            if(item.path("fail").asText().equals("reviews"))throw new IllegalStateException("SYNTHETIC_REVIEWS_FAILURE");return reviewPage;});
        List<Document> reviewRows=documents(item.has("reviews")?item.path("reviews"):JSON.readTree("[{\"_id\":{\"$oid\":\"111111111111111111111111\"},\"total\":3}]"));
        when(reviewPage.into(any())).thenAnswer(i->{Collection<Document> out=i.getArgument(0);out.addAll(reviewRows);return out;});
        var service=new ConsultantListService(mongo);
        Map<String,Object> input=(Map<String,Object>)hydrate(item.path("input"));
        Document user=(Document)hydrate(item.has("user")?item.path("user"):JSON.readTree("{\"isMembership\":false}"));
        if(item.has("error")) {
            RuntimeException failure=assertThrows(RuntimeException.class,()->service.consultantList(input,user));
            assertEquals(item.path("error").asText(),failure.getMessage());
        }else{
            var builder=new Jackson2ObjectMapperBuilder();new JacksonConfig().mongoJsonCustomizer().customize(builder);ObjectMapper wire=builder.build();
            Map<String,Object> result=service.consultantList(input,user);
            assertEquals(item.path("result"),wire.readTree(wire.writeValueAsString(result)),"complete source response");
            assertEquals(Set.of("list","total","userMembership"),result.keySet());
        }
        assertEquals(item.path("events"),JSON.valueToTree(bson(events)),"typed BSON query/pipeline/port effects");
        // Only the four explicit read ports may be used. No writes, Redis, provider or timer port exists.
        verify(consultants,never()).insertOne(any(Document.class));verify(waitlists,never()).insertOne(any(Document.class));
        for(Object port:List.of(waitlists,settings,consultants,reviews))for(var invocation:mockingDetails(port).getInvocations())
            assertTrue(Set.of("find","aggregate").contains(invocation.getMethod().getName()),"read-only Mongo collection ports");
    }
    static void assertSortOrder(JsonNode item,List<Document> pipeline) {
        JsonNode expected=null;for(JsonNode event:item.path("events"))if(event.path(0).asText().equals("aggregate")&&event.path(1).asText().equals("consultants"))expected=event.path(2).path(2).path("$facet").path("list").path(0).path("$sort");
        assertNotNull(expected);List<String> keys=new ArrayList<>();expected.fieldNames().forEachRemaining(keys::add);
        Document facet=pipeline.get(2).get("$facet",Document.class);
        Document sort=facet.getList("list",Document.class).get(0).get("$sort",Document.class);
        assertEquals(keys,new ArrayList<>(sort.keySet()),"Mongo sort precedence must be ordered");
    }
    static Object hydrate(JsonNode node) {
        if(node.isMissingNode()||node.isNull())return null;
        if(node.isObject()) {
            if(node.has("$oid"))return new ObjectId(node.path("$oid").asText());
            Document value=new Document();node.fields().forEachRemaining(e->value.put(e.getKey(),hydrate(e.getValue())));return value;
        }
        if(node.isArray()){List<Object> value=new ArrayList<>();node.forEach(n->value.add(hydrate(n)));return value;}
        if(node.isBoolean())return node.asBoolean();if(node.isNumber())return node.numberValue();return node.asText();
    }
    @SuppressWarnings("unchecked") static List<Document> documents(JsonNode node){return (List<Document>)hydrate(node);}
    static Object bson(Object value) {
        if(value instanceof ObjectId id)return Map.of("$oid",id.toHexString());
        if(value instanceof Number n&&!Double.isFinite(n.doubleValue()))return Map.of("$numberDouble",Double.isNaN(n.doubleValue())?"NaN":n.doubleValue()>0?"Infinity":"-Infinity");
        if(value instanceof Map<?,?> input){Map<String,Object> output=new LinkedHashMap<>();input.forEach((key,item)->output.put(String.valueOf(key),bson(item)));return output;}
        if(value instanceof Iterable<?> input){List<Object> output=new ArrayList<>();input.forEach(item->output.add(bson(item)));return output;}
        return value;
    }
}
