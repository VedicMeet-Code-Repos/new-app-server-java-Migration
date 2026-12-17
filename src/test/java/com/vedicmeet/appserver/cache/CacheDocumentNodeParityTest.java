package com.vedicmeet.appserver.cache;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vedicmeet.appserver.auth.cache.AuthDocumentCache;
import com.vedicmeet.appserver.security.AuthPrincipal;
import com.vedicmeet.appserver.security.Role;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class CacheDocumentNodeParityTest {
    @Test
    void nodeWrittenAuthenticationJsonHasNestedBsonDocumentsAndOnlyTopLevelIdRehydration() {
        String id = new ObjectId().toHexString();
        CacheService cache = cache("{\"_id\":\"" + id + "\",\"device\":{\"uuid\":[\"fake-device\"]},"
                + "\"details\":{\"phone\":\"7000000001\"},\"nested\":{\"_id\":\"" + id + "\"}}");
        Document actual = new AuthDocumentCache(cache, 600).get(new AuthPrincipal(Map.of(
                "role", Role.USER, "phone", "7000000001", "phonePrefix", "91")), false);
        assertInstanceOf(ObjectId.class, actual.get("_id"));
        assertEquals(List.of("fake-device"), actual.get("device", Document.class).get("uuid"));
        assertEquals("7000000001", actual.get("details", Document.class).get("phone"));
        assertEquals(id, actual.get("nested", Document.class).get("_id"));
    }

    @Test
    void cachedBannerListSupportsDocumentTypedIteration() {
        List<?> actual = cache("[{\"device\":{\"android\":true},\"audience\":[{\"type\":\"user\"}]}]")
                .get("fake-banners", List.class);
        Document row = assertInstanceOf(Document.class, actual.get(0));
        assertTrue(row.get("device", Document.class).getBoolean("android"));
        assertInstanceOf(Document.class, row.getList("audience", Document.class).get(0));
    }

    @Test
    void cachedPrimitiveListsPreserveTheirTypes() {
        assertEquals(List.of("a", "b", 2), cache("[\"a\",\"b\",2]").get("fake-key", List.class));
    }

    @Test
    void malformedCacheRemainsFailOpen() {
        assertNull(cache("{bad").get("fake-key", Document.class));
    }

    @Test
    void redisFailureRemainsFailOpen() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        when(redis.opsForValue()).thenThrow(new IllegalStateException("simulated outage"));
        assertNull(new CacheService(redis, new ObjectMapper()).get("fake-key", Document.class));
    }

    @SuppressWarnings("unchecked")
    private CacheService cache(String json) {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        ValueOperations<String, String> values = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(values);
        when(values.get(anyString())).thenReturn(json);
        return new CacheService(redis, new ObjectMapper());
    }
}
