package com.vedicmeet.appserver.call;

import org.bson.Document;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import java.util.Date;
import static org.junit.jupiter.api.Assertions.*;

class PostCallEvidenceTest {
    @ParameterizedTest @ValueSource(strings={"policyVersion","userId","consultantId","waitlistId","attemptId","receiptId","receiptKind","threadId","callEndedBy","usedFor","bookType","sessionType","couponType","callDurationSeconds","actualUserDeduction","sessionTiming","amounts","postCallId"})
    void changingAnyConsumedSnapshotFieldCannotReuseTheEndorsedId(String field){
        Document p=PostCallTestFixtures.payload();var job=PostCallTestFixtures.job(p);p.put(field,field.equals("callDurationSeconds")||field.equals("actualUserDeduction")?999.0:"tampered");
        assertThrows(PostCallEvidence.ReviewRequired.class,()->PostCallEvidence.payload(job));
    }
    @Test void bsonRoundTripAndDifferentKeyOrderDoNotChangeTheIdentity(){
        Document p=PostCallTestFixtures.payload(),copy=new Document();var keys=new java.util.ArrayList<>(p.keySet());java.util.Collections.reverse(keys);for(String key:keys)copy.put(key,p.get(key));
        assertEquals(p.get("postCallId"),PostCallEvidence.id(Document.parse(copy.toJson())));
    }
    @Test void canonicalDatesAreDefensiveCopies(){Document p=PostCallTestFixtures.payload();Document copy=PostCallEvidence.canonical(p);
        p.get("sessionTiming",Document.class).getDate("endTime").setTime(0);assertNotEquals(new Date(0),copy.get("sessionTiming",Document.class).getDate("endTime"));}
    @ParameterizedTest @ValueSource(strings={"NaN","Infinity","-1"})
    void invalidDurationsAreRejectedBeforeWalletWork(String value){Document p=PostCallTestFixtures.payload();p.put("callDurationSeconds",Double.valueOf(value));assertThrows(PostCallEvidence.ReviewRequired.class,()->PostCallEvidence.id(p));}
    @Test void legacyRoomOnlyJobsAreNotSilentlyUpgradedIntoMoneyAuthority(){var job=new CallIntegrationOutboxService.ClaimedJob("CALL_POST:R","CALL_POST_PROCESSING",new Document(),1,java.util.List.of(),new Document("claimToken","T"));
        assertThrows(PostCallEvidence.ReviewRequired.class,()->PostCallEvidence.payload(job));}
    @Test void terminalAndOrdinaryReceiptsProduceSeparateImmutableJobs(){assertNotEquals(PostCallEvidence.id(PostCallTestFixtures.payload()),PostCallEvidence.id(PostCallTestFixtures.payload("TERMINAL")));}
}
