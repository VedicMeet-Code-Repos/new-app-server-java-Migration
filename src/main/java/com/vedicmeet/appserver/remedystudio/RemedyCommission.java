package com.vedicmeet.appserver.remedystudio;

import org.bson.Document;

import static com.vedicmeet.appserver.remedystudio.RemedyStudioSupport.out;
import static com.vedicmeet.appserver.remedystudio.RemedyStudioSupport.path;
import static com.vedicmeet.appserver.remedystudio.RemedyStudioSupport.round2;
import static com.vedicmeet.appserver.remedystudio.RemedyStudioSupport.toNumber;

/**
 * Pure port of Node {@code RemedyStudioService.computeCommission}: the dual-tier split.
 * SELF: the referrer receives remedyPlatformShare% of the price.
 * OTHER: the referrer receives remedyPlatformReferShare% of the price and the performer receives their own
 * remedyPlatformShare% of the remaining base. Money is HELD (held=true, settled=false) until admin completes.
 */
public final class RemedyCommission {
    private RemedyCommission() {}

    public static Document compute(double price, Document referringConsultant, Document performerConsultant,
                                   String performerMode) {
        double clean = Math.max(0, round2(price));
        if (clean <= 0 || "NONE".equals(performerMode)) {
            return snapshot(clean, 0, 0, clean, 0, 0, clean);
        }
        if ("SELF".equals(performerMode)) {
            double pct = clamp(toNumber(path(referringConsultant, "price.remedyPlatformShare"), 30));
            double referrerAmount = round2(clean * pct / 100);
            return snapshot(clean, pct, referrerAmount, clean, 0, 0, round2(clean - referrerAmount));
        }
        double referPct = clamp(toNumber(path(referringConsultant, "price.remedyPlatformReferShare"), 10));
        double referrerAmount = round2(clean * referPct / 100);
        double remainingBase = round2(clean - referrerAmount);
        double performerPct = clamp(toNumber(path(performerConsultant, "price.remedyPlatformShare"), 30));
        double performerAmount = round2(remainingBase * performerPct / 100);
        double platformAmount = round2(remainingBase - performerAmount);
        return snapshot(clean, referPct, referrerAmount, remainingBase, performerPct, performerAmount, platformAmount);
    }

    private static double clamp(double v) {
        return Math.max(0, Math.min(100, v));
    }

    private static Document snapshot(double price, double referrerPct, double referrerAmount, double remainingBase,
                                     double performerPct, double performerAmount, double platformAmount) {
        return new Document("price", out(price))
                .append("referrerSharePercent", out(referrerPct))
                .append("referrerAmount", out(referrerAmount))
                .append("remainingBase", out(remainingBase))
                .append("performerSharePercent", out(performerPct))
                .append("performerAmount", out(performerAmount))
                .append("platformAmount", out(platformAmount))
                .append("held", true)
                .append("settled", false)
                .append("settledAt", null);
    }
}
