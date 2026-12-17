package com.vedicmeet.appserver.call;

import org.springframework.stereotype.Service;

/**
 * SHADOW-ONLY / MONEY. FAITHFUL port of the CURRENT production settlement
 * CallManager.computeCallSettlement (production 735a12d, utils/classes/call.js).
 *
 * Model: typeOfSession is NORMAL, SESSION (used_for==='session'), or the coupon.type when the coupon
 * carries a variantId (PER_MINUTE / FIXED / PERCENT), whose offer is loaded from offerVariant. Platform
 * fee rate: boosted 70, consultant-offer 50, else 100 - platformShare, with a v2 CONSULTANT-coupon
 * consultantShare override. Base amount by type, extra-duration beyond the offer priced at basePrice.
 * consultantWallet = base - platform, including prepaid SESSION settlements. All amounts run through
 * roundMoney (2dp; NaN to 0). Session refunds/extra charges are separate user-wallet deltas.
 */
@Service
public final class CallTimeoutSettlementService {

    /** Flattened inputs from waitlist.session_info + consultant + the (optional) offer variant. */
    public static final class Input {
        public double callDurationInSeconds;
        public double sessionPrice;          // waitlist.session_info.price
        public double basePrice;             // Number(session.basePrice) || 0
        public boolean isBoosted;            // session_info.isBoosted
        public boolean offerOnConsultant;    // waitlist.offerOnConsultant
        public double platformShare;         // consultant.price.platformShare
        public boolean isSession;            // used_for === 'session'
        public boolean hasVariant;           // coupon.variantId present -> typeOfSession = coupon.type
        public String couponType;            // 'PER_MINUTE' | 'FIXED' | 'PERCENT' (when hasVariant)
        public Double offerDuration;         // offer.duration (seconds); null => no offer loaded
        public double offerPrice;            // offer.price
        public Double consultantShareOverride; // v2 CONSULTANT-coupon consultantShare (when it applies)
        public double sessionMinutes;        // session_info.sessionMeta.sessionTimeInMinutes
        public double consultantDefaultPrice; // current consultant.price.default for SESSION overtime
        public String callEndedBy;           // cons/consultant refunds unused prepaid minutes
    }

    public static final class CallTimeoutSettlement {
        public double baseAmount;
        public double platformAmount;
        public double consultantWallet;
        public double userWallet;
        public String typeOfSession;
        public double platformFeeRate;
        public double extraDuration;
        public double extraDurationAmount;
    }

    public CallTimeoutSettlement compute(Input in) {
        CallTimeoutSettlement r = new CallTimeoutSettlement();

        String typeOfSession = "NORMAL";
        if (in.isSession) typeOfSession = "SESSION";
        if (in.hasVariant) typeOfSession = in.couponType;

        boolean offerPresent = in.hasVariant && in.offerDuration != null;

        double platformFeeRate;
        if (in.isBoosted) {
            platformFeeRate = 70;
        } else if (in.offerOnConsultant) {
            platformFeeRate = 50;
        } else {
            platformFeeRate = 100 - orZero(in.platformShare);
        }
        if (in.consultantShareOverride != null) {
            double v = 100 - orZero(in.consultantShareOverride);
            platformFeeRate = Double.isNaN(v) ? 0 : v; // Node: 100 - Number(consultantShare) || 0
        }

        double baseAmount = 0;
        double userWallet = 0;
        double consultantWallet = 0;
        double extraDuration = 0;
        double extraDurationAmount = 0;

        if ("NORMAL".equals(typeOfSession)) {
            baseAmount = (pos(in.callDurationInSeconds) / 60) * in.sessionPrice;
        } else if (offerPresent && in.offerDuration != 0) {
            double usedMinutes = pos(in.callDurationInSeconds) / 60;
            if (in.callDurationInSeconds <= in.offerDuration) {
                if ("PER_MINUTE".equals(typeOfSession)) {
                    baseAmount = usedMinutes * in.offerPrice;
                } else if ("FIXED".equals(typeOfSession)) {
                    baseAmount = in.offerPrice;
                } else if ("PERCENT".equals(typeOfSession)) {
                    double discountedRate = in.basePrice * (1 - in.offerPrice / 100);
                    baseAmount = usedMinutes * discountedRate;
                }
            } else {
                extraDuration = in.callDurationInSeconds - in.offerDuration;
                extraDurationAmount = (pos(extraDuration) / 60) * in.basePrice;
                if ("PER_MINUTE".equals(typeOfSession)) {
                    baseAmount = ((pos(in.offerDuration) / 60) * in.offerPrice) + extraDurationAmount;
                } else if ("FIXED".equals(typeOfSession)) {
                    baseAmount = in.offerPrice + extraDurationAmount;
                } else if ("PERCENT".equals(typeOfSession)) {
                    double discountedRate = in.basePrice * (1 - in.offerPrice / 100);
                    baseAmount = (in.offerDuration / 60) * discountedRate + extraDurationAmount;
                }
            }
        } else if ("SESSION".equals(typeOfSession)) {
            double sessionSeconds = in.sessionMinutes * 60;
            double prepaidAmount = in.sessionPrice * in.sessionMinutes;
            if (in.callDurationInSeconds > sessionSeconds) {
                double overtime = ((in.callDurationInSeconds - sessionSeconds) / 60)
                        * in.consultantDefaultPrice;
                userWallet = -overtime;
                baseAmount = prepaidAmount + overtime;
            } else if ("cons".equals(in.callEndedBy) || "consultant".equals(in.callEndedBy)) {
                baseAmount = (in.callDurationInSeconds / 60) * in.sessionPrice;
                userWallet = ((sessionSeconds - in.callDurationInSeconds) / 60) * in.sessionPrice;
            } else {
                baseAmount = prepaidAmount;
            }
        } else {
            baseAmount = (pos(in.callDurationInSeconds) / 60) * in.sessionPrice;
        }

        double platformAmount = baseAmount * (platformFeeRate / 100);
        consultantWallet = baseAmount - platformAmount;

        r.baseAmount = roundMoney(baseAmount);
        r.platformAmount = roundMoney(platformAmount);
        r.consultantWallet = roundMoney(consultantWallet);
        r.userWallet = roundMoney(userWallet);
        r.typeOfSession = typeOfSession;
        r.platformFeeRate = platformFeeRate;
        r.extraDuration = extraDuration;
        r.extraDurationAmount = extraDurationAmount;
        return r;
    }

    /** Node roundMoney uses a DOUBLE round, not Java's saturating long-returning Math.round.
     * Preserve its exceptional values/signed zero; the financial service rejects non-finite
     * results before writes instead of silently turning overflow into a plausible coin amount.
     */
    static double roundMoney(double value) {
        if (Double.isNaN(value)) return 0;
        double scaled=value*100.0;
        if(Double.isInfinite(scaled))return scaled;
        double lower=Math.floor(scaled),rounded=scaled-lower>=0.5?lower+1:lower;
        return rounded==0?Math.copySign(0.0,scaled):rounded/100.0;
    }

    private static double pos(double v) {
        return v > 0 ? v : 0;
    }

    private static double orZero(double v) {
        return Double.isNaN(v) ? 0 : v;
    }
}
