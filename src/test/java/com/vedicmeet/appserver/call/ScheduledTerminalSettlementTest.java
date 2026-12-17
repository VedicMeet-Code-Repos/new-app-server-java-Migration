package com.vedicmeet.appserver.call;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.bson.Document;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Calculator+adapter tests; atomic rollback itself belongs to the real datastore profile. */
class ScheduledTerminalSettlementTest {
    CallCompletionStore money;CallCompletionService service;Document row,user,cons;MongoCallTerminalStore.Request request;Date ended=new Date(1_800_000_000_000L);
    @BeforeEach void setup(){
        money=mock(CallCompletionStore.class);service=new CallCompletionService(money,new CallTimeoutSettlementService());
        request=request();row=row();user=new Document("_id","U").append("wallet",20);cons=new Document("_id","C").append("price",new Document("default",20).append("platformShare",60));
        when(money.findUser("U")).thenAnswer(i->user);when(money.findConsultant("C")).thenAnswer(i->cons);
        when(money.evaluateCompletionPolicy(any(),any(),any())).thenReturn(new CallCompletionStore.CompletionPolicy(false,false,null));
        when(money.claimTerminalAndApply(any(),any(),any(),any(),any(),any(),any(),any(),any())).thenReturn(new CallCompletionStore.ApplyResult(true,0,new Document("status","completed")));
    }
    static MongoCallTerminalStore.Request request(){return new MongoCallTerminalStore.Request(CallTerminalPolicy.Kind.MISS,"R","U","C","A","U","C","session",false,null,null);}
    Document row(){return new Document("_id","R").append("user_id","U").append("consultant_id","C").append("status","progress").append("used_for","session")
            .append("session_info",new Document("callOwner","java").append("callAttemptId","A").append("price",10).append("basePrice",20)
                    .append("sessionMeta",new Document("sessionTimeInMinutes",15)))
            .append("timeLap",new Document("startTime",new Date(ended.getTime()-120_000)));}
    CallCompletionService.Result execute(){return service.settleScheduledTerminal(MongoCallTerminalStore.intentId(request),request,row,ended);}
    @Test void settlesOriginalElapsedSessionAsConsultantNotFullCancellationRefund(){
        var result=execute();assertEquals(CallCompletionService.Outcome.COMPLETED,result.outcome());assertEquals(20,result.amounts().baseAmount());
        assertEquals(130,result.amounts().userAmount());assertEquals(12,result.amounts().consultantAmount());assertEquals(8,result.amounts().platformAmount());
        verify(money).evaluateCompletionPolicy("C","cons",row);var proof=ArgumentCaptor.forClass(CallCompletionStore.TerminalCompletion.class);
        verify(money).claimTerminalAndApply(eq("R"),eq("U"),eq("C"),eq(result.amounts()),same(row),same(user),same(cons),any(),proof.capture());
        assertEquals("A",proof.getValue().attemptId());assertEquals(ended,proof.getValue().endedAt());assertEquals(MongoCallTerminalStore.intentId(request),proof.getValue().intentId());
        verify(money,never()).getCallHash(any());verify(money,never()).clearRuntime(any(),any());verify(money,never()).callNextWaitingUser(any(),any(),any());
        verify(money,never()).emitLeaveRooms(any(),any(),any(),any(),anyBoolean());
    }
    @Test void overtimeUsesCurrentDefaultRateAndPreservesExistingOverdraftSemantics(){row.get("timeLap",Document.class).put("startTime",new Date(ended.getTime()-960_000));
        var amounts=execute().amounts();assertEquals(170,amounts.baseAmount());assertEquals(-20,amounts.userAmount());assertEquals(102,amounts.consultantAmount());}
    @Test void missingStartTimeFollowsNodeZeroElapsedBranch(){row.remove("timeLap");var a=execute().amounts();assertEquals(0,a.callDurationSeconds());assertEquals(150,a.userAmount());assertEquals(0,a.baseAmount());}
    @Test void futureStartTimeIsClampedToZeroLikeNode(){row.get("timeLap",Document.class).put("startTime",new Date(ended.getTime()+1000));assertEquals(0,execute().amounts().callDurationSeconds());}
    @Test void noPostCommitEffectsRunWhenMoneyClaimLoses(){when(money.claimTerminalAndApply(any(),any(),any(),any(),any(),any(),any(),any(),any())).thenReturn(new CallCompletionStore.ApplyResult(false,0,null));
        assertEquals(CallCompletionService.Outcome.DUPLICATE,execute().outcome());verify(money,never()).notifyCallEnded(any(),any(),any(),any(),any(),any(),anyDouble());}
    @Test void unprovenFinancialResultIsAnError(){when(money.claimTerminalAndApply(any(),any(),any(),any(),any(),any(),any(),any(),any())).thenReturn(null);assertThrows(IllegalStateException.class,this::execute);}
    @ParameterizedTest @ValueSource(strings={"owner","attempt","status","mode","user","consultant","room"}) void wrongDurableBindingCannotReadOrMoveWallets(String field){
        switch(field){case "owner"->row.get("session_info",Document.class).put("callOwner","node");case "attempt"->row.get("session_info",Document.class).put("callAttemptId","B");
            case "status"->row.put("status","completed");case "mode"->row.put("used_for","private_call");case "user"->row.put("user_id","X");case "consultant"->row.put("consultant_id","X");case "room"->row.put("_id","OTHER");}
        assertThrows(IllegalArgumentException.class,this::execute);verifyNoInteractions(money);
    }
    @Test void wrongIntentIdentityCannotMoveMoney(){assertThrows(IllegalArgumentException.class,()->service.settleScheduledTerminal("CALL_TERMINAL:"+"0".repeat(64),request,row,ended));verifyNoInteractions(money);}
    @ParameterizedTest @ValueSource(strings={"user","consultant","missingUser","missingConsultant"}) void missingOrWrongActorDocumentAbortsBeforeClaim(String target){
        switch(target){case "user"->user.put("_id","X");case "consultant"->cons.put("_id","X");case "missingUser"->user=null;case "missingConsultant"->cons=null;}
        assertThrows(IllegalStateException.class,this::execute);verify(money,never()).claimTerminalAndApply(any(),any(),any(),any(),any(),any(),any(),any(),any());
    }
    @Test void missingPrepaymentEvidenceIsNotSilentlyConvertedToAZeroRefund(){row.get("session_info",Document.class).remove("sessionMeta");assertThrows(IllegalStateException.class,this::execute);verifyNoInteractions(money);}
    @Test void nonfiniteCurrentDefaultCannotBecomeASaturatedLongRoundedWalletValue(){cons.get("price",Document.class).put("default",Double.POSITIVE_INFINITY);assertThrows(IllegalStateException.class,this::execute);
        verify(money,never()).claimTerminalAndApply(any(),any(),any(),any(),any(),any(),any(),any(),any());}
    @Test void evidenceIsDefensivelyCopiedAndNeverPrintsInternalIds(){var proof=new CallCompletionStore.TerminalCompletion(MongoCallTerminalStore.intentId(request),"A",ended);
        proof.endedAt().setTime(0);assertEquals(ended,proof.endedAt());assertEquals("TerminalCompletion[redacted]",proof.toString());}
    @Test void settlementRequiresAnExistingParentMongoTransaction() throws Exception {
        var method=CallCompletionService.class.getMethod("settleScheduledTerminal",String.class,MongoCallTerminalStore.Request.class,Document.class,Date.class);
        assertEquals(Propagation.MANDATORY,method.getAnnotation(Transactional.class).propagation());
    }
    @TestFactory List<DynamicTest> scheduledAdapterMatchesActualPinnedNodeSessionMoneyFixtures()throws Exception{
        JsonNode source;try(var stream=getClass().getResourceAsStream("/settlement-node-735a12d.json")){source=new ObjectMapper().readTree(stream);}
        assertEquals("735a12d3fe1001453d4e97cc58448fa77a7cd2f1",source.path("sourceCommit").asText());List<DynamicTest> tests=new ArrayList<>();
        for(var fixture:source.path("fixtures")){
            var in=fixture.path("input");if(!in.path("isSession").asBoolean() || !"cons".equals(in.path("callEndedBy").asText()) || in.path("callDurationInSeconds").asDouble()<0)continue;
            for(var kind:List.of(CallTerminalPolicy.Kind.MISS,CallTerminalPolicy.Kind.SESSION_CANCEL,CallTerminalPolicy.Kind.SESSION_END))
            tests.add(DynamicTest.dynamicTest("scheduled-terminal-source-"+kind+"/"+fixture.path("name").asText(),()->{
                setup();var info=row.get("session_info",Document.class);info.put("isBoosted",in.path("isBoosted").asBoolean());row.put("offerOnConsultant",in.path("offerOnConsultant").asBoolean());
                if(kind.scheduledEnd())request=new MongoCallTerminalStore.Request(kind,"R","U","C","A",null,"C","session",false,null,null);
                row.get("timeLap",Document.class).put("startTime",new Date(ended.getTime()-in.path("callDurationInSeconds").asLong()*1000));
                var a=execute().amounts();var expected=fixture.path("expected");assertEquals(expected.path("baseAmount").asDouble(),a.baseAmount());assertEquals(expected.path("platformAmount").asDouble(),a.platformAmount());
                assertEquals(expected.path("consultantWallet").asDouble(),a.consultantAmount());assertEquals(expected.path("userWallet").asDouble(),a.userAmount());assertEquals("SESSION",a.sessionType());
            }));
        }assertEquals(90,tests.size());return tests;
    }
}
