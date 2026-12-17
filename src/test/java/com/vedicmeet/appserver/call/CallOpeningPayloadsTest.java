package com.vedicmeet.appserver.call;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.bson.Document;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import static org.junit.jupiter.api.Assertions.*;

class CallOpeningPayloadsTest {
    private static final ObjectMapper JSON = new ObjectMapper();
    static JsonNode fixture() throws Exception {
        try(InputStream input=CallOpeningPayloadsTest.class.getResourceAsStream("/call-opening-payloads.json")) {
            assertNotNull(input); return JSON.readTree(input);
        }
    }
    static Stream<JsonNode> cases() throws Exception {
        List<JsonNode> result=new ArrayList<>();fixture().path("cases").forEach(result::add);return result.stream();
    }
    @ParameterizedTest @MethodSource("cases")
    void actualPinnedNodePayloadLiteralsMatch(JsonNode test)throws Exception{
        String room="6a"+"0".repeat(21)+"1";long sentAt=fixture().path("sentAt").asLong();
        Document user=Document.parse(test.path("user").toString()),consultant=Document.parse(test.path("consultant").toString());
        String callBy=test.path("callBy").asText(),mode=test.path("mode").asText();boolean pstn=test.path("pstn").asBoolean();
        assertEquals(test.path("expectedUser"),JSON.valueToTree(CallOpeningPayloads.user(room,callBy,mode,pstn,consultant,sentAt)),test.path("label").asText());
        assertEquals(test.path("expectedConsultant"),JSON.valueToTree(CallOpeningPayloads.consultant(room,callBy,mode,pstn,user,sentAt)),test.path("label").asText());
    }
    @Test void fixtureSourceIsExplicitAndComplete()throws Exception{
        assertEquals("735a12d3fe1001453d4e97cc58448fa77a7cd2f1",fixture().path("sourceCommit").asText());
        assertEquals(75,fixture().path("cases").size());
    }
    @Test void audiencePersistsOnlyRoleTransportScopedFingerprints(){
        Document actor=new Document("device",new Document("fcmToken",List.of("test-token-A","","test-token-A","test-token-B"))
                .append("voipToken","test-voip"));
        Document audience=CallOpeningPayloads.audience(actor,"user");
        assertEquals(2,((List<?>)audience.get("fcm")).size());
        assertFalse(audience.toJson().contains("test-token"));assertFalse(audience.toJson().contains("test-voip"));
        assertNotEquals(CallOpeningPayloads.fingerprint("user","fcm","test-token-A"),CallOpeningPayloads.fingerprint("cons","fcm","test-token-A"));
        assertNotEquals(CallOpeningPayloads.fingerprint("user","fcm","test-token-A"),CallOpeningPayloads.fingerprint("user","voip","test-token-A"));
    }
    @Test void missingDeviceOrMalformedTokenContainersProduceNoAudience(){
        assertEquals(new Document("fcm",List.of()),CallOpeningPayloads.audience(new Document(),"user"));
        assertEquals(new Document("fcm",List.of()),CallOpeningPayloads.audience(new Document("device",new Document("fcmToken","not-an-array")),"user"));
    }
    @Test void queuedPayloadMaterializesAtOriginalAdmissionAndNeverAtRetryTime(){
        var proof=AtomicCallOpeningRepositoryTest.proof();
        Document template=CallOpeningPayloads.user(proof.roomId(),"user","chat",false,new Document("accountName","Test Consultant"),10);
        Document first=CallOpeningPayloads.atAdmission(template,proof),retry=CallOpeningPayloads.atAdmission(template,proof);
        assertEquals(1000L,first.get("sentAt"));assertEquals(first,retry);assertEquals(10L,template.get("sentAt"));
        first.remove("sentAt");Document withoutTime=new Document(template);withoutTime.remove("sentAt");assertEquals(withoutTime,first);
    }
    @Test void foreignTemplateCannotBeRenderedForAnotherRoom(){
        var proof=AtomicCallOpeningRepositoryTest.proof();Document template=CallOpeningPayloads.user("OTHER","user","chat",false,new Document(),10);
        assertThrows(CallOpeningPreparationStore.ReviewRequired.class,()->CallOpeningPayloads.atAdmission(template,proof));
    }
}
