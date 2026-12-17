package com.vedicmeet.appserver.crypto;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;

import java.util.Collections;
import java.util.Map;

/**
 * Object-level helpers over CryptoUtil, mirroring how the Node validators layer
 * transparently handles the encrypted envelope:
 *
 *   // request:  body = { "reqData": "<base64>" }  ->  decrypt -> JSON -> object
 *   // response: object -> JSON -> encrypt -> "<base64>"
 *
 * Controllers for endpoints that use encryption call decryptRequest(...) on the way
 * in and encryptResponse(...) on the way out; the plaintext object never leaves the
 * process. Endpoints that don't encrypt simply skip this.
 */
@Service
public class CryptoService {

    private final CryptoUtil cryptoUtil;
    private final ObjectMapper mapper;

    public CryptoService(CryptoUtil cryptoUtil, ObjectMapper mapper) {
        this.cryptoUtil = cryptoUtil;
        this.mapper = mapper;
    }

    /** Decrypt a reqData string into a typed object. */
    public <T> T decrypt(String reqData, Class<T> type) {
        try {
            String json = cryptoUtil.decrypt(reqData);
            return mapper.readValue(json, type);
        } catch (Exception e) {
            throw new IllegalArgumentException("Failed to decrypt request payload", e);
        }
    }

    /** Decrypt a reqData string into a generic map (when the shape is dynamic). */
    public Map<String, Object> decryptToMap(String reqData) {
        try {
            String json = cryptoUtil.decrypt(reqData);
            return mapper.readValue(json, new TypeReference<Map<String, Object>>() {});
        } catch (Exception e) {
            throw new IllegalArgumentException("Failed to decrypt request payload", e);
        }
    }

    /** Encrypt an object into a crypto-js-compatible reqData string. */
    public String encrypt(Object payload) {
        try {
            return cryptoUtil.encrypt(mapper.writeValueAsString(payload));
        } catch (Exception e) {
            throw new RuntimeException("Failed to encrypt response payload", e);
        }
    }

    /**
     * FAITHFUL port of Node Cryptography.dataEncryption(data, true):
     *   CryptoJS.AES.encrypt(JSON.stringify(data), KEY).toString()
     * Always encrypts (cryptoStatus === true). Returns the base64 "Salted__" cipher
     * string. Node coerces a missing body to {} via the express json parser; we mirror
     * that by treating null as an empty object so JSON.stringify(data) === "{}".
     */
    public Object dataEncryption(Object data) {
        try {
            Object payload = (data == null) ? Collections.emptyMap() : data;
            return cryptoUtil.encrypt(mapper.writeValueAsString(payload));
        } catch (Exception e) {
            throw new RuntimeException(e.getMessage(), e);
        }
    }

    /**
     * FAITHFUL port of Node Cryptography.dataDecryption(data = "", true):
     *   const originalText = CryptoJS.AES.decrypt(data.replace(/ /g,"+"), KEY).toString(Utf8);
     *   return originalText ? JSON.parse(originalText) : originalText;
     * When reqData is undefined, Node's default param makes data === "" so the result
     * is the empty string "" (not an object). Invalid JSON bubbles up as an exception,
     * exactly like JSON.parse throwing in Node.
     */
    public Object dataDecryption(String reqData) {
        String originalText = cryptoUtil.decrypt(reqData == null ? "" : reqData);
        if (originalText == null || originalText.isEmpty()) {
            return originalText == null ? "" : originalText;
        }
        try {
            return mapper.readValue(originalText, Object.class);
        } catch (Exception e) {
            throw new RuntimeException(e.getMessage(), e);
        }
    }
}
