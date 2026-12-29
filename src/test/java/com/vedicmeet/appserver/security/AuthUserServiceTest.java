package com.vedicmeet.appserver.security;

import com.mongodb.client.FindIterable;
import com.mongodb.client.MongoCollection;
import com.vedicmeet.appserver.auth.cache.AuthDocumentCache;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.mongodb.core.MongoTemplate;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class AuthUserServiceTest {

    @SuppressWarnings("unchecked")
    private Fixture fixture() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        MongoCollection<Document> collection = mock(MongoCollection.class);
        FindIterable<Document> iterable = mock(FindIterable.class);
        when(mongo.getCollection(Collections.USERS)).thenReturn(collection);
        when(collection.find(any(Document.class))).thenReturn(iterable);
        when(iterable.first()).thenReturn(new Document("_id", "user-1"));
        return new Fixture(new AuthUserService(mongo), collection);
    }

    @Test
    void httpUserLookupRequiresActiveAndNotDeleted() {
        Fixture f = fixture();
        f.service.loadForHttp(userPrincipal());

        ArgumentCaptor<Document> filter = ArgumentCaptor.forClass(Document.class);
        verify(f.collection).find(filter.capture());
        assertEquals(false, filter.getValue().get("isDeleted"));
        assertEquals(true, filter.getValue().get("status"));
    }

    @Test
    void socketUserLookupRejectsBlockedAccountsLikeHttpAuth() {
        Fixture f = fixture();
        f.service.loadForSocket(userPrincipal());

        ArgumentCaptor<Document> filter = ArgumentCaptor.forClass(Document.class);
        verify(f.collection).find(filter.capture());
        assertEquals(false, filter.getValue().get("isDeleted"));
        assertEquals(true, filter.getValue().get("status"));
    }

    @Test
    void sharedEmailResolvesToTheAccountTheTokenWasIssuedFor() {
        SharedEmail f = new SharedEmail(null);
        assertEquals(f.second, f.service.loadForHttp(consultant(f.second)).get("_id"));
        assertEquals(f.second, f.service.loadForSocket(consultant(f.second)).get("_id"));
        assertEquals(f.first, f.service.loadForHttp(consultant(f.first)).get("_id"));
    }

    @Test
    void staleTokenIdKeepsTheIdentityLookup() {
        SharedEmail f = new SharedEmail(null);
        assertEquals(f.first, f.service.loadForHttp(consultant(new ObjectId())).get("_id"));
    }

    @Test
    void cachedAccountSharingTheEmailIsNotReused() {
        AuthDocumentCache cache = mock(AuthDocumentCache.class);
        SharedEmail f = new SharedEmail(cache);
        when(cache.get(any(), anyBoolean())).thenReturn(
                new Document("_id", f.first).append("status", true).append("isAdminVerify", true));
        assertEquals(f.second, f.service.loadForHttp(consultant(f.second)).get("_id"));
        assertEquals(f.first, f.service.loadForHttp(consultant(f.first)).get("_id"));
    }

    private AuthPrincipal consultant(ObjectId id) {
        Map<String, Object> claims = new LinkedHashMap<>();
        claims.put("_id", id.toHexString());
        claims.put("email", "shared@example.com");
        claims.put("role", Role.CONSULTANT);
        return new AuthPrincipal(claims);
    }

    /** Two active consultants with one email; an identity-only query returns the first. */
    private static final class SharedEmail {
        final ObjectId first = new ObjectId();
        final ObjectId second = new ObjectId();
        final AuthUserService service;

        @SuppressWarnings("unchecked")
        SharedEmail(AuthDocumentCache cache) {
            MongoTemplate mongo = mock(MongoTemplate.class);
            MongoCollection<Document> collection = mock(MongoCollection.class);
            when(mongo.getCollection(Collections.CONSULTANTS)).thenReturn(collection);
            when(collection.find(any(Document.class))).thenAnswer(call -> {
                Object id = call.<Document>getArgument(0).get("_id");
                Object match = id == null ? first : id.equals(first) || id.equals(second) ? id : null;
                FindIterable<Document> result = mock(FindIterable.class);
                when(result.first()).thenReturn(match == null ? null : new Document("_id", match));
                return result;
            });
            service = new AuthUserService(mongo, cache);
        }
    }

    private AuthPrincipal userPrincipal() {
        Map<String, Object> claims = new LinkedHashMap<>();
        claims.put("phone", "9000000001");
        claims.put("phonePrefix", "+91");
        claims.put("role", Role.USER);
        return new AuthPrincipal(claims);
    }

    private record Fixture(AuthUserService service, MongoCollection<Document> collection) { }
}
