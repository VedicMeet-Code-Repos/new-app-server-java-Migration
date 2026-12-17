package com.vedicmeet.appserver.payment;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.databind.node.DecimalNode;
import com.mongodb.MongoClientSettings;
import com.mongodb.client.FindIterable;
import com.mongodb.client.MongoCollection;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import com.vedicmeet.appserver.config.JacksonConfig;
import com.vedicmeet.appserver.crypto.CryptoService;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.ArgumentCaptor;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.http.converter.json.Jackson2ObjectMapperBuilder;

import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class RechargePersistenceNodeBoundaryTest {
    static final ObjectMapper MAPPER;
    static {
        var builder = Jackson2ObjectMapperBuilder.json();
        new JacksonConfig().mongoJsonCustomizer().customize(builder);
        MAPPER = builder.build();
    }
    static JsonNode fixtures() throws Exception {
        JsonNode root = MAPPER.readTree(RechargePersistenceNodeBoundaryTest.class
                .getResourceAsStream("/recharge-persistence-node-735a12d.json"));
        assertEquals("735a12d3fe1001453d4e97cc58448fa77a7cd2f1", root.path("sourceCommit").asText());
        assertEquals("8.9.3", root.path("mongooseVersion").asText());
        return root;
    }
    static Stream<JsonNode> initialCases() throws Exception {
        return StreamSupport.stream(fixtures().path("initialCases").spliterator(), false);
    }
    @ParameterizedTest @MethodSource("initialCases")
    void initialBsonAndEncryptedJsonMatchActualCachedMongoose(JsonNode c) throws Exception {
        Fixture f = new Fixture();
        f.seed(c.path("settings")); f.master(c.path("master"));
        assertEquals("synthetic-cipher", f.service.initiate(input(c.path("input")), f.user));
        var stored = ArgumentCaptor.forClass(Document.class);
        verify(f.saved).insertOne(stored.capture());
        Document row = stored.getValue();
        assertInstanceOf(String.class, row.get("coins"));
        assertEquals(Double.parseDouble(c.path("expected").path("coins").asText()),
                Double.parseDouble(row.getString("coins")), "Original coin arithmetic must remain intact");
        assertInstanceOf(Number.class, row.get("rechargeAmount"));
        assertInstanceOf(Number.class, row.get("finalGst"));
        assertFalse(row.containsKey("id"), "Mongoose virtual id is not persisted");
        var encrypted = ArgumentCaptor.forClass(Object.class);
        verify(f.crypto).encrypt(encrypted.capture());
        ObjectNode actual = MAPPER.valueToTree(encrypted.getValue());
        assertEquals(row.getObjectId("_id").toHexString(), actual.path("id").asText());
        ObjectNode expected = (ObjectNode) c.path("expected").deepCopy();
        for (String field : List.of("_id", "id", "createdAt", "updatedAt")) {actual.remove(field);expected.remove(field);}
        // JSON has one numeric kind: 0 and 0.0 are identical values, not String/Number casts.
        // Compare exact decimal values (no epsilon/tolerance); preserve all field/type assertions above.
        assertEquals(canonicalNumbers(expected), canonicalNumbers(actual), c.path("name").asText());
    }
    static Stream<JsonNode> initialErrorCases() throws Exception {
        return StreamSupport.stream(fixtures().path("initialErrorCases").spliterator(), false);
    }
    @ParameterizedTest @MethodSource("initialErrorCases")
    void limitsKeepExactSourceErrorAndNeverInsertInvalidSnapshot(JsonNode c) {
        Fixture f=new Fixture();f.seed(c.path("settings"));f.master(c.path("master"));
        var failure=assertThrows(IllegalArgumentException.class,
                ()->f.service.initiate(input(c.path("input")),f.user),c.path("name").asText());
        assertEquals(c.path("error").asText(),failure.getMessage());
        verify(f.saved,never()).insertOne(any(Document.class));verifyNoInteractions(f.crypto,f.gateway);
        // Deliberate existing safety boundary: Java validates before deleting the previous snapshot.
        // This does not assert Node's destructive delete-before-validation side effect.
    }
    private static JsonNode canonicalNumbers(JsonNode value) {
        if(value.isNumber())return DecimalNode.valueOf(value.decimalValue().stripTrailingZeros());
        if(value.isObject()){
            ObjectNode out=MAPPER.createObjectNode();value.fields().forEachRemaining(e->out.set(e.getKey(),canonicalNumbers(e.getValue())));return out;
        }
        if(value.isArray()){
            var out=MAPPER.createArrayNode();value.forEach(item->out.add(canonicalNumbers(item)));return out;
        }
        return value;
    }
    @Test
    void transactionBsonCastingAndRetryDefaultDoNotLeakIntoTheNodeResponse() throws Exception {
        JsonNode c = fixtures().path("transaction"); Fixture f = new Fixture();
        Map<String,Object> request = input(c.path("input"));
        Document authority = new Document(request).append("_id",new ObjectId((String)request.get("orderInitiateId")))
                .append("userId",f.user.get("_id"));
        FindIterable<Document> authorityRows = f.rows(authority);
        when(f.saved.find(any(Bson.class))).thenReturn(authorityRows);
        when(f.gateway.createOrder(eq(request.get("paidAmount")),eq("INR"),eq(f.user.getObjectId("_id").toHexString())))
                .thenReturn(input(c.path("gateway")));
        assertEquals("synthetic-cipher",f.service.create(request,f.user));
        var stored = ArgumentCaptor.forClass(Document.class);verify(f.transactions).insertOne(stored.capture());
        Document row = stored.getValue();
        var bson = row.toBsonDocument(Document.class, MongoClientSettings.getDefaultCodecRegistry());
        assertTrue(bson.get("paidAmount").isNumber(), "Mongo numeric recharge aggregates must see a Number");
        assertTrue(bson.get("coins").isNumber()); assertTrue(bson.get("baseAmount").isNumber());
        assertTrue(bson.get("orderCreatedDate").isDateTime());
        JsonNode actual = MAPPER.valueToTree(row), expected = c.path("expected");
        for(String field:List.of("paidAmount","coins","baseAmount","orderCreatedDate","status","platform",
                "currency","paymentMethod","metaEventRetryCount","metaEventFired","eventQueuedFired")) {
            assertEquals(expected.get(field),actual.get(field),field);
        }
        assertEquals(0,((Number)row.get("metaEventRetryCount")).intValue());
        var encrypted = ArgumentCaptor.forClass(Object.class); verify(f.crypto).encrypt(encrypted.capture());
        assertEquals(c.path("response"),MAPPER.valueToTree(encrypted.getValue()),"Node encrypts the pre-Mongoose object, not the persisted row");
        verify(f.saved).deleteOne(new Document("_id",authority.get("_id")));
    }
    @SuppressWarnings("unchecked") static Map<String,Object> input(JsonNode node) {return MAPPER.convertValue(node,Map.class);}
    @SuppressWarnings("unchecked")
    static class Fixture {
        final MongoTemplate mongo=mock(MongoTemplate.class);
        final MongoCollection<Document> saved=mock(MongoCollection.class), transactions=mock(MongoCollection.class),
                seeds=mock(MongoCollection.class), masters=mock(MongoCollection.class);
        final RechargePaymentServiceClient gateway=mock(RechargePaymentServiceClient.class);
        final CryptoService crypto=mock(CryptoService.class);
        final Document user=new Document("_id",new ObjectId("000000000000000000000011"));
        final PaymentOrderService service=new PaymentOrderService(mongo,gateway,crypto,MAPPER);
        Fixture(){
            when(mongo.getCollection(Collections.SAVE_INITIAL_PAYMENTS)).thenReturn(saved);
            when(mongo.getCollection(Collections.TRANSACTIONS)).thenReturn(transactions);
            when(mongo.getCollection(Collections.SEED_MASTERS)).thenReturn(seeds);
            when(mongo.getCollection(Collections.MASTERS)).thenReturn(masters);
            when(crypto.encrypt(any())).thenReturn("synthetic-cipher");
        }
        FindIterable<Document> rows(Document row){
            FindIterable<Document> rows=mock(FindIterable.class);
            when(rows.projection(any(Bson.class))).thenReturn(rows);when(rows.first()).thenReturn(row);return rows;
        }
        void seed(JsonNode value){FindIterable<Document> result=rows(Document.parse(value.toString()));when(seeds.find(any(Bson.class))).thenReturn(result);}
        void master(JsonNode value){FindIterable<Document> result=rows(Document.parse(value.toString()));when(masters.find()).thenReturn(result);}
    }
}
