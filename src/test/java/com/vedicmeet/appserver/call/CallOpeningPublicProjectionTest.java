package com.vedicmeet.appserver.call;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vedicmeet.appserver.config.JacksonConfig;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.Test;
import org.springframework.http.converter.json.Jackson2ObjectMapperBuilder;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class CallOpeningPublicProjectionTest {
    Document row(){return new Document("_id",new ObjectId("6a0000000000000000000001")).append("at",new Date(1000)).append("nullable",null)
            .append("session_info",new Document("mode","chat").append("opening",new Document("id",CallOpeningPreparationStore.TYPE+":test")
                    .append("policy",CallOpeningPreparationStore.POLICY).append("planDigest","private")));}
    ObjectMapper mapper(){var builder=new Jackson2ObjectMapperBuilder();new JacksonConfig().mongoJsonCustomizer().customize(builder);return builder.build();}
    @Test void httpSerializationDoesNotExposeProofButKeepsNullDatesAndObjectIds()throws Exception{
        Document original=row();String json=mapper().writeValueAsString(Map.of("data",List.of(original)));
        assertFalse(json.contains("opening"));assertFalse(json.contains("private"));
        assertTrue(json.contains("6a0000000000000000000001"));assertTrue(json.contains("1970-01-01T00:00:01.000Z"));assertTrue(json.contains("\"nullable\":null"));
        assertTrue(original.get("session_info",Document.class).containsKey("opening"));
    }
    @Test void socketProjectionPreservesBsonValuesAndDoesNotMutateStoredReceipt(){
        Document original=row();Object safe=CallOpeningPublicProjection.clean(Map.of("rows",List.of(original)));
        Document projected=(Document)((List<?>)((Map<?,?>)safe).get("rows")).get(0);
        assertEquals(original.get("_id"),projected.get("_id"));assertEquals(original.get("at"),projected.get("at"));
        assertFalse(((Map<?,?>)projected.get("session_info")).containsKey("opening"));assertTrue(original.get("session_info",Document.class).containsKey("opening"));
    }
    @Test void unrelatedBusinessOpeningFieldsAndNullValuesAreNotHidden(){
        Document original=row();original.get("session_info",Document.class).get("opening",Document.class).put("policy","business-opening");
        assertEquals(original,CallOpeningPublicProjection.clean(original));assertNull(CallOpeningPublicProjection.clean(null));
    }
    @Test void standaloneSessionInfoAndNestedSocketListsCannotExposePrivateMarker()throws Exception{
        Document info=row().get("session_info",Document.class);
        assertEquals("{\"mode\":\"chat\"}",mapper().writeValueAsString(info));
        Object safe=CallOpeningPublicProjection.clean(List.of(Map.of("data",info)));
        assertFalse(safe.toString().contains("opening"));assertTrue(info.containsKey("opening"));
    }
    @Test void joinFenceIsPrivateWithoutRemovingBusinessFields(){
        Document info=new Document("callOwner","java").append("callAttemptId","A").append("joinDispatchRevision",4L).append("price",10);
        assertFalse(mapper().valueToTree(info).has("joinDispatchRevision"));assertEquals(4L,info.get("joinDispatchRevision"));
        assertEquals(10,mapper().valueToTree(info).get("price").asInt());
    }
}
