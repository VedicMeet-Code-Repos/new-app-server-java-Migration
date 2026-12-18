package com.vedicmeet.appserver.call;

import org.bson.Document;

import java.util.Date;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Port of Node CallManager.resolveConsultantChatControlConfig / evaluateConsultantChatControl /
 * computeNoResponseSettlement's pure arithmetic (utils/classes/call.js, Node 5c7e44d..d714ed5).
 *
 * <p>The "35 s consultant no-response refund" is configured by
 * {@code masters.consultantOnGoingSessionControlChatProps = {isActive, maximumTime(25), graceSeconds(10),
 * applicableForFirstSeconds, maxConsultationCount}}. The 35 is maximumTime + graceSeconds.</p>
 */
public final class ConsultantChatControl {

    public static final String END_REASON = "consultant_no_response_35s";

    private ConsultantChatControl() {}

    /** Resolved master configuration. */
    public record Config(boolean isActive, long maximumTime, long graceSeconds,
                         long applicableForFirstSeconds, long maxConsultationCount) {}

    /** Result of {@link #evaluate}; {@link #toMap()} is the exact socket-ack shape Node returns. */
    public record Evaluation(Config config, long sessionElapsedSeconds,
                             long completedPrivateConsultationsCount, boolean isEligible) {
        public Map<String, Object> toMap() {
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("isActive", config.isActive());
            out.put("maximumTime", config.maximumTime());
            out.put("graceSeconds", config.graceSeconds());
            out.put("applicableForFirstSeconds", config.applicableForFirstSeconds());
            out.put("maxConsultationCount", config.maxConsultationCount());
            out.put("sessionElapsedSeconds", sessionElapsedSeconds);
            out.put("completedPrivateConsultationsCount", completedPrivateConsultationsCount);
            out.put("isEligible", isEligible);
            return out;
        }
    }

    /** {@code masterDoc?.consultantOnGoingSessionControlChatProps || {}} with Node's coercions. */
    public static Config resolve(Document masterDoc) {
        Object rawProps = masterDoc == null ? null : masterDoc.get("consultantOnGoingSessionControlChatProps");
        Document raw = rawProps instanceof Document d ? d : new Document();
        boolean isActive = raw.get("isActive") != null ? truthy(raw.get("isActive")) : true;
        long maximumTime = Math.max(1, orDefault(raw.get("maximumTime"), 25));
        long graceSeconds = Math.max(1, orDefault(raw.get("graceSeconds"), 10));
        long applicableForFirstSeconds = blank(raw.get("applicableForFirstSeconds")) ? 0
                : Math.max(0, (long) numberOrZero(raw.get("applicableForFirstSeconds")));
        long maxConsultationCount = blank(raw.get("maxConsultationCount")) ? 0
                : Math.max(0, (long) Math.floor(numberOrZero(raw.get("maxConsultationCount"))));
        return new Config(isActive, maximumTime, graceSeconds, applicableForFirstSeconds, maxConsultationCount);
    }

    /**
     * @param elapsedSeconds explicit elapsed time, or null to derive it from {@code timeLap.startTime}
     * @param forDisconnectValidation grants the +5 s network-latency slack and ignores the progress status
     */
    public static Evaluation evaluate(Document masterDoc, Document waitlist, long completedPrivateCount,
                                      Double elapsedSeconds, boolean forDisconnectValidation, long nowMillis) {
        Config config = resolve(masterDoc);
        long computedElapsed;
        if (elapsedSeconds != null) {
            computedElapsed = (long) Math.max(0, number(elapsedSeconds));
        } else {
            Object timeLap = waitlist == null ? null : waitlist.get("timeLap");
            Date start = timeLap instanceof Document t ? t.getDate("startTime") : null;
            computedElapsed = start == null ? 0
                    : Math.max(0, (long) Math.floor((nowMillis - start.getTime()) / 1000.0));
        }

        boolean isPrivateSession = waitlist != null
                && "private_call".equals(waitlist.get("used_for"))
                && (forDisconnectValidation || "progress".equals(waitlist.get("status")));
        boolean passesCountLimit = config.maxConsultationCount() == 0
                || completedPrivateCount < config.maxConsultationCount();
        boolean passesTimeWindow = config.applicableForFirstSeconds() == 0
                || (forDisconnectValidation
                ? computedElapsed <= config.applicableForFirstSeconds() + 5
                : computedElapsed < config.applicableForFirstSeconds());
        boolean eligible = config.isActive() && isPrivateSession && passesCountLimit && passesTimeWindow;
        return new Evaluation(config, computedElapsed, completedPrivateCount, eligible);
    }

    /** Node: {@code Math.max(1, Number(noResponseSeconds) || (maximumTime + graceSeconds))}. */
    public static long resolveNoResponseSeconds(double requested, Config config) {
        double chosen = requested != 0 && !Double.isNaN(requested) ? requested
                : config.maximumTime() + config.graceSeconds();
        return (long) Math.max(1, chosen);
    }

    /**
     * Node computeNoResponseSettlement arithmetic over two already-computed settlements.
     * @return {unservedSeconds, effectiveDurationSeconds}
     */
    public static double[] splitDuration(double callDurationInSeconds, double noResponseSeconds) {
        double safeDuration = Math.max(0, callDurationInSeconds);
        double safeNoResponse = Math.max(0, noResponseSeconds);
        double unserved = Math.min(safeDuration, safeNoResponse);
        return new double[]{unserved, Math.max(0, safeDuration - unserved)};
    }

    /** Credit coins: full base minus effective base; falls back to unserved minutes times the session rate. */
    public static double creditAmount(double fullBase, double effectiveBase, double unservedSeconds,
                                      Document waitlist, Document consultant) {
        double credit = CallTimeoutSettlementService.roundMoney(Math.max(0, fullBase - effectiveBase));
        if (credit == 0 && unservedSeconds > 0) {
            Document session = waitlist != null && waitlist.get("session_info") instanceof Document d ? d : new Document();
            Object price = session.get("price") != null ? session.get("price")
                    : session.get("basePrice") != null ? session.get("basePrice")
                    : consultant != null && consultant.get("price") instanceof Document p ? p.get("default") : null;
            double rate = number(price);
            if (rate > 0) credit = CallTimeoutSettlementService.roundMoney((unservedSeconds / 60) * rate);
        }
        return credit;
    }

    private static boolean blank(Object value) { return value == null || "".equals(value); }

    private static boolean truthy(Object value) {
        if (value instanceof Boolean b) return b;
        if (value instanceof Number n) return n.doubleValue() != 0 && !Double.isNaN(n.doubleValue());
        return value != null && !String.valueOf(value).isEmpty();
    }

    /** JS {@code Number(x) || fallback}. */
    private static long orDefault(Object value, long fallback) {
        double n = numberOrZero(value);
        return n == 0 ? fallback : (long) n;
    }

    private static double numberOrZero(Object value) {
        double n = number(value);
        return Double.isNaN(n) ? 0 : n;
    }

    private static double number(Object value) {
        if (value instanceof Number n) return n.doubleValue();
        if (value == null) return 0;
        try { return Double.parseDouble(String.valueOf(value).trim()); }
        catch (NumberFormatException ignored) { return 0; }
    }
}
