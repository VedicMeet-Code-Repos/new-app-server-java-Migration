package com.vedicmeet.appserver.session;
import com.fasterxml.jackson.databind.*;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import java.util.*;
import java.util.stream.Stream;
import static org.junit.jupiter.api.Assertions.*;

/** Only token normalization outcome parity; NOT an entire Node booking or native DB comparison. */
class BookingFcmNodeContractTest {
    static final ObjectMapper JSON=new ObjectMapper();static final JsonNode ROOT=load();
    static JsonNode load(){try(var in=BookingFcmNodeContractTest.class.getResourceAsStream("/booking-fcm-node-735a12d.json")){return JSON.readTree(in);}catch(Exception invalid){throw new ExceptionInInitializerError(invalid);}}
    static Stream<JsonNode> cases(){List<JsonNode> rows=new ArrayList<>();ROOT.path("cases").forEach(rows::add);return rows.stream();}
    @ParameterizedTest(name="{index} Node booking FCM outcome") @MethodSource("cases")
    void storedTokensMatchActualNodeNormalizationWithoutTurningNumbersIntoPushTokens(JsonNode c){try(var r=new BookingCommitFixture.Rig()){
        r.user().put("device",new Document("fcmToken",JSON.convertValue(c.get("stored"),Object.class)));Map<String,Object> request=new HashMap<>(r.request());request.put("fcmToken",JSON.convertValue(c.get("incoming"),Object.class));
        r.service.book(r.user(),request);assertEquals(c.get("expectedTokens"),JSON.valueToTree(r.user().get("device",Document.class).get("fcmToken")),c.path("name").asText());assertEquals(1,r.rows(Collections.WAITLISTS).size());
    }}
}
