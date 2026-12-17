package com.vedicmeet.appserver.telephony;

/** Provider boundary. A timeout is not evidence that the carrier did not place the call. */
public interface ExotelGateway {
    record Connect(String from, String to, double timeLimitSeconds, String customField) {
        @Override public String toString() { return "Exotel Connect [participants redacted]"; }
    }
    record Submitted(String sid) {}
    Submitted connect(Connect request);

    final class SubmissionFailure extends RuntimeException {
        private final boolean outcomeUnknown;
        public SubmissionFailure(String safeMessage, boolean outcomeUnknown) {
            super(safeMessage);
            this.outcomeUnknown = outcomeUnknown;
        }
        public boolean outcomeUnknown() { return outcomeUnknown; }
    }

    /** Exact production exotel.js normalization, including its permissive last-ten-digits rule. */
    static String normalizeIndianPhone(Object phone, Object prefix) {
        if (phone == null || Boolean.FALSE.equals(phone) || "0".equals(String.valueOf(phone))) return null;
        String digits = String.valueOf(phone).replaceAll("\\D", "");
        if (digits.isEmpty()) return null;
        if (digits.length() == 10) return "0" + digits;
        if (digits.length() == 11 && digits.startsWith("0")) return digits;
        if (digits.length() > 10) return "0" + digits.substring(digits.length() - 10);
        return null;
    }
}
