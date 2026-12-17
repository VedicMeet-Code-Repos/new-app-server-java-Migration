package com.vedicmeet.appserver.support;

import com.mongodb.client.FindIterable;
import com.mongodb.client.MongoCollection;
import com.vedicmeet.appserver.cache.CacheService;
import com.vedicmeet.appserver.config.AppConstants;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import com.vedicmeet.appserver.crypto.CryptoService;
import com.vedicmeet.appserver.media.MediaUploadService;
import com.vedicmeet.appserver.notification.PushNotificationService;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.mongodb.core.MongoTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SupportI18nNodeParityTest {

    @Test
    @SuppressWarnings({"unchecked", "rawtypes"})
    void availableLanguagesReadsActiveCodesAndCachesForOneDay() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        CacheService cache = mock(CacheService.class);
        MongoCollection<Document> masters = mock(MongoCollection.class);
        FindIterable<Document> masterFind = mock(FindIterable.class);
        when(mongo.getCollection(Collections.MASTERS)).thenReturn(masters);
        when(masters.find(any(Bson.class))).thenReturn(masterFind);
        when(masterFind.projection(any(Bson.class))).thenReturn(masterFind);
        when(masterFind.first()).thenReturn(new Document("activeLanguages", List.of("hi", "en")));

        MongoCollection<Document> languages = mock(MongoCollection.class);
        FindIterable<Document> languageFind = mock(FindIterable.class);
        when(mongo.getCollection("i18n_languages")).thenReturn(languages);
        when(languages.find(any(Bson.class))).thenReturn(languageFind);
        when(languageFind.projection(any(Bson.class))).thenReturn(languageFind);
        doAnswer(invocation -> {
            List<Document> target = invocation.getArgument(0);
            target.addAll(List.of(
                    new Document("code", "hi").append("name", "Hindi").append("version", 4),
                    new Document("code", "en").append("name", "English").append("version", 7)));
            return target;
        }).when(languageFind).into(anyList());

        Map<String, Object> result = service(mongo, cache).i18n("languages", null);
        assertEquals(List.of(
                Map.of("code", "hi", "name", "Hindi", "version", 4),
                Map.of("code", "en", "name", "English", "version", 7)), result.get("languages"));

        ArgumentCaptor<Bson> filter = ArgumentCaptor.forClass(Bson.class);
        verify(languages).find(filter.capture());
        assertEquals(new Document("code", new Document("$in", List.of("hi", "en")))
                .append("status", true), filter.getValue());
        ArgumentCaptor<Bson> projection = ArgumentCaptor.forClass(Bson.class);
        verify(languageFind).projection(projection.capture());
        assertEquals(new Document("code", 1).append("name", 1).append("version", 1), projection.getValue());
        verify(cache).set("i18n:available_languages", result.get("languages"), 86_400L);
    }

    @Test
    @SuppressWarnings("unchecked")
    void languageLookupFallsBackToEnglishAndCachesRequestedKey() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        CacheService cache = mock(CacheService.class);
        MongoCollection<Document> languages = mock(MongoCollection.class);
        FindIterable<Document> requestedFind = mock(FindIterable.class);
        FindIterable<Document> englishFind = mock(FindIterable.class);
        when(mongo.getCollection("i18n_languages")).thenReturn(languages);
        when(languages.find(any(Bson.class))).thenReturn(requestedFind, englishFind);
        when(requestedFind.first()).thenReturn(null);
        when(englishFind.first()).thenReturn(new Document("code", "en").append("name", "English")
                .append("version", 9).append("strings", new Document("hello", "Hello")));

        Document expected = new Document("version", 9).append("language", "en").append("name", "English")
                .append("strings", new Document("hello", "Hello"));
        assertEquals(expected, service(mongo, cache).i18n("language", "fr").get("language"));

        ArgumentCaptor<Bson> filters = ArgumentCaptor.forClass(Bson.class);
        verify(languages, org.mockito.Mockito.times(2)).find(filters.capture());
        assertEquals(List.of(new Document("code", "fr").append("status", true),
                new Document("code", "en")), filters.getAllValues());
        verify(cache).set("i18n:language:fr", expected, 86_400L);
    }

    @Test
    void missingEnglishLanguageSurfacesNodeError() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        MongoCollection<Document> languages = mock(MongoCollection.class);
        FindIterable<Document> find = mock(FindIterable.class);
        when(mongo.getCollection("i18n_languages")).thenReturn(languages);
        when(languages.find(any(Bson.class))).thenReturn(find);
        when(find.first()).thenReturn(null);

        IllegalStateException error = assertThrows(IllegalStateException.class,
                () -> service(mongo, mock(CacheService.class)).i18n("language", "fr"));
        assertEquals("English (en) language not found in database", error.getMessage());
    }

    @Test
    void invalidTypeStillReturnsNullForController400() {
        assertNull(service(mock(MongoTemplate.class), mock(CacheService.class)).i18n("unknown", null));
    }

    private SupportService service(MongoTemplate mongo, CacheService cache) {
        return new SupportService(mongo, new AppConstants("bucket", "ap-south-1"), mock(ChatServerClient.class),
                mock(PushNotificationService.class), mock(MediaUploadService.class),
                new LegacySupportRefundService(mongo, mock(CryptoService.class)), cache);
    }
}
