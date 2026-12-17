package com.vedicmeet.appserver.call;

import org.bson.Document;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.mockito.ArgumentCaptor;
import java.util.Date;
import java.util.List;
import java.util.stream.Stream;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

/** Evidence/command contracts; actual Lua and replica-set transactions need datastore-it. */
class CallAcceptanceEvidenceTest {
    static Document payload() { return new Document(CallAcceptanceRecoveryTest.job().payload()); }
    static Document current(Document payload) { return new Document("type",CallAcceptanceEvidence.TYPE).append("payload",payload); }

    static Stream<String> badWork() { return Stream.of("missing-policy","old-policy","wrong-room","missing-room","missing-attempt",
            "blank-attempt","missing-user","missing-consultant","same-parties","wrong-second","missing-start","string-start","zero-start","wrong-type"); }

    @ParameterizedTest @MethodSource("badWork")
    void invalidPersistedWorkCannotAuthorizeRepair(String problem) {
        Document p=payload(), c=current(p);
        switch(problem) {
            case "missing-policy" -> p.remove("policy");
            case "old-policy" -> p.put("policy","old");
            case "wrong-room" -> p.put("roomId","OTHER");
            case "missing-room" -> p.remove("roomId");
            case "missing-attempt" -> p.remove("attemptId");
            case "blank-attempt" -> p.put("attemptId"," ");
            case "missing-user" -> p.remove("userId");
            case "missing-consultant" -> p.remove("consultantId");
            case "same-parties" -> p.put("consultantId","U");
            case "wrong-second" -> p.put("secondAcceptedBy","X");
            case "missing-start" -> p.remove("startTime");
            case "string-start" -> p.put("startTime","2026-01-01");
            case "zero-start" -> p.put("startTime",new Date(0));
            case "wrong-type" -> c.put("type","CALL_INITIATE");
            default -> fail("unknown test");
        }
        assertThrows(CallAcceptanceEvidence.ReviewRequired.class,
                ()->CallAcceptanceEvidence.payload(CallAcceptanceRecoveryTest.job(),c));
    }

    @ParameterizedTest @ValueSource(strings={"acceptanceRecoveryPolicy","acceptanceRecoveryId","acceptanceAttemptId","acceptanceSecondBy","start"})
    void incompleteOriginalMongoReceiptIsReviewRequired(String field) {
        Document row=CallAcceptanceRecoveryTest.row();
        if(field.equals("start")) row.get("timeLap",Document.class).remove("startTime");
        else row.get("session_info",Document.class).remove(field);
        assertThrows(CallAcceptanceEvidence.ReviewRequired.class,
                ()->CallAcceptanceEvidence.originalProgress(row,payload(),CallAcceptanceRecoveryTest.job().id()));
    }

    @ParameterizedTest @ValueSource(strings={"completed","canceled","missed","initiated","wrong-room","node-owner","new-attempt","new-user","new-consultant","rejoin","terminal-pending"})
    void laterOrForeignCallIsNeverRepaired(String change) {
        Document row=CallAcceptanceRecoveryTest.row(), info=row.get("session_info",Document.class);
        switch(change) {
            case "wrong-room" -> row.put("_id","OTHER");
            case "node-owner" -> info.put("callOwner","node");
            case "new-attempt" -> info.put("callAttemptId","B");
            case "new-user" -> row.put("user_id","OTHER");
            case "new-consultant" -> row.put("consultant_id","OTHER");
            case "rejoin" -> info.put("scheduledRejoin",new Document());
            case "terminal-pending" -> info.put("terminalEffectsPending",true);
            default -> row.put("status",change);
        }
        assertFalse(CallAcceptanceEvidence.originalProgress(row,payload(),CallAcceptanceRecoveryTest.job().id()));
    }

    @Test void originalReceiptMatchesAndDoesNotMutatePayload() {
        Document p=payload();
        assertTrue(CallAcceptanceEvidence.originalProgress(CallAcceptanceRecoveryTest.row(),p,CallAcceptanceRecoveryTest.job().id()));
        assertEquals(p,CallAcceptanceEvidence.payload(CallAcceptanceRecoveryTest.job(),current(p)));
    }

    @Test void differentAttemptHasDifferentRetirementMarker() {
        assertNotEquals(CallAcceptanceEvidence.retirementKey("R","A"),CallAcceptanceEvidence.retirementKey("R","B"));
    }

    @Test @SuppressWarnings("unchecked") void restoreChecksRetirementBeforeAnyHashOrLeaseWrite() {
        StringRedisTemplate redis=mock(StringRedisTemplate.class);
        new AtomicCallAcceptanceRepository(redis).restoreProgress("R","U","C","C","A",new Date(1));
        ArgumentCaptor<DefaultRedisScript> lua=ArgumentCaptor.forClass(DefaultRedisScript.class);
        verify(redis).execute(lua.capture(),eq(List.of("R","lock:consultant-call:C",CallAcceptanceEvidence.retirementKey("R","A"))),
                eq("A"),eq("U"),eq("C"),eq("C"),eq("1"));
        String source=lua.getValue().getScriptAsString();
        assertTrue(source.indexOf("EXISTS',KEYS[3]")<source.indexOf("redis.call('SET'"));
        assertTrue(source.indexOf("EXISTS',KEYS[3]")<source.indexOf("redis.call('HSET'"));
        // This checks the command contract, not that Redis has executed the Lua.
        verify(redis,never()).delete(anyString());
    }
}
