package com.vedicmeet.appserver.user;

import com.mongodb.client.MongoCollection;
import com.mongodb.client.model.FindOneAndUpdateOptions;
import com.mongodb.client.model.ReturnDocument;
import com.vedicmeet.appserver.config.AppConstants.Collections;
import com.vedicmeet.appserver.security.AuthUserService;
import com.vedicmeet.appserver.security.CurrentUserArgumentResolver;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class UserSeedDeviceNodeParityTest {
    private final MongoTemplate mongo = mock(MongoTemplate.class);
    @SuppressWarnings("unchecked")
    private final MongoCollection<Document> users = mock(MongoCollection.class);
    private final UserSeedService service = new UserSeedService(mongo);
    private final ObjectId userId = new ObjectId();

    @Test
    void languageChangeUpdatesEvenWhenEveryTokenIsUnchanged() {
        Document user = user("en");
        when(mongo.getCollection(Collections.USERS)).thenReturn(users);
        when(users.findOneAndUpdate(any(Bson.class), any(Bson.class), any(FindOneAndUpdateOptions.class)))
                .thenReturn(user);

        Map<String, Object> response = service.device(body(), user, " HI ");

        assertEquals(Map.of("success", true, "data", user, "message", "Device updated successfully"), response);
        assertUpdate("hi");
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"   "})
    void missingOrBlankHeaderResetsAnExistingLanguageToEnglish(String language) {
        when(mongo.getCollection(Collections.USERS)).thenReturn(users);

        service.device(body(), user("hi"), language);

        assertUpdate("en");
    }

    @Test
    void sameNormalizedLanguageAndTokensKeepTheNodeNoOpEnvelope() {
        assertEquals(Map.of("success", true, "message", "No new devices, tokens, or voipToken to update"),
                service.device(body(), user("hi"), " HI "));
        verifyNoInteractions(mongo);
    }

    @Test
    void missingTokenStillFailsBeforeLanguageOrDatabaseHandling() {
        assertEquals(Map.of("success", false, "message", "Token is required"),
                service.device(Map.of(), new Document("_id", userId), "hi"));
        verifyNoInteractions(mongo);
    }

    @Test
    void bothUserPrefixesForwardTheLanguageHeaderAndKeepHttp200Errors() throws Exception {
        AuthUserService auth = mock(AuthUserService.class);
        UserSeedService delegate = mock(UserSeedService.class);
        Document user = user("en");
        when(auth.load(any())).thenReturn(user);
        when(delegate.device(body(), user, "HI")).thenReturn(Map.of("success", true, "message", "updated"));
        MockMvc mvc = MockMvcBuilders.standaloneSetup(new UserSeedController(delegate, auth))
                .setCustomArgumentResolvers(new CurrentUserArgumentResolver()).build();

        for (String prefix : List.of("/v2/user/seed", "/v2/v1/user/seed")) {
            mvc.perform(put(prefix + "/device").header("app-language", "HI")
                            .contentType("application/json")
                            .content("{\"token\":\"same-token\",\"deviceId\":\"same-device\",\"deviceName\":\"Android\"}"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.success").value(true));
        }
        when(delegate.device(body(), user, "HI")).thenThrow(new IllegalStateException("database failed"));
        mvc.perform(put("/v2/user/seed/device").header("app-language", "HI")
                        .contentType("application/json")
                        .content("{\"token\":\"same-token\",\"deviceId\":\"same-device\",\"deviceName\":\"Android\"}"))
                .andExpect(status().isOk()).andExpect(content().json(
                        "{\"success\":false,\"message\":\"Internal server error\"}", true));
    }

    private Document user(String language) {
        return new Document("_id", userId).append("device", new Document("lang", language)
                .append("fcmToken", List.of("same-token")).append("uuid", List.of("same-device")));
    }

    private Map<String, Object> body() {
        return Map.of("token", "same-token", "deviceId", "same-device", "deviceName", "Android");
    }

    private void assertUpdate(String language) {
        var filter = ArgumentCaptor.forClass(Bson.class);
        var update = ArgumentCaptor.forClass(Bson.class);
        var options = ArgumentCaptor.forClass(FindOneAndUpdateOptions.class);
        verify(users).findOneAndUpdate(filter.capture(), update.capture(), options.capture());
        assertEquals(new Document("_id", userId), filter.getValue());
        assertEquals(new Document("$set", new Document("device.lastDevice", "Android")
                .append("device.fcmToken", List.of("same-token"))
                .append("device.uuid", List.of("same-device")).append("device.voipToken", null)
                .append("device.lang", language)), update.getValue());
        assertEquals(ReturnDocument.AFTER, options.getValue().getReturnDocument());
    }
}
