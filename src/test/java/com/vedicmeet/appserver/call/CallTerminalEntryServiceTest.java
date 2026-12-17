package com.vedicmeet.appserver.call;

import org.bson.Document;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import java.util.Date;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class CallTerminalEntryServiceTest {
    final MongoCallTerminalStore store=mock(MongoCallTerminalStore.class);
    final CallTerminalCoordinator coordinator=mock(CallTerminalCoordinator.class);
    final JavaCallTimerService timers=mock(JavaCallTimerService.class);
    final CallTerminalEntryService entry=new CallTerminalEntryService(store,coordinator,timers);
    Document row;String receiptState="COMMITTED",outcome;
    @BeforeEach void setup(){row=new Document("_id","R").append("user_id","U").append("consultant_id","C").append("used_for","private_call").append("status","initiated")
            .append("session_info",new Document("callOwner","java").append("callAttemptId","A").append("callModeCourier","exotel")
                    .append("exotelSubmissionAttempt","A").append("exotelCallSid","SID"));
        when(store.waitlist("R")).thenAnswer(i->row);when(timers.canExecute(any())).thenReturn(true);
        when(coordinator.submit(any())).thenAnswer(i->{var r=i.getArgument(0,MongoCallTerminalStore.Request.class);
            return MongoCallTerminalStoreTest.toIntent(r).append("state",receiptState).append("result",new Document("outcome",outcome==null?r.kind()==CallTerminalPolicy.Kind.CANCEL?"CANCELLED":"MISSED_BOTH":outcome));});}
    static JavaCallTimerService.ClaimedTimer timer(){return new JavaCallTimerService.ClaimedTimer("CALL_MISSED:R",JavaCallTimerService.Type.CALL_MISSED,"R","U","C","call",2,"G","T","A",new Date(1));}
    MongoCallTerminalStore.Request request(){var captor=ArgumentCaptor.forClass(MongoCallTerminalStore.Request.class);verify(coordinator).submit(captor.capture());return captor.getValue();}
    @Test void existingClientContractResolvesOnlyTheOtherStoredActorAndCapturesCurrentAttempt(){
        assertEquals(CallTerminalEntryService.State.COMMITTED,entry.cancelCurrent("R","U",null).state());var r=request();
        assertEquals("U",r.userId());assertEquals("C",r.consultantId());assertEquals("A",r.attemptId());assertEquals("U",r.requestedUser());assertNull(r.requestedConsultant());assertFalse(r.beforeAcceptOnly());verifyNoInteractions(timers);}
    @Test void scheduledClientCancellationKeepsTheApprovedRefundPlan(){row.put("used_for","session");entry.cancelCurrent("R","U",null);assertEquals("session",request().callType());}
    @Test void pendingPushIsBoundToItsOriginalAttemptAndMustStillBeUnaccepted(){entry.cancelPendingAttempt("R",null,"C","A");var r=request();assertTrue(r.beforeAcceptOnly());assertEquals("A",r.attemptId());assertNull(r.providerSid());}
    @ParameterizedTest @ValueSource(strings={"node","missing-owner","missing-row","wrong-room"})
    void foreignOrMissingRoomCannotSeedAJavaIntent(String kind){if("missing-row".equals(kind))row=null;else if("wrong-room".equals(kind))row.put("_id","other");
        else row.get("session_info",Document.class).put("callOwner","missing-owner".equals(kind)?null:"node");
        assertEquals(CallTerminalEntryService.State.IGNORED,entry.cancelCurrent("R","U",null).state());verifyNoInteractions(coordinator,timers);}
    @ParameterizedTest @ValueSource(strings={"user","consultant","both"}) void authenticatedActorCannotTargetSomeoneElsesCall(String actor){
        assertThrows(IllegalArgumentException.class,()->entry.cancelCurrent("R","consultant".equals(actor)?null:"outsider","user".equals(actor)?null:"outsider"));verifyNoInteractions(coordinator);}
    @Test void malformedClientRequestFailsBeforeAnyStoreRead(){assertThrows(IllegalArgumentException.class,()->entry.cancelCurrent("R",null,null));
        assertThrows(IllegalArgumentException.class,()->entry.cancelCurrent("bad room","U",null));verifyNoInteractions(store,coordinator,timers);}
    @Test void pendingRecordCannotRetargetAReplacementAttempt(){assertEquals(CallTerminalEntryService.State.IGNORED,entry.cancelPendingAttempt("R","U",null,"old-A").state());verifyNoInteractions(coordinator);}
    @Test void corruptJavaBindingCannotBeInferredOrSilentlyDowngraded(){row.get("session_info",Document.class).remove("callAttemptId");
        assertThrows(IllegalArgumentException.class,()->entry.cancelCurrent("R","U",null));verifyNoInteractions(coordinator);}
    @Test void timerCarriesOriginalGenerationAndNeverPersistsTheWorkerLeaseAsIntentIdentity(){
        entry.missedTimer(timer());var r=request();assertEquals(CallTerminalPolicy.Kind.MISS,r.kind());assertEquals("A",r.attemptId());assertFalse(r.beforeAcceptOnly());
        assertEquals(new Document("id","CALL_MISSED:R").append("generation","G"),r.timerProof());assertFalse(r.timerProof().containsKey("claimToken"));verify(timers).canExecute(timer());}
    @Test void timerWhichWasDeferredOrRetiredMustNotBeAcknowledged(){when(timers.canExecute(any())).thenReturn(false);
        assertEquals(CallTerminalEntryService.State.NOT_EXECUTABLE,entry.missedTimer(timer()).state());verifyNoInteractions(store,coordinator);}
    @Test void timerReplacementBetweenLeaseCheckAndSnapshotCannotCreateAnIntent(){row.get("session_info",Document.class).put("callAttemptId","B");
        assertEquals(CallTerminalEntryService.State.NOT_EXECUTABLE,entry.missedTimer(timer()).state());verifyNoInteractions(coordinator);verify(timers).retire(timer(),"TERMINAL_BINDING_CHANGED");}
    @ParameterizedTest @ValueSource(strings={"id","type","generation","claim","attempt","deadline","user","callType"})
    void malformedTimerCannotReachAClockOrStateWrite(String kind){var t=timer();var invalid=new JavaCallTimerService.ClaimedTimer("id".equals(kind)?"CALL_MISSED:other":t.id(),
            "type".equals(kind)?JavaCallTimerService.Type.CALL_TIMEOUT:t.type(),t.roomId(),"user".equals(kind)?null:t.userId(),t.consultantId(),"callType".equals(kind)?"unsupported":t.callType(),2,
            "generation".equals(kind)?null:t.generation(),"claim".equals(kind)?null:t.claimToken(),"attempt".equals(kind)?null:t.attemptId(),"deadline".equals(kind)?null:t.dueAt());
        assertThrows(IllegalArgumentException.class,()->entry.missedTimer(invalid));verifyNoInteractions(store,coordinator,timers);}
    @Test void providerMissIsBeforeAcceptOnlyAndBindsBothActorsAttemptAndSid(){entry.missedProvider("R","U","C","A","SID");var r=request();
        assertEquals(CallTerminalPolicy.Kind.MISS,r.kind());assertTrue(r.beforeAcceptOnly());assertEquals("SID",r.providerSid());assertEquals("A",r.attemptId());assertEquals("U",r.requestedUser());assertEquals("C",r.requestedConsultant());}
    @Test void providerDeclinePreservesWhichPartyCancelled(){entry.cancelProvider("R","U","C","A","SID",null,"C");var r=request();
        assertEquals(CallTerminalPolicy.Kind.CANCEL,r.kind());assertTrue(r.beforeAcceptOnly());assertNull(r.requestedUser());assertEquals("C",r.requestedConsultant());}
    @ParameterizedTest @ValueSource(strings={"sid","submission","attempt","courier","user","consultant"})
    void providerSnapshotCannotAdoptNewerOrForeignAuthority(String kind){Document info=row.get("session_info",Document.class);
        switch(kind){case "sid"->info.put("exotelCallSid","old-SID");case "submission"->info.put("exotelSubmissionAttempt","B");case "attempt"->info.put("callAttemptId","B");
            case "courier"->info.put("callModeCourier","livekit");case "user"->row.put("user_id","other-U");case "consultant"->row.put("consultant_id","other-C");}
        assertEquals(CallTerminalEntryService.State.IGNORED,entry.missedProvider("R","U","C","A","SID").state());verifyNoInteractions(coordinator);}
    @ParameterizedTest @ValueSource(strings={"PENDING","COMMITTING","unknown"}) void unknownCommitCannotBeAcknowledged(String state){receiptState=state;
        assertThrows(IllegalStateException.class,()->entry.cancelCurrent("R","U",null));}
    @Test void knownRejectionIsANoOpNotARetryOfMoney(){receiptState="REJECTED";assertEquals(CallTerminalEntryService.State.IGNORED,entry.cancelCurrent("R","U",null).state());}
    @ParameterizedTest @ValueSource(strings={"_id","owner","kind","roomId","userId","consultantId","attemptId","callType","beforeAcceptOnly","providerSid","timerProof"})
    void aDifferentDurableReceiptCannotProveCompletion(String field){doAnswer(i->MongoCallTerminalStoreTest.toIntent(i.getArgument(0)).append("state","COMMITTED")
            .append("result",new Document("outcome","CANCELLED")).append(field,"foreign")).when(coordinator).submit(any());assertThrows(IllegalStateException.class,()->entry.cancelCurrent("R","U",null));}
    @Test void missingOutcomeIsNotSuccess(){doAnswer(i->MongoCallTerminalStoreTest.toIntent(i.getArgument(0)).append("state","COMMITTED")).when(coordinator).submit(any());
        assertThrows(IllegalStateException.class,()->entry.cancelCurrent("R","U",null));}
    @Test void wrongTerminalKindCannotBecomeSuccess(){outcome="USER_MISSED";assertThrows(IllegalStateException.class,()->entry.cancelCurrent("R","U",null));}
    @Test void ownershipLostAtAtomicPrepareIsANoOp(){doReturn(null).when(coordinator).submit(any());assertEquals(CallTerminalEntryService.State.IGNORED,entry.cancelCurrent("R","U",null).state());}
    @Test void unknownCommitOrRedisFailureIsNotSwallowed(){doThrow(new IllegalStateException("injected unknown commit")).when(coordinator).submit(any());
        assertThrows(IllegalStateException.class,()->entry.cancelCurrent("R","U",null));}

    Document scheduled(){row.put("used_for","session");row.put("status","progress");outcome="SESSION_ENDED";
        return new Document(row).append("session_info",new Document(row.get("session_info",Document.class)));}
    @ParameterizedTest @ValueSource(booleans={true,false}) void scheduledEndBindsTheAuthenticatedSnapshotAndPreservesOrigin(boolean cancel){
        var snapshot=scheduled();assertEquals(CallTerminalEntryService.State.COMMITTED,entry.endScheduled(snapshot,"C",cancel).state());var r=request();
        assertEquals(cancel?CallTerminalPolicy.Kind.SESSION_CANCEL:CallTerminalPolicy.Kind.SESSION_END,r.kind());assertEquals("A",r.attemptId());assertEquals("session",r.callType());
        assertNull(r.requestedUser());assertEquals("C",r.requestedConsultant());assertFalse(r.beforeAcceptOnly());assertNull(r.providerSid());assertNull(r.timerProof());verifyNoInteractions(timers);}
    @ParameterizedTest @ValueSource(strings={"owner","attempt","user","consultant","status","used_for"}) void originalScheduledSnapshotCannotRetargetNewAuthority(String field){
        var snapshot=scheduled();switch(field){case "owner"->row.get("session_info",Document.class).put("callOwner","node");case "attempt"->row.get("session_info",Document.class).put("callAttemptId","B");
            case "user"->row.put("user_id","X");case "consultant"->row.put("consultant_id","X");case "status"->row.put("status","completed");case "used_for"->row.put("used_for","private_call");}
        assertEquals(CallTerminalEntryService.State.IGNORED,entry.endScheduled(snapshot,"C",true).state());verifyNoInteractions(coordinator,timers);}
    @Test void scheduledSnapshotStillRequiresTheAuthenticatedConsultant(){var snapshot=scheduled();assertThrows(IllegalArgumentException.class,()->entry.endScheduled(snapshot,"U",true));verifyNoInteractions(store,coordinator,timers);}
    @ParameterizedTest @ValueSource(strings={"PENDING","COMMITTING"}) void scheduledUnknownCommitNeverReturnsCompletion(String state){receiptState=state;var snapshot=scheduled();assertThrows(IllegalStateException.class,()->entry.endScheduled(snapshot,"C",false));}
    @Test void cancellationReceiptCannotProveAScheduledSettlement(){var snapshot=scheduled();outcome="CANCELLED";assertThrows(IllegalStateException.class,()->entry.endScheduled(snapshot,"C",true));}
}
