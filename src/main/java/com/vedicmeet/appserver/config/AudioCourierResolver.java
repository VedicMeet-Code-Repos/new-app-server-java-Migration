package com.vedicmeet.appserver.config;

import org.bson.Document;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Component;

import java.util.function.Supplier;

/**
 * Audio courier ("exotel" or "livekit"). Node 4820311 reads masters.systemAudioUsage on every
 * book / initiateCall and falls back to "exotel" ({@code master?.systemAudioUsage || "exotel"}).
 * The legacy env SYSTEM_AUDIO_USAGE is kept only as the fallback when the master field is blank.
 */
@Component
public class AudioCourierResolver {
    public static final String DEFAULT_COURIER = "exotel";

    private final boolean defaulting;
    private final Supplier<String> source;

    @Autowired
    public AudioCourierResolver(MongoTemplate mongo,
                                @Value("${vedicmeet.session.audio-courier:}") String fallback) {
        this(true, () -> {
            Document master = mongo.getCollection(AppConstants.Collections.MASTERS)
                    .find().projection(new Document("systemAudioUsage", 1)).first();
            Object value = master == null ? null : master.get("systemAudioUsage");
            String text = value == null ? "" : value.toString().trim();
            if (!text.isEmpty()) return text;
            return fallback == null ? "" : fallback.trim();
        });
    }

    private AudioCourierResolver(boolean defaulting, Supplier<String> source) {
        this.defaulting = defaulting;
        this.source = source;
    }

    /** Fixed courier for tests; a blank value stays blank (not exotel), as before. */
    public static AudioCourierResolver fixed(String courier) {
        String value = courier == null ? "" : courier;
        return new AudioCourierResolver(false, () -> value);
    }

    /** Node: {@code master?.systemAudioUsage || "exotel"}. */
    public String current() {
        String value;
        try { value = source.get(); } catch (RuntimeException unavailable) { value = ""; }
        if (value == null) value = "";
        return defaulting && value.isBlank() ? DEFAULT_COURIER : value;
    }
}
