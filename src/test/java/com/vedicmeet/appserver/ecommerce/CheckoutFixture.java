package com.vedicmeet.appserver.ecommerce;
import com.fasterxml.jackson.databind.*;
import org.bson.Document;
import org.bson.types.ObjectId;
import java.time.*;
import java.util.*;
import java.util.stream.Stream;
final class CheckoutFixture {
    static final ObjectMapper JSON=new ObjectMapper();static final JsonNode ROOT=load();static final Date NOW=Date.from(Instant.parse(ROOT.path("time").asText()));static final Clock CLOCK=Clock.fixed(NOW.toInstant(),ZoneOffset.UTC);static final ObjectId USER=new ObjectId("000000000000000000000003"),ORDER=new ObjectId("00000000000000000000005a");
    static JsonNode load(){try(var in=CheckoutFixture.class.getResourceAsStream("/ecommerce-checkout-node-735a12d.json")){return JSON.readTree(in);}catch(Exception e){throw new ExceptionInInitializerError(e);}}
    static Stream<JsonNode> cases(String key){List<JsonNode> rows=new ArrayList<>();ROOT.path(key).forEach(rows::add);return rows.stream();}
    @SuppressWarnings("unchecked") static Map<String,Object> map(JsonNode raw){return JSON.convertValue(raw,LinkedHashMap.class);}
    static JsonNode canonical(Object raw){return CartFixture.canonical(raw);}
    static Document summary(){return Document.parse(ROOT.path("cases").get(0).get("summary").toString());}
    static Map<String,Object> body(){return map(ROOT.path("cases").get(0).get("input"));}
    static String number(){return "VED-"+String.format(Locale.ROOT,"%06d",Math.floorMod(NOW.getTime(),1_000_000));}
}
