package com.vedicmeet.appserver.crypto;

import com.vedicmeet.appserver.web.ApiResponse;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Collections;
import java.util.Map;

/**
 * FAITHFUL port of Node rest-apis/modules/crypto.js (mounted at /v1/crypto, NO auth
 * middleware — both routes are public). Mirrors the exact envelopes:
 *   success: { code:200, success:true, message:'CMS details fetched successfully', result }
 *   error:   { code:500, success:false, message:<err>, result:{} }   (HTTP 200)
 *
 * These are thin wrappers over Cryptography.dataEncryption/dataDecryption. The apps use
 * them to round-trip the crypto-js "Salted__" envelope; because crypto-js randomizes the
 * salt, /encrypt output is non-deterministic (a contract diff must round-trip, not compare
 * ciphertext byte-for-byte).
 */
@RestController
@RequestMapping("/v2/v1/crypto")
public class CryptoController {

    private final CryptoService cryptoService;

    public CryptoController(CryptoService cryptoService) {
        this.cryptoService = cryptoService;
    }

    // Node: router.post('/encrypt') -> Cryptography.dataEncryption(req.body, true)
    @PostMapping("/encrypt")
    public ApiResponse<?> encrypt(@RequestBody(required = false) Object body) {
        try {
            Object result = cryptoService.dataEncryption(body);
            return ApiResponse.ok("CMS details fetched successfully", result);
        } catch (Exception error) {
            return new ApiResponse<>(false, 500, error.getMessage(), Collections.emptyMap());
        }
    }

    // Node: router.post('/decrypt') -> Cryptography.dataDecryption(req.body?.reqData, true)
    @PostMapping("/decrypt")
    public ApiResponse<?> decrypt(@RequestBody(required = false) Map<String, Object> body) {
        try {
            Object raw = (body == null) ? null : body.get("reqData");
            // FAITHFUL: Node only decrypts when reqData is a string; undefined (default "")
            // and any non-string value both fall through to the "" result.
            Object result = (raw instanceof String)
                    ? cryptoService.dataDecryption((String) raw)
                    : "";
            return ApiResponse.ok("CMS details fetched successfully", result);
        } catch (Exception error) {
            return new ApiResponse<>(false, 500, error.getMessage(), Collections.emptyMap());
        }
    }
}
