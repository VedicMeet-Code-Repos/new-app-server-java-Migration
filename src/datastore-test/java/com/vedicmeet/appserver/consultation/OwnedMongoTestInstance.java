package com.vedicmeet.appserver.consultation;

import com.mongodb.ConnectionString;
import com.mongodb.MongoClientSettings;
import com.mongodb.ReadPreference;
import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoClients;
import org.bson.Document;
import java.nio.file.*;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.TimeUnit;

/** Opt-in test client for ONLY the portable child created by run-owned-mongo-qa.ps1. Never accepts a URI. */
final class OwnedMongoTestInstance implements AutoCloseable {
    static final String EXE_HASH="33F04B3C295BA02D39683507C39132A27D38D2D19E5D0711971F3CB2569BCA68";
    static final Set<String> METHODS=Set.of(
        "discountRemovalNativeCancelsSelectedOfferAndAllCouponsWithoutChangingUsage","discountRemovalNativeSecondWriteFailureRollsBackFirstCollection",
        "waitlistCancellationNativePreservesEarlierOfferAndCouponUsage","scheduledCancellationNativeConcurrentClaimsCanIssueOnlyOneRefund","scheduledCancellationNativeOutboxFailureRollsBackWalletLedgerAndStatus",
        "offerFacetSeparatesStringFailureIdsPrivatePhoneCountsAndLatestDeviceCounts","offerSegmentsReadRealTopupAndStringFailureRowsWithoutMutatingWalletOrWaitlists",
        "eligibleOfferMongoJoinsUseFailureSegmentAndActualSourceDailyWindowParsing","activeManualCouponNativeAggregationIncludesFixedPricingModesAndDefaults","activeSystemNativeAggregationReturnsAllActiveRuleVariantsNotOnlyStateVariant",
        "verifiedPaymentAndOrdinaryConfirmationShareOneRealMongoClaimUnderRetries","verifiedPaymentLedgerFailureRollsBackStatusAndWalletInRealMongo",
        "verifiedPaymentRewardFailureRollsBackLedgerStatusAndWalletInRealMongo","verifiedPaymentRejectsFinancialChangeAfterStatusProbeInRealMongo",
        "verifiedMobileFacadePersistsAnalyticsFlagAndSingleLedgerInRealMongo","providerUnderpaymentThroughMobileFacadeLeavesRealMongoUntouched",
        "verifiedWebhookUsesRealMongoTransactionAndDuplicateIsWalletNoOp","webhookLedgerFailureRollsBackStatusAndWalletButKeepsAuditInRealMongo","webhookCannotAuthorizeAnActualMongoRowChangedDuringProviderIo",
        "receiptStagingFailureRollsBackCapturedStatusWalletLedgerAndRechargeWork","capturedDuplicateStagesOnlyOneReceiptAndRequiresNoCounterBeforeCredit",
        "receiptCounterAndFinalPayloadRollbackTogetherWithoutUndoingCommittedPayment","twoChannelsReuseOneDurableReceiptNumber",
        "concurrentReceiptsHaveDifferentCounterNumbersWithRealMongoConflicts","changedRecipientAfterNumberAllocationCannotEnterSending",
        "staleReceiptLeaseCannotDispatchAfterAnotherWorkerReclaimsIt","revokedCounterCannotDispatchAlreadyNumberedReceipt",
        "accidentalCounterResetCannotReuseAJavaIssuedInvoiceNumber","reassignedNumberReservationCannotDispatchAnotherReceiptsInvoice",
        "abandonedSendingIsReviewNotRunnableAndDoesNotRecreditMoney","transportFailureReviewsOnlyThatChannelWithRealSendingState","sendingReservationRollsBackFinancialVersionFencesWhenReceiptWriteFails",
        "onlyOneParallelPollConsumesTheSameSelectedRetry","pendingReconciliationBatchUsesRealSourceFilterOldestSortAndFiftyLimit",
        "failedPollCannotDowngradeCompletedOrChangedMoney","anOlderFailureCannotOverrideANewerPollAndFailedOrderNeverReopens",
        "metaClaimRequiresUnchangedCompletedFinancialAuthorityAndWinsOnce","retryClaimParticipatesInAnOuterMongoRollback",
        "rechargeInitialNativeKeepsSchemaTypesAndExactBinaryGstRounding","rechargeInitialNativeEncryptionFailureRollsBackReplacementSnapshot","rechargeCreateNativeStoresNumericBsonButEncryptsOriginalProjection",
        "paytmNativeMobileCallbackAndReconciliationShareOneCredit","paytmNativeRejectsFailedWrongOrderAmountCurrencyAndMerchantProof",
        "paytmNativeChangedFinancialRowDuringLookupCannotBeCredited","nativePaymentAdmissionRejectsPayerGatewayAndUnsafeIndexesBeforeProviderIo",
        "razorpayNativeMobileAndWebhookRaceCommitExactlyOneWalletCredit","razorpayNativeLateEventsCannotDowngradeCompletionOrReopenFailure",
        "consumeNativeFreshLimitedMatchesPinnedNode","consumeNativeFreshUnlimitedMatchesPinnedNode","consumeNativeExistingLimitedMatchesPinnedNode",
        "consumeNativeLimitedVariantChangePreservesExhaustion","consumeNativeUnlimitedVariantChangeClearsOnlyExhaustion","consumeNativeMissingFieldsKeepStorageAndResponseDefaultsDistinct",
        "consumeNativeFirstRechargeExhaustsStorageWithoutRewritingResponse","consumeNativeOtherUsersRechargeMarkerCannotExhaustActor",
        "consumeNativeRechargeRuleDoesNotRunAfterTwoConsultations","consumeNativeExhaustedCurrentVariantRetainsSource410",
        "discountConsumeActivationFailureRollsBackPreviousCoupon","discountManualActivationFailureRollsBackPreviousOffer",
        "discountRechargeExhaustionFailureRollsBackActivationAndDeactivation","discountConcurrentConsumeAndManualApplyCannotLeaveTwoActiveFamilies",
        "discountFenceCanonicalActorRepresentationsShareOneVersionDocument","discountFenceMalformedCounterFailsClosedWithoutChangingLegacyState",
        "discountFenceVersionRollsBackWithTheBusinessWrite","discountRechargeCancellationAndSettlementUseTheSameActorFence",
        "discountImpressionUnusedConsumeAndStaleCleanupUseTheSameFence","discountFenceDoesNotSerializeUnrelatedActors",
        "bookingCommitBothLeaseWritesPrecedeNativeWaitlistAndJobs",
        "bookingCommitExpiryAtExactDeadlineRejectsBeforeNativeInsertion",
        "bookingCommitOldOwnerCannotWriteAfterBothClaimsAreReclaimed",
        "bookingCommitConcurrentDuplicateTransactionsCannotInsertTwoWaitlists",
        "bookingCommitDifferentUsersShareOneConsultantQueueFence",
        "bookingCommitPartlyAcceptedUserCannotBookAgain",
        "bookingCommitPartlyAcceptedQueueDoesNotStartASecondCall",
        "bookingCommitWalletChangeDuringChatCannotPersistStaleDuration",
        "bookingCommitNewConsultantRateCannotSilentlyReplaceQuotedPrice",
        "bookingCommitScheduledLedgerFailureRollsBackWalletSlotAndWaitlist",
        "bookingCommitLaterOutboxFailureAlsoRollsBackEarlierJobAndBothClaimFences",
        "bookingCommitRepeatedCompletedRequestFindsExistingWaitlistNotAnotherDebitOrThread",
        "scheduledBookingOutboxFailureRollsBackWalletLedgerSlotAndWaitlist",
        "settlementCommitsWalletLedgerAndOutboxOnceDespiteDuplicateRequest",
        "failedLedgerWriteRollsBackCompletionAndBothWallets",
        "carrierCompletionRecoversMissedCallWithoutRedisAndCommitsRecordingWalletLedgerAndOutboxOnce",
        "staleProviderSidOrOwnerCannotWinTheDatabaseClaimEvenIfPreReadWasValid",
        "failedProviderLedgerWriteRollsBackRecordingAndSynthesizedClockAlongWithMoney",
        "oneHundredOpenClaimsHaveOneWinnerAndCannotResurrectCompletedOrStealNodeOwner",
        "terminalIntentAndRequiredProcessingJobArePersistedTogether",
        "failedRequiredIntentOutboxInsertRollsBackTheIntent",
        "failedPendingRecordInsertRollsBackItsWaitlistWriteFence",
        "sameAttemptCarrierHealingWithZeroPriorRefundRetainsAValidSettlementPath",
        "requiredOrdinaryCompletionDeliveryFailureRollsBackBothWalletsAndReceipt",
        "ordinaryCompletionOriginalSnapshotCannotClaimAReplacementAttempt",
        "bookingIntakeIsPresentAfterCommitWithoutAnInlineAppend",
        "bookingIntakeInsertionFailureRollsBackScheduledDebitSlotLedgerAndWaitlist",
        "bookingIntakeNativeAckIsDurableAndRetryDoesNotAppendAgain",
        "bookingIntakeNativeUnknownDispatchDoesNotReplayRemoteAppend",
        "bookingIntakeNativeLeaseReplacementCannotBeAcknowledgedByOldSender",
        "bookingIntakeNativeConcurrentConsumersCannotAuthorizeTwoPosts",
        "bookingIntakeNativePauseKeepsOriginalAttemptBudgetAndClaimFence",
        "intakeOrderPendingCannotCommitAnOpeningOrMutateItsWaitlist",
        "intakeOrderReturnedFalseBodyCanOpenWithoutClaimingFormDelivery",
        "intakeOrderUnknownTransportCannotOpenOrRepost",
        "intakeOrderOpeningFailureRollsBackReceiptFenceAndParentClaim",
        "intakeOrderMissingFormCannotBeBypassedByOriginalCallJob",
        "intakeOrderExactPriorAckRemainsCompatible",
        "intakeOrderAdmissionRepeatsProofBeforeRuntimeCanBegin",
        "intakeOrderExactlyExpiredPendingWorkIsReviewNotAHiddenInfiniteWait",
        "intakeOrderLostAllOutboxJobsStillFailsClosedAgainstDurableOrigin",
        "exotelStoredChatOpensNativeProviderReservationOnceWithoutCallingProvider",
        "modeMutationBeforeNativeAdmissionCannotCommitAnyOpeningCheckpoint",
        "modeMutationAfterNativeAdmissionCannotCreatePendingOrClock",
        "exotelOpeningOutboxFailureRollsBackModeBoundParentAndPartyFences",
        "oldPreparationPolicyCannotBeNativeAdmissionAuthority",
        "bookingHttpResponseNativeCompletionUsesOnlyOriginalFormAndDoesNotBookAgain",
        "bookingHttpResponseNativeFalseBodyCanReleaseHttpWhileFormSaveRemainsReview",
        "bookingHttpResponseNativeFailureRetainsExactlyOneScheduledDebitSlotAndLedger",
        "nativeTargetedIntakeClaimCannotConsumeAnOlderUnrelatedJob",
        "nativeForegroundIntakeClaimsHaveOneWinnerAcrossTwoThreads",
        "nativeFormReviewCheckpointCannotOverwriteANewerClaim",
        "nativeBookingHttpResponseCannotBypassMissingOriginAuthority",
        "nativeBookingResponseCannotRunNetworkInsideAMongoTransaction",
        "nativeUnknownDispatchCannotBeReclaimedByForegroundAfterProcessRestart",
        "nativeRejectedHttpReturnCheckpointDoesNotTurnIntoMutableInMemoryProof",
        "bookingCommitNativePublicationOriginAndHeldCallAreInTheOriginalTransaction",
        "nativeResponsePublicationCommitsReceiptAndCallTogetherAndReplaysWithoutNewTimestamp",
        "failedNativeResponseOriginWriteRollsBackIntakeFenceAndKeepsCallHeld",
        "failedNativeHeldToPendingWriteCannotLeaveAPublishedOrigin",
        "nativeBackgroundClaimCannotPickTheInitialHeldCall",
        "nativeForcedRunnableBookingJobCannotBypassUnpublishedAuthority",
        "nativeConcurrentPublicationsKeepOneOriginalReceipt",
        "nativeQueuedScheduledBookingHasNoInitialCallToPublish",
        "nativeLostIntakeProofAfterTicketDoesNotAuthorizePublication",
        "nativeControllerAndConfiguredWriterPublishOnlyAfterTheResponseIsWritten",
        "bookingWireNativeClientFinishesBeforeRealMongoPublicationCommits",
        "bookingWireNativePublicationFailureKeepsSentBodyAndRollsBackAuthority",
        "parallelDirectCallReservationsCommitOneAttemptForTheSameUser",
        "concurrentStoreCouponIssuanceUsesDistinctUniqueCodes",
        "failedAdminBoostWriteRollsBackAccountWalletReferralAndFence",
        "adminProfileCreateCommitsAccountWalletAndBoostWithLegacyTypes",
        "adminProfileUpdatePreservesFundsAndUneditedNestedFieldsAndRejectsDuplicates",
        "payoutReplayCommitsExactlyOneLedgerAndOneBalanceChange",
        "payoutLedgerValidationFailureRollsBackWalletClaimPayoutAndTrack",
        "payoutSnapshotCanBecomePaidWithoutCreatingAnotherPayoutRecord",
        "concurrentPayoutImportsCannotBothDebitTheSamePeriod",
        "exotelReservationAndSidBindingPersistOnceWithoutProviderNetwork",
        "failedExotelReservationInsertRollsBackTheWaitlistClaim",
        "exotelCallbackReceiptIsDurableDeduplicatedAndCannotAttachToAnotherSid",
        "exotelRejectionOutboxFailureRollsBackCancellationAndSubmissionOutcome",
        "completedBusyAccountingIsExactlyOnceInsideItsReceiptTransaction",
        "failedBusyDailyWriteRollsBackHistoryAndMarkerButNeverTouchesCommittedMoney",
        "notificationCountIsScopedAndCachedIsoDatesDoNotWidenTheAudience",
        "notificationMarkReadKeepsPreImageAndRepeatedPushRatherThanChangingNodeContract",
        "legacySupportRefundNeverMutatesRealWalletLedgerFormOrEmbeddedBalance",
        "postCallRewardMarkerWalletAndLedgerCommitTogetherExactlyOnce",
        "failedPostCallRewardLedgerRollsBackOnlyRewardMoneyAndItsClaim",
        "stalePostCallWorkerCannotUseANewerRunningLeaseToCreditCoins",
        "simultaneousPostCallRewardExecutionCannotDoubleCredit",
        "postCallNoticeKeepsOneObjectIdHistoryRowAndSupportsExistingInboxMarkRead",
        "failedHeldOpeningInsertRollsBackParentAttemptAndBothPartyFences",
        "concurrentOpeningPreparationsSerializeBothSharedUserAndSharedConsultant",
        "failedAdmissionCheckpointWriteRollsBackParentAdmissionProof",
        "staleOpeningWorkerCannotPinADifferentAdmissionTime",
        "concurrentAdmissionWritersCannotCommitTwoOriginalTimes",
        "openingPendingCreationAndCheckpointRollbackTogether",
        "openingClockParentTimerAndPrivateCheckpointRollbackTogether",
        "openingPendingTtlLossDoesNotCreateANewPendingIdentityOrTimestamp",
        "joinJobEnqueueFailureRollsBackParentFence",
        "acceptanceChildAndEnqueuedCheckpointRollbackTogether",
        "staleAckClaimIsReclaimedAfterThirtySecondsButCannotCheckpointTheNewWorker",
        "botTicketDuplicateAdmissionsHaveOneRealMongoWinnerAndCounter",
        "botTicketTerminalOldTicketAllowsNewClaimWithoutDeletingHistory",
        "botTicketInsertFailureRollsBackClaimAndDisplayCounter",
        "callBotOptionsDoNotLeakAnotherAccountsSessionThroughModeOr",
        "bankHistoryQueriesOnlyOwnedRequestTypesWithRealSortAndCount",
        "panHistoryIncludesPanEditButCannotReadBankOrOtherConsultant",
        "followUpFacetJoinsOwnedPartyCardsAndWaitlistWithoutFinancialOrStateChanges",
        "followUpSearchByConsultantNameRemainsInsideTheAuthenticatedUser",
        "consultantFollowUpSearchUsesUserPhoneAndDoesNotDuplicateCount",
        "missingPopulatedReferencesRemainNullAndFallbacksAreReadOnly",
        "newHistoryHttpFlowUsesRealMongoAndPreservesAllThreeReadEnvelopes",
        "onlineDashboardRepairsOnlyPersistedAvailabilityAndDoesNotDoubleCount",
        "onlineDashboardCloseFlushesEachIstDayOnlyOnce",
        "onlineDashboardDailyFailureRollsBackOpenRowsAndAccountFence",
        "onlineDashboardCloseFailureRollsBackAlreadyFlushedDailyMinutes",
        "onlineDashboardMalformedBusyProjectionRollsBackEarlierRepair",
        "onlineDashboardRejectsBlockedDeletedAndUnapprovedCurrentActors",
        "onlineDashboardConcurrentSameActorRepairsCannotCreateDuplicateOpenRows",
        "onlineDashboardActorProjectionCannotReadAnotherConsultantsProgress",
        "onlineDashboardHttpUsesRealTransactionalTrackingStore",
        "ecommerceGuestAndCurrentAudienceUseActualMongoPredicates",
        "ecommerceDetailRejectsTargetedProductBeforeReadingReviews",
        "ecommerceDetailReviewSummaryCountsOnlyRecentFifty",
        "ecommerceCategoryPopulationDoesNotRequireAnActiveCategory",
        "ecommerceBannersUseNullableInclusiveBounds",
        "ecommerceReadPricingUsesPlatformAndPriorityButNeverCreatesMoneyOrCartWork",
        "ecommerceActualMongoProjectionsRemoveUnknownBackofficeFields",
        "ecommerceCartRealMongoAddUpdateRemoveJourneyHasOneOwnerAndThreeEvents",
        "ecommerceCartEventFailureRollsBackCreationItemAndAccountFence",
        "ecommerceCartBlockedCurrentAccountCannotCreateAnything",
        "ecommerceCartAnotherActorsItemCannotBeUpdatedAndFailedLookupRollsBackCreation",
        "ecommerceCouponUsageRefreshCountsIdOrCodeOnceAndExcludesOnlyCancelled",
        "ecommerceSavedInvalidCouponClearsPersistedStateButEchoesOldCodeOnce",
        "ecommerceConsultationAggregationUsesRealMixedIdentitiesAndDurationPrecedence",
        "ecommerceConcurrentAddsSerializeCreationAndDoNotLoseAnyCommittedQuantity",
        "ecommerceRejectedQuoteRollsUsageRefreshBackInsteadOfLeavingPartialWrites",
        "ecommerceCodOrderClearAndEventCommitTogetherWithoutWalletStockOrShippingEffects",
        "ecommerceCodRequiredEventFailureRollsOrderCartAndActorWritesBack",
        "ecommerceCodOrderInsertFailureRestoresConsumedCouponAndOriginalCart",
        "ecommerceCodTwoConsumersCannotExceedOneRemainingCouponUse",
        "ecommerceCodSameCartConcurrentCheckoutProducesOneOrderAndOneEmptyCartRejection",
        "ecommerceCodSameMillisecondOrderNumberCollisionUsesRealUniqueIndexAndRetry",
        "ecommerceCodMissingOrderNumberIndexFailsBeforeCartOrAccountMutation",
        "ecommerceCodConsultantShareIsHeldButPendingPaymentNeverCreditsOrNotifies",
        "ecommerceCodHttpRunsActualTransactionalStoreUnderSyntheticVerifiedPrincipal",
        "ecommerceCodPostInsertCountFailureRollsNewOrderAndConsumedCouponBack",
        "ecommerceWalletRealOrderDebitLedgerAndCartCommitAsOneJourney",
        "ecommerceWalletInsufficientBalanceKeepsAllFinancialRowsUntouched",
        "ecommerceWalletRequiredEventFailureRestoresDebitLedgerOrderAndCart",
        "ecommerceWalletConsultantCreditAndDurableNoticeShareThePurchaseTransaction",
        "ecommerceWalletOutboxFailureRollsBothBalancesAndLedgersBack",
        "ecommerceWalletConcurrentSameCartCanDebitOnlyOnce",
        "ecommerceWalletLedgerValidationFailureCannotLeaveAnUnrecordedDebit",
        "ecommerceWalletNativeMongoPipelineSupportsLegacyNumericStringBalance",
        "ecommerceWalletUsesActualMongoRoundingRatherThanJavaPreReadSubtraction",
        "ecommerceWalletCouponCapacityRaceCannotDebitTheLosingCustomer",
        "ecommerceCouponNoticeLeaseTakeoverRejectsStaleCheckpointWithoutFinancialEffects",
        "ecommerceOnlinePhonePeJourneyLinksOneOrderWithoutUserWalletDebit",
        "ecommerceOnlineRazorpayBoundCallbackAndDuplicateReturnExactlySameOrder",
        "ecommerceOnlineCouponReserveFinalizeAndPaidConsultantLedgerAreAtomic",
        "ecommerceOnlineOrderEventFailureRollsAllOrderEffectsBackButKeepsPaidProof",
        "ecommerceOnlinePendingCreationDuplicateUsesSingleExternalDispatch",
        "ecommerceOnlineConcurrentConfirmationCreatesOnlyOneOrderReceiptAndCouponUse",
        "ecommerceOnlineCancelAndConfirmRaceCannotDowngradeCreatedOrderOrDoubleRelease",
        "ecommerceOnlineUnknownCreateIsDurableWithoutBlindRetry",
        "ecommerceOnlineCartChangedAfterPaymentPersistsTerminalReviewWithoutCreatingAnOrder",
        "ecommerceOnlineLatePaidFailedIntentRemainsFailedAndEntersReview",
        "ecommerceOnlineCreationAttachmentFailureRetainsObservedProviderId",
        "ecommerceOnlineSameMillisecondNewCheckoutAfterCancellationSafelyAdvancesMerchantId",
        "ecommerceOnlineUnrepresentableMinorAmountAbortsBeforeProviderAndIntentWrite",
        "ecommerceOnlinePrepareReplacesItsOwnExpiredClaimAndCouponReservationAtomically",
        "ecommerceOnlineCorruptForeignExpiryRecordDoesNotBlockAnOwnedCheckout",
        "ecommerceHistoryCreditsExactlyOnceAcrossRepeatedReads",
        "ecommerceHistoryReversalAndRepeatDoNotDoubleDebit",
        "ecommerceHistoryConcurrentReadersProduceOneCreditAndNotice",
        "ecommerceHistoryRequiredNoticeFailureRollsBackEveryFinancialEffect",
        "ecommerceHistoryAmbiguousLegacyCreditIsReviewNotAnotherCredit",
        "ecommerceHistorySourceReversalMayTakeConsultantWalletBelowZero",
        "ecommerceHistoryRecreditCannotReviveAnOldNotification",
        "ecommerceHistoryForeignOrderCannotBeSettled",
        "ecommerceCancellationCommitsOneRefundAndOneHistoryEntryOnRepeatedRequest",
        "ecommerceCancellationConcurrentAdminsCannotCreditTwice",
        "ecommerceCancellationRefundLedgerFailureRollsBackNativeWalletOrderAndHistory",
        "ecommerceCancellationMissingDebitCannotCreateMoney",
        "ecommerceCancellationRefundSupportsDeletedBlockedCustomerWithoutImpersonatingLogin",
        "ecommerceCancellationUsesNativeMongoRoundingOnLegacyStringWallet",
        "ecommerceCancellationRecountsCouponOnlyAfterNativeCancellation",
        "ecommerceCancellationLateRefundFailureAlsoRollsBackCouponRecount",
        "ecommerceCancellationUnknownRemoteOutcomeRecoversByReadWithoutAnotherPost",
        "ecommerceCancellationStolenRecoveryLeaseCannotFinalizeFunds",
        "ecommerceAdminCatalogCreateUpdateSoftDeleteUseNativeBsonAndSourceDefaults",
        "ecommerceAdminUniqueSlugFailureRollsBackTheNativeAuthorityFence",
        "ecommerceAdminBlockedNativeAdminCannotWriteWithStaleHttpIdentity",
        "ecommerceAdminCouponEditPreservesNativeUsageAndReservationCounters",
        "ecommerceAdminSourceCouponCreateEnumFailureCannotLeaveARecordOrAdminFence",
        "ecommerceAdminOrderListCreditsOnceWithoutImpersonatingTheCustomer",
        "ecommerceAdminOrderListRequiredNoticeFailureRollsBackFinancialChanges",
        "ecommerceAdminTrackingUsesRealGroupingButReturnsTheWholeMatchingGroupHistory",
        "ecommerceAdminFailedWriteAfterSyntheticUploadCreatesAReviewNotADelete",
        "ecommerceAdminGenericDeleteCannotCancelAnOrderOrMoveAnyWallet",
        "ecommerceAdminCouponEditCannotOverwriteAConcurrentReservationIncrement",
        "ecommerceAdminOrderListRetainsNativeVersionAcrossCreditReverseAndRecredit",
        "ecommerceEventInsertUsesNativeBsonAndSourceMinimizedDefaults",
        "ecommerceEventGuestCannotForgeIdentityOrStoreNestedCredentialMetadata",
        "ecommerceEventSeparateRequestsRemainSeparateAndIdentityIsBson",
        "ecommerceEventIndexActivationNeverCreatesMissingIndexes",
        "ecommerceShipmentFourOperationsPersistBsonHistoryAndCompletedCommands",
        "ecommerceShipmentKeyedRetryCannotRepeatHistoryOrExternalMutation",
        "ecommerceShipmentApprovedAtomicModeCancelsRefundsAndReceiptsInOneTransaction",
        "ecommerceShipmentFailedRefundLedgerRollsBackOrderWalletAndCompletion",
        "ecommerceShipmentExplicitLegacyModePreservesSourceSyncNoRefund",
        "ecommerceShipmentAndCancellationSerializeOnTheOrderAcrossDifferentAdmins",
        "ecommerceShipmentConcurrentAdmissionsHaveOneActivePointerAndCommand",
        "ecommerceShipmentLostNativeLeaseCannotDispatchOrComplete",
        "ecommerceShipmentUnknownPostIsRecoveredByReadWithoutRepeatingMutation",
        "ecommerceShipmentNativeShareCreditAndKeyedRetryAreAtomic",
        "ecommerceShipmentCancellationReversesShareAndRefundsOnceWithPreSaveLabel",
        "ecommerceAdminCancellationAlsoPersistsRealMongooseChildTimestamps",
        "shippingNoticeDurableDuplicateReceiptHasOneNativeIdentity",
        "shippingNoticeCompletesHistoryAndReceiptInOneNativeTransaction",
        "shippingNoticeCancellationRefundAndLedgerAreAtomicAndNotRepeated",
        "shippingNoticeFailedRefundLedgerRollsBackWalletOrderReceiptAndHistory",
        "shippingNoticeLostLeaseCannotWriteOrReleaseOrder",
        "shippingNoticeCanFinishMatchingPendingAdminCancellationWithoutForgingAnAdmin",
        "shippingNoticeConflictingIdsCannotClaimOrWriteNativeOrder",
        "shippingNoticeResolvesAdvancedUnknownCreateWithoutRepeatingAProviderPost",
        "shippingNoticeNativeConcurrentReservationsHaveExactlyOneOrderOwner",
        "shippingNoticeRetirementPreservesAuditAndReleasesOnlyUndispatchedPointer",
        "shippingNoticeDuplicateHttpClaimCannotBypassTheNativeRecoveryDeadline",
        "discoveryNativeCallAvailabilityPrecedesModeRankAndBusyIsProgressOnly",
        "discoveryNativeChatRankingUsesChatWeeklyTimeBeforeLanguageAndProblems",
        "discoveryNativeReviewsAreApprovedAndPageScopedWithDecimalExtras",
        "discoveryNativeOnlineFilterAndPagePrefixMatchPinnedPipeline",
        "discoveryNativeInvalidPaginationIsNotSilentlyReplacedWithDefaults",
        "statisticsNativeDailyUsesSecondThirdCallsAndConversionCallDate",
        "statisticsNativeWeeklyPreservesLoyalThresholdBusyUnitsAndOnlineOrWindow",
        "statisticsNativeBulkFailureRollsBackResetAndPeriodFence",
        "statisticsNativeOldPeriodCannotEraseTheNewerPublishedValues",
        "statisticsNativeSamePeriodRepeatRecomputesWithoutDoublingCounters",
        "availabilityLateOutboxFailureRollsBackStatusTrackingAndCounters",
        "availabilityTrackingInsertFailureRollsBackStatusInsteadOfReportingPartialSuccess",
        "availabilityRealOutboxInsertRejectionRollsBackPreviouslyWrittenOnlineRows",
        "availabilityReconciliationCannotUseStaleTrueSnapshotToReopenOfflineRecords",
        "availabilitySameStateRetriesKeepOneOpenModeAndOneDailyCount",
        "availabilityToggleAndDashboardShareOneConsultantWriteFence",
        "mobileWalletNativeKeepsPrecisionAndNullRankWithoutWritingMoney",
        "mobileWalletNativeRankingUsesTheSourceActiveConsultantLookup",
        "mobileWalletNativeTodayStartsAtTheExactIstMidnightBoundary",
        "mobileWalletNativeMalformedStoredCoinsFailInsteadOfBecomingZero",
        "mobileWalletHistoryNativeKeepsStrictBucketsAndOnlySourceFilteredRows",
        "mobileWalletHistoryNativeKeepsStringZeroRatesAndIstDayBoundaries",
        "mobilePayoutHistoryNativeUsesRuntimeZoneAndPreservesOriginalDocument",
        "mobilePayoutHistoryNativeKeepsFalsyFallbackAndWithinDayOrdering",
        "liveKitRecordingPersistsSourceMetadataAndPercentEncodingWithoutWalletOrCallStateChanges",
        "liveKitAlreadyCompletedStopRetainsUrlAndRepeatedStopDoesNotDuplicateRecordingMetadata");
    private static final Set<String> KEYS=Set.of("version","nonce","pid","startMillis","exe","exeSha256","port","dbPath","replicaSet");
    record Control(Path file,Path data,Path exe,long pid,long started,int port,String replica){}
    private final Control control;private final MongoClient client;
    private OwnedMongoTestInstance(Control control,MongoClient client){this.control=control;this.client=client;}
    static boolean requested(){return Boolean.getBoolean("audit.nativeMongoOnly")||System.getProperty("audit.nativeMongoControl")!=null;}
    static Set<String> selection(String raw){
        String prefix="ConsultationDatastoreTest#";
        if(raw==null||!raw.startsWith(prefix))throw reject("Exact Mongo-only selection required");
        var names=raw.substring(prefix.length()).split("\\+",-1);var selected=new LinkedHashSet<String>();
        for(String name:names)if(!METHODS.contains(name)||!selected.add(name))throw reject("Unreviewed or duplicate Mongo-only method");
        if(selected.isEmpty())throw reject("No Mongo-only methods selected");return selected;
    }
    static Control validate(Document doc,Path file,Path home){
        if(!doc.keySet().equals(KEYS)||!Integer.valueOf(1).equals(doc.get("version")))throw reject("Unexpected control schema");
        String nonce=string(doc,"nonce");if(!nonce.matches("[0-9a-f]{32}"))throw reject("Invalid nonce");
        Path runs=home.resolve("vedicmeet-build/runs").toAbsolutePath().normalize();
        Path normalized=file.toAbsolutePath().normalize();Path folder=normalized.getParent();
        if(folder==null||!"control.json".equals(normalized.getFileName().toString())||!folder.getFileName().toString().equals("native-mongo-"+nonce)
            ||folder.getParent()==null||!folder.getParent().getFileName().toString().matches("qa-[A-Za-z0-9_-]+")||!folder.getParent().getParent().equals(runs))throw reject("Control outside nonce QA folder");
        Path data=Path.of(string(doc,"dbPath")).toAbsolutePath().normalize();if(!data.equals(folder.resolve("db")))throw reject("Data directory is not owned nonce child");
        Path exe=Path.of(string(doc,"exe")).toAbsolutePath().normalize();
        if(!exe.equals(home.resolve("vedicmeet-build/tools/mongodb-8.0.38/bin/mongod.exe").toAbsolutePath().normalize())||!EXE_HASH.equals(string(doc,"exeSha256")))throw reject("Unexpected portable binary");
        long pid=integer(doc,"pid"),started=integer(doc,"startMillis"),port=integer(doc,"port");
        if(pid<=0||started<=0||port<1024||port>65535)throw reject("Invalid process/port control");
        String replica=string(doc,"replicaSet");if(!replica.equals("vmqa"+nonce))throw reject("Invalid replica identity");
        return new Control(normalized,data,exe,pid,started,(int)port,replica);
    }
    static OwnedMongoTestInstance connect()throws Exception{
        if(!Boolean.getBoolean("audit.nativeMongoOnly"))throw reject("Mongo-only opt-in missing");selection(System.getProperty("test"));
        if(!System.getProperty("os.name","").startsWith("Windows"))throw reject("Owned Windows runner required");
        Path home=Path.of(Objects.requireNonNull(System.getenv("USERPROFILE")));
        String raw=System.getProperty("audit.nativeMongoControl");if(raw==null||raw.isBlank())throw reject("Control file missing");
        Path file=Path.of(raw).toAbsolutePath().normalize();
        if(!file.startsWith(home.resolve("vedicmeet-build/runs").toAbsolutePath().normalize())||!Files.isRegularFile(file)||Files.size(file)>8192)throw reject("Unsafe control file");
        // Strip a PowerShell UTF-8 BOM, not arbitrary content; no application/env configuration is loaded.
        String text=Files.readString(file);if(text.startsWith("\ufeff"))text=text.substring(1);
        Control c=validate(Document.parse(text),file,home);
        if(!c.file().toRealPath().equals(c.file())||!c.data().toRealPath().equals(c.data())||!c.exe().toRealPath().equals(c.exe()))throw reject("Reparse/alias paths rejected");
        try(var in=Files.newInputStream(c.exe())){var digest=MessageDigest.getInstance("SHA-256");byte[] buffer=new byte[65536];for(int n;(n=in.read(buffer))>=0;)digest.update(buffer,0,n);
            if(!EXE_HASH.equals(HexFormat.of().withUpperCase().formatHex(digest.digest())))throw reject("Executable bytes changed");}
        assertProcess(c);
        MongoClient bootstrap=client(c,false);boolean completed=false;
        try{
            assertDatabase(bootstrap,c);
            bootstrap.getDatabase("admin").runCommand(new Document("replSetInitiate",new Document("_id",c.replica())
                .append("members",List.of(new Document("_id",0).append("host","127.0.0.1:"+c.port())))),ReadPreference.nearest());
            long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(30);boolean primary=false;
            while(System.nanoTime()<deadline){assertProcess(c);try{primary=Boolean.TRUE.equals(bootstrap.getDatabase("admin").runCommand(new Document("hello",1),ReadPreference.nearest()).get("isWritablePrimary"));}catch(com.mongodb.MongoException notReady){/* bounded election wait */}
                if(primary)break;Thread.sleep(100);}
            if(!primary)throw reject("Owned replica set did not elect primary");
            var owned=new OwnedMongoTestInstance(c,client(c,true));try{owned.assertOwned();completed=true;return owned;}finally{if(!completed)owned.close();}
        }finally{bootstrap.close();}
    }
    private static MongoClient client(Control c,boolean replica){
        String uri="mongodb://127.0.0.1:"+c.port()+"/?directConnection=true"+(replica?"&replicaSet="+c.replica():"");
        return MongoClients.create(MongoClientSettings.builder().applyConnectionString(new ConnectionString(uri)).applicationName("vedicmeet-owned-native-qa")
            .applyToClusterSettings(b->b.serverSelectionTimeout(3,TimeUnit.SECONDS)).applyToSocketSettings(b->b.connectTimeout(1,TimeUnit.SECONDS).readTimeout(3,TimeUnit.SECONDS))
            .applyToConnectionPoolSettings(b->b.maxSize(8)).build());
    }
    static void assertProcess(Control c){
        var process=ProcessHandle.of(c.pid()).orElseThrow(()->reject("Owned process absent"));
        if(!process.isAlive()||process.info().command().isEmpty()||process.info().startInstant().isEmpty()
            ||!Path.of(process.info().command().orElseThrow()).toAbsolutePath().normalize().equals(c.exe())
            ||Math.abs(process.info().startInstant().orElseThrow().toEpochMilli()-c.started())>1000)throw reject("Process identity mismatch");
    }
    private static void assertDatabase(MongoClient mongo,Control c){
        assertProcess(c);var admin=mongo.getDatabase("admin");
        var status=admin.runCommand(new Document("serverStatus",1),ReadPreference.nearest());
        if(!(status.get("pid") instanceof Number pid)||pid.longValue()!=c.pid())throw reject("Server PID mismatch");
        var opts=admin.runCommand(new Document("getCmdLineOpts",1),ReadPreference.nearest()).get("parsed",Document.class);
        validateServerOptions(opts,c);
    }
    static void validateServerOptions(Document opts,Control c){
        if(opts==null)throw reject("Server launch proof missing");
        var net=opts.get("net",Document.class);var storage=opts.get("storage",Document.class);var repl=opts.get("replication",Document.class);
        if(net==null||!"127.0.0.1".equals(net.get("bindIp"))||!(net.get("port") instanceof Number port)||port.intValue()!=c.port()
            ||storage==null||!Path.of(storage.getString("dbPath")).toAbsolutePath().normalize().equals(c.data())
            ||repl==null||!c.replica().equals(repl.get("replSet")))throw reject("Server is not the owned loopback replica instance");
    }
    void assertOwned(){assertDatabase(client,control);var hello=client.getDatabase("admin").runCommand(new Document("hello",1));
        if(!control.replica().equals(hello.get("setName"))||!List.of("127.0.0.1:"+control.port()).equals(hello.get("hosts")))throw reject("Replica members are not isolated");}
    MongoClient client(){return client;}
    @Override public void close(){client.close();} // The runner, not this client, owns exact-child cleanup.
    private static String string(Document d,String key){if(!(d.get(key) instanceof String text))throw reject("Invalid control String");return text;}
    private static long integer(Document d,String key){Object value=d.get(key);if(!(value instanceof Integer||value instanceof Long))throw reject("Invalid control integer");return ((Number)value).longValue();}
    private static IllegalArgumentException reject(String message){return new IllegalArgumentException(message);}
}
