package com.vedicmeet.appserver.consultation;

import org.bson.Document;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import java.nio.file.Path;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

/** Pure guard tests: no Mongo client, process, Docker, provider or filesystem mutation. */
class OwnedMongoTestInstanceTest {
    final Path home=Path.of(Objects.requireNonNull(System.getenv("USERPROFILE"))).toAbsolutePath().normalize();
    final String nonce="a".repeat(32);
    final Path folder=home.resolve("vedicmeet-build/runs/qa-native-test/native-mongo-"+nonce),control=folder.resolve("control.json");
    Document valid(){return new Document("version",1).append("nonce",nonce).append("pid",1234).append("startMillis",1L)
        .append("exe",home.resolve("vedicmeet-build/tools/mongodb-8.0.38/bin/mongod.exe").toString()).append("exeSha256",OwnedMongoTestInstance.EXE_HASH)
        .append("port",54321).append("dbPath",folder.resolve("db").toString()).append("replicaSet","vmqa"+nonce);}
    @Test void validOwnedDescriptorAndExactSelectionValidateWithoutOpeningAnything(){
        var c=OwnedMongoTestInstance.validate(valid(),control,home);assertEquals(54321,c.port());assertEquals(folder.resolve("db"),c.data());
        assertEquals(324,OwnedMongoTestInstance.METHODS.size());
        for(String method:OwnedMongoTestInstance.METHODS)assertEquals(Set.of(method),OwnedMongoTestInstance.selection("ConsultationDatastoreTest#"+method));
    }
    @Test void everyAllowedNameIsAnExistingNativeBusinessTestNotALifecycleHook() {
        var tests=new HashSet<String>();
        for(var method:ConsultationDatastoreTest.class.getDeclaredMethods())if(method.isAnnotationPresent(Test.class))tests.add(method.getName());
        assertTrue(tests.containsAll(OwnedMongoTestInstance.METHODS));
        assertFalse(OwnedMongoTestInstance.METHODS.contains("newDatabase"));
        assertFalse(OwnedMongoTestInstance.METHODS.contains("dropOnlyThisTestsDatabase"));
    }
    @Test void entrySelectionIncludesWireProofButStillExcludesTheActualRedisOpeningScenario(){
        assertTrue(OwnedMongoTestInstance.METHODS.contains("bookingWireNativeClientFinishesBeforeRealMongoPublicationCommits"));
        assertTrue(OwnedMongoTestInstance.METHODS.contains("bookingWireNativePublicationFailureKeepsSentBodyAndRollsBackAuthority"));
        assertFalse(OwnedMongoTestInstance.METHODS.contains("scheduledModeOpensThroughNativeAdmissionWithoutChangingStoredMediaOrWallet"));
    }
    @Test void reviewedNativePartitionKeepsEveryRedisDependentCaseExplicitlyUnselected(){
        var all=new HashSet<String>();
        for(var method:ConsultationDatastoreTest.class.getDeclaredMethods())if(method.isAnnotationPresent(Test.class))all.add(method.getName());
        var excluded=Set.of(
            "expiredTimerWithOldWorkerTokenCannotDebitWallet",
            "timerExecutionWriteRollsBackTogetherWithMoneyWhenLedgerFails",
            "simultaneousParticipantAcceptsHaveExactlyOneFirstAndOneSecondClaim",
            "outsiderAndNodeOwnedCallsCannotBeAccepted",
            "redisClockRejectsLateArmAndStopAndDoesNotDoubleApplySameExtensionRevision",
            "acceptanceReturnsAtomicEvidenceAndOldRollbackCannotUndoNewAttempt",
            "acceptanceOutboxInsertionFailureRollsBackProgressAndItsStartCheckpoint",
            "acceptanceCommitsExactlyOneOriginalStartAndRecoveryJob",
            "completionCleanupRetiresOnlyItsOriginalAttemptEvenAfterHashDeletion",
            "scheduledTerminalFinalizationAndHashDeletionCannotBeUndoneByAcceptanceRepair",
            "alreadyMissingRuntimeStillRecordsRetirementBeforeSuccessfulCleanup",
            "wrongCompletionProofCannotDeleteOrRetireAReplacementAttempt",
            "cleanupAndPausedAcceptanceRepairSerializeWithoutResurrectingTheClosedHash",
            "staleAcknowledgementCannotCompleteRescheduledTimerOrClearItsRedisClock",
            "duplicateScheduledUserCancellationRefundsOneTimeWithBsonObjectIdLedger",
            "duplicateConsultantCancellationFlagsExactlyOnce",
            "runtimeCancellationFacadeAndCoordinatorCommitOneScheduledRefundAcrossRetries",
            "realMissedTimerWorkerReachesTheAtomicTerminalAndCannotFlagTwice",
            "carrierCannotIgnoreOrReverseAnAlreadyCommittedScheduledCancellationRefund",
            "staleCarrierSnapshotCannotCrossARefundCommittedAfterItsPreRead",
            "refundLedgerFailureRollsBackStateIntentAndWalletWhileKeepingDurableRetryWork",
            "requiredTerminalDeliveryInsertFailureRollsBackRefundAndStatus",
            "acceptedCallCannotBeReservedAsMissedAndTerminalReservationBlocksAcceptAndRollback",
            "terminalReplayCannotUndoCarrierHealingOrClearReplacementLease",
            "realScheduledRejoinReplaysExtendOnceAndWatchdogRepairsAcceptanceWithoutResettingStart",
            "requiredRejoinOutboxFailureRollsBackFlagPendingRecordAndTimerReservations",
            "scheduledConsultantEndEntrySettlesOnceKeepsStartAndDoesNotApplyAMissedPenalty",
            "scheduledConsultantCancelAndEndSerializeAgainstEachOtherWithoutChangingTheBillingStart",
            "requiredScheduledEndDeliveryFailureRollsBackStatusWalletsAndBothLedgers",
            "scheduledMissSettlesPrepaidSessionOnceAndOnlyFlagsAfterDurableContinuationStage",
            "scheduledLedgerFailureRollsBackWalletsProgressBusyTimeAndFixedSessionStatus",
            "requiredScheduledRuntimeOutboxFailureRollsBackTheWholeFinancialSettlement",
            "deferredPenaltyNotificationFailureKeepsFinancialReceiptButRollsBackPenaltyAndUnblock",
            "consultantTerminalClosesAvailabilityInsightsAndNotificationHistoryOnceInTheSameTransaction",
            "requiredNotificationFailureRollsBackFlagHistoryAndAvailabilityClosure",
            "staleDeliveryLeaseCannotUnblockRetryAfterAnotherWorkerClaimsIt",
            "missedReservationAndTwoPartyAcceptanceCannotBothWinTheirRedisTransition",
            "activeRingClockPreventsPrematureMissedReservationWithoutBlockingValidAcceptance",
            "settledSessionHashDeleteRequiresSameCommittedAttemptAndIsReplaySafe",
            "delayedCompletionRuntimeCleanupCannotDeleteAnotherAttemptOrItsLease",
            "openingPreparationCommitsOneOriginalReceiptAndHeldWorkButDoesNotRing",
            "openingAdmissionPinsOneOriginalTimestampAcrossWorkerReplay",
            "retiredOpeningCannotBeRecreatedAfterCompletionCleanup",
            "unknownSameRoomLeaseOrForeignHashCannotBeAdoptedByOpening",
            "expiredOrFutureAdmissionCannotResetTheRuntimeLifetime",
            "openingClockReplayAndRedisKeyRepairNeverExtendOriginalDeadline",
            "openingPredecessorCleanupRequiresExactRetiredMissedAttemptAndCannotDeleteNewHash",
            "rechargeReceiptFailureRollsBackWalletLedgerAndDurationWithoutRedisMutation",
            "rechargeCommitsBaseDurationOnceAndBonusOnlyToWalletThenSynchronizesAbsoluteClock",
            "rechargeRedisSuccessBeforeCheckpointReplaysWithoutAddingTime",
            "rechargeNaturalKeyExpiryRecoversOnlyOriginalDeadlineNotAnotherDuration",
            "rechargeCannotRestoreRetiredOrTerminalAttempt",
            "acceptedScheduledRejoinCanExtendButChangedRejoinCannotReusePlan",
            "missingRuntimeCannotBeMistakenForACompletedRecharge",
            "rechargeCannotShortenAnUnknownNewerClockOrRepairPersistentKey",
            "newerRechargeSequenceWinsAndDelayedOlderPlanCannotAddOrShortenTime",
            "concurrentCreditsAccumulateWithRealTransactionConflictsAndNoLostDuration",
            "disabledRechargeFeatureCannotCommitJavaCallCreditWithoutExtension",
            "pendingRechargeInvalidatesAnActualOldTimeoutLeaseBeforeAnyRedisRead",
            "webhookProducerStagesSameRechargeInItsFinancialTransaction",
            "staleSettlementQuoteCannotCompleteAfterRechargeAndDoesNotLoseMoney",
            "clockPlanAlreadyExpiredCannotResurrectAClock",
            "actualRedisRenewalChecksTokenAndCannotExtendSuccessor",
            "actualRedisMissingAndPersistentKeysCannotBecomeRenewedLeases",
            "actualRedisLeaseLosesAdmissionAfterReplacementWithoutDeletingIt",
            "actualRedisExpiredLeaseCannotBeRecreatedByOldSweep",
            "scheduledModeOpensThroughNativeAdmissionWithoutChangingStoredMediaOrWallet");
        assertEquals(391,all.size());assertEquals(67,excluded.size());
        assertTrue(Collections.disjoint(OwnedMongoTestInstance.METHODS,excluded));
        var partition=new HashSet<>(OwnedMongoTestInstance.METHODS);partition.addAll(excluded);
        assertEquals(all,partition,"Every native method must remain reviewed or explicitly excluded");
    }
    @ParameterizedTest @ValueSource(strings={"*","ConsultationDatastoreTest","ConsultationDatastoreTest#*","OtherTest#foo","ConsultationDatastoreTest#","ConsultationDatastoreTest#cancelWaitlist"})
    void broadOrUnreviewedSelectionsFailBeforeAnyClient(String selection){assertThrows(IllegalArgumentException.class,()->OwnedMongoTestInstance.selection(selection));}
    @Test void duplicateAndTrailingEmptySelectionsAreRejected(){
        String method=OwnedMongoTestInstance.METHODS.iterator().next();
        assertThrows(IllegalArgumentException.class,()->OwnedMongoTestInstance.selection("ConsultationDatastoreTest#"+method+"+"+method));
        assertThrows(IllegalArgumentException.class,()->OwnedMongoTestInstance.selection("ConsultationDatastoreTest#"+method+"+"));
        assertThrows(IllegalArgumentException.class,()->OwnedMongoTestInstance.selection(null));
    }
    @ParameterizedTest @ValueSource(strings={"pid","startMillis","port"})
    void NumericControlsCannotBeStrings(String field){var d=valid();d.put(field,"1234");assertThrows(IllegalArgumentException.class,()->OwnedMongoTestInstance.validate(d,control,home));}
    @Test void everyDescriptorFieldIsRequiredAndUnexpectedUriIsRejected(){
        for(String key:valid().keySet()){var d=valid();d.remove(key);assertThrows(IllegalArgumentException.class,()->OwnedMongoTestInstance.validate(d,control,home),key);}
        var d=valid().append("uri","mongodb://example.invalid");assertThrows(IllegalArgumentException.class,()->OwnedMongoTestInstance.validate(d,control,home));
    }
    @Test void invalidProcessPortsAndSchemaCannotValidate(){
        for(var value:List.of(0,-1)){var d=valid();d.put("pid",value);assertThrows(IllegalArgumentException.class,()->OwnedMongoTestInstance.validate(d,control,home));}
        for(var value:List.of(1,1023,65536)){var d=valid();d.put("port",value);assertThrows(IllegalArgumentException.class,()->OwnedMongoTestInstance.validate(d,control,home));}
        var d=valid();d.put("version","1");assertThrows(IllegalArgumentException.class,()->OwnedMongoTestInstance.validate(d,control,home));
    }
    @Test void nonceReplicaExecutableAndDigestArePinned(){
        for(var pair:List.of(new String[]{"nonce","../escape"},new String[]{"replicaSet","rs0"},new String[]{"exeSha256","0".repeat(64)},new String[]{"exe",home.resolve("mongod.exe").toString()})){
            var d=valid();d.put(pair[0],pair[1]);assertThrows(IllegalArgumentException.class,()->OwnedMongoTestInstance.validate(d,control,home));
        }
    }
    @Test void controlAndDataMustBeExactlyUnderTheSameNonceBuildFolder(){
        for(Path path:List.of(home.resolve("control.json"),folder.resolve("other.json"),home.resolve("vedicmeet-build/runs/not-qa/native-mongo-"+nonce+"/control.json"))){
            assertThrows(IllegalArgumentException.class,()->OwnedMongoTestInstance.validate(valid(),path,home));
        }
        var d=valid();d.put("dbPath",home.resolve("data/db").toString());assertThrows(IllegalArgumentException.class,()->OwnedMongoTestInstance.validate(d,control,home));
    }
    Document nativeOptions(){return new Document("net",new Document("bindIp","127.0.0.1").append("port",54321))
        .append("storage",new Document("dbPath",folder.resolve("db").toString())).append("replication",new Document("replSet","vmqa"+nonce));}
    @Test void actualMongoCommandLineOptionUsesReplSetNotConfigurationAlias(){
        assertDoesNotThrow(()->OwnedMongoTestInstance.validateServerOptions(nativeOptions(),OwnedMongoTestInstance.validate(valid(),control,home)));
    }
    @ParameterizedTest @ValueSource(strings={"bind","port","dbPath","replica"})
    void serverIdentityMismatchStillRejectsBeforeAnyWrite(String mismatch){
        var options=nativeOptions();switch(mismatch){
            case "bind"->options.get("net",Document.class).put("bindIp","0.0.0.0");
            case "port"->options.get("net",Document.class).put("port",27017);
            case "dbPath"->options.get("storage",Document.class).put("dbPath",home.resolve("data/db").toString());
            case "replica"->options.put("replication",new Document("replSetName","vmqa"+nonce));
        }
        assertThrows(IllegalArgumentException.class,()->OwnedMongoTestInstance.validateServerOptions(options,OwnedMongoTestInstance.validate(valid(),control,home)));
    }
}
