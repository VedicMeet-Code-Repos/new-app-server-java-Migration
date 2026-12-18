package com.vedicmeet.appserver.remedystudio;

import java.util.Map;

/** Node's {@code new Error(msg)} with the optional {@code code}, {@code result} and {@code eligibility} extras. */
public class RemedyFailure extends RuntimeException {
    private final String code;
    private final transient Map<String, Object> result;
    private final transient Map<String, Object> eligibility;

    public RemedyFailure(String message) {
        this(message, "", null, null);
    }

    public RemedyFailure(String message, String code) {
        this(message, code, null, null);
    }

    public RemedyFailure(String message, String code, Map<String, Object> result, Map<String, Object> eligibility) {
        super(message);
        this.code = code == null ? "" : code;
        this.result = result;
        this.eligibility = eligibility;
    }

    public String code() {
        return code;
    }

    public Map<String, Object> result() {
        return result;
    }

    public Map<String, Object> eligibility() {
        return eligibility;
    }
}
