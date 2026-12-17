package com.vedicmeet.appserver.ecommerce;

import com.fasterxml.jackson.databind.*;
import org.bson.Document;
import org.bson.types.ObjectId;
import java.time.*;
import java.util.*;
import java.util.stream.Stream;

final class CatalogFixture {
    static final ObjectMapper JSON=new ObjectMapper();static final JsonNode ROOT=load();static final Date NOW=Date.from(Instant.parse(ROOT.get("time").asText()));static final Clock CLOCK=Clock.fixed(NOW.toInstant(),ZoneOffset.UTC);static final String MEDIA=ROOT.get("media").asText();
    static JsonNode load(){try(var in=CatalogFixture.class.getResourceAsStream("/ecommerce-catalog-node-735a12d.json")){return JSON.readTree(in);}catch(Exception e){throw new ExceptionInInitializerError(e);}}
    static Stream<JsonNode> cases(String key){List<JsonNode> cases=new ArrayList<>();ROOT.get(key).forEach(cases::add);return cases.stream();}
    static Document doc(JsonNode raw){return raw==null||raw.isNull()?null:Document.parse(raw.toString());}
    @SuppressWarnings("unchecked") static Map<String,Object> map(JsonNode raw){return raw==null||raw.isNull()?Map.of():JSON.convertValue(raw,LinkedHashMap.class);}
    static List<Document> rows(JsonNode raw){List<Document> rows=new ArrayList<>();if(raw!=null&&raw.isArray())raw.forEach(r->rows.add(doc(r)));return rows;}
    static Map<ObjectId,Document> references(JsonNode raw){Map<ObjectId,Document> refs=new HashMap<>();for(Document d:rows(raw)){ObjectId id=EcommerceValues.id(d.get("_id"));Document selected=new Document("_id",id);for(String f:List.of("title","slug"))if(d.containsKey(f))selected.put(f,d.get(f));refs.put(id,selected);}return refs;}
    static JsonNode canonical(Object value)throws Exception{return JSON.readTree(JSON.writeValueAsString(value));}
}
