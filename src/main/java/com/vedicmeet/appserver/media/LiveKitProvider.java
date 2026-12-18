package com.vedicmeet.appserver.media;

import org.bson.Document;

import java.util.List;
import java.util.Map;

/** Network boundary for LiveKit participant tokens and Egress recording. */
public interface LiveKitProvider {
    Map<String, Object> participantToken(String roomName, String identity, boolean canPublish);
    Document startAudioRecording(String roomName);
    Document startRecording(String roomName, String sessionId, boolean isVideo);
    /**
     * Node 554e0d9: a video recording records one participant (the one publishing video, else the consultant,
     * else the user) and only falls back to the room composite grid, then to audio-only. The identities are
     * the waitlist consultant_id / user_id. Providers that do not need them keep the 3-argument behaviour.
     */
    default Document startRecording(String roomName, String sessionId, boolean isVideo,
                                    String consultantIdentity, String userIdentity) {
        return startRecording(roomName, sessionId, isVideo);
    }
    Document stopRecording(String egressId);
    List<Document> activeRecordings(String roomName);
    boolean isReady();
}
