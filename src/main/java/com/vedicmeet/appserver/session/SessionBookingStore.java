package com.vedicmeet.appserver.session;

import org.bson.Document;

import java.time.Duration;

/** Persistence boundary for the high-concurrency mobile session-booking entry flow. */
public interface SessionBookingStore {

    record Lease(String key, String token) {}

    record ScheduledCharge(double amount, int minutes, int discountPercentage,
                           String slotDay, Document slotTime) {}

    record PersistResult(Document waitlist, long queueLengthBeforeJoin,
                         boolean callInitiationQueued) {}

    Document loadUser(Object userId);

    Document loadConsultant(String consultantId);

    boolean isUserBlocked(Object userId, Object consultantId);

    boolean hasActiveWaitlist(String userId);

    /**
     * Node 97c7dd7+: the consultant has a remedy_session audio/video waitlist in initiated or progress,
     * created within the last 4 hours (the consultant is busy on a remedy call).
     */
    boolean isConsultantOnRemedyCall(String consultantId);

    void updateFcmTokens(Object userId, java.util.List<String> tokens);

    String nextOrderId();

    Lease acquire(String key, Duration ttl);

    void release(Lease lease);

    /**
     * Fences both original leases and re-checks mutable party/queue guards,then commits waitlist/
     * slot/wallet/ledger/outbox in one transaction. Offer usage is NOT consumed at booking.
     */
    PersistResult persist(Document waitlist, SessionBookingPricingService.Quote quote,
                          ScheduledCharge scheduledCharge, boolean modeLive,
                          String userName, String consultantName, BookingCommitAuthority authority);

}
