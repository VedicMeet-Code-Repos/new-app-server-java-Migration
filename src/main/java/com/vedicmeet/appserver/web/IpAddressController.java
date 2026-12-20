package com.vedicmeet.appserver.web;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Node rest-apis/index.js GET /ip-address (the user app's useUserIP hook): echoes the caller's address.
 * Public, no auth, and no {@code code} field in the body, exactly like Node. The raw X-Forwarded-For
 * header is returned as sent (Node does not split it), else the socket address.
 */
@RestController
public class IpAddressController {

    @GetMapping("/v2/ip-address")
    public ResponseEntity<Map<String, Object>> ipAddress(HttpServletRequest request) {
        return ResponseEntity.ok(body(request.getHeader("x-forwarded-for"), request.getRemoteAddr()));
    }

    public static Map<String, Object> body(String forwardedFor, String remoteAddress) {
        String ip = forwardedFor != null && !forwardedFor.isEmpty() ? forwardedFor : remoteAddress;
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("ipAddress", ip);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("success", true);
        body.put("data", data);
        body.put("message", "IP address retrieved successfully");
        return body;
    }
}
