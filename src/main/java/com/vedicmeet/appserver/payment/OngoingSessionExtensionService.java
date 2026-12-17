package com.vedicmeet.appserver.payment;

import org.springframework.stereotype.Service;

/**
 * Port of Node {@code extendOngoingSessionTime} in utils/functions/business-logics.js.
 * A wallet top-up made during a progressing consultation buys more call time: the waitlist session
 * and its Redis duration clock need a recoverable handoff, not an external write inside the wallet
 * transaction. All production work is ledger-bound and Mongo-only at this boundary.
 */
@Service
public class OngoingSessionExtensionService {

    private final RechargeExtensionStore store;
    public OngoingSessionExtensionService(RechargeExtensionStore store){this.store=store;}
    /** Returns staged milliseconds. No Redis call and no replay-time clock arithmetic. */
    public long extend(Object userId,double coins,Object ledgerId){return store.stage(ledgerId,userId,coins);}
}
