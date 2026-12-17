package com.vedicmeet.appserver.notification;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.util.Map;

/** Existing notification sidecar contract. No provider keys, implicit retries or TLS bypass. */
@Component
public class AdminNotificationClient {
    private final boolean writesEnabled, enabled;
    private final String baseUrl;
    private final NotificationHttpTransport http;
    private final ObjectMapper mapper;

    public AdminNotificationClient(
            @Value("${vedicmeet.migration.writes-enabled:false}") boolean writesEnabled,
            @Value("${vedicmeet.notification.admin.enabled:false}") boolean enabled,
            @Value("${vedicmeet.notification.admin.base-url:}") String baseUrl,
            NotificationHttpTransport http, ObjectMapper mapper) {
        this.writesEnabled=writesEnabled;this.enabled=enabled;
        this.baseUrl=baseUrl;this.http=http;this.mapper=mapper;
    }

    /** Call before any local campaign insert; disabled/unconfigured is NOT a fake success. */
    public void requireReady() {
        if (!writesEnabled || !enabled) throw new IllegalStateException("ADMIN_NOTIFICATION_DISABLED");
        try {
            URI uri=URI.create(baseUrl == null ? "" : baseUrl);
            boolean local= "127.0.0.1".equals(uri.getHost()) || "localhost".equals(uri.getHost()) || "[::1]".equals(uri.getHost());
            if (uri.getHost()==null || uri.getUserInfo()!=null || uri.getQuery()!=null || uri.getFragment()!=null
                    || !("https".equals(uri.getScheme()) || (local && "http".equals(uri.getScheme()))))
                throw new IllegalArgumentException();
        } catch (RuntimeException invalid) { throw new IllegalStateException("ADMIN_NOTIFICATION_NOT_CONFIGURED"); }
    }

    public Map<String,Object> instant(Map<String,Object> payload) { return exchange("POST","/notification/instant-send",payload); }
    public Map<String,Object> schedule(Map<String,Object> payload) {
        Map<String,Object> response=exchange("POST","/notification/schedule",payload);
        if (!truthy(response.get("success"))) throw new IllegalStateException("Failed to add scheduled notification!");
        return response;
    }
    public Map<String,Object> cancel(Map<String,Object> payload) { return exchange("DELETE","/notification/scheduled/cancel",payload); }

    private Map<String,Object> exchange(String method,String path,Map<String,Object> payload) {
        requireReady();
        try {
            String url=baseUrl.replaceAll("/+$","")+path;
            var response=http.exchange(method,url,Map.of(),"application/json",mapper.writeValueAsString(payload));
            if (!response.is2xx()) throw new IllegalStateException("Request failed with status code "+response.statusCode());
            Map<String,Object> result=mapper.readValue(response.body(),new TypeReference<>(){});
            if(result==null)throw new IllegalArgumentException();
            return result;
        } catch (IllegalStateException failure) { throw failure; }
        catch (Exception failure) { throw new IllegalStateException("ADMIN_NOTIFICATION_INVALID_RESPONSE",failure); }
    }

    private boolean truthy(Object value) {
        if(value==null || Boolean.FALSE.equals(value))return false;
        if(value instanceof String s)return !s.isEmpty();
        return !(value instanceof Number n) || (n.doubleValue()!=0 && !Double.isNaN(n.doubleValue()));
    }
}
