package com.vedicmeet.appserver.media;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.livekit.server.AccessToken;
import io.livekit.server.CanPublish;
import io.livekit.server.CanSubscribe;
import io.livekit.server.EgressServiceClient;
import io.livekit.server.EncodedOutputs;
import io.livekit.server.RoomJoin;
import io.livekit.server.RoomName;
import livekit.LivekitEgress;
import jakarta.annotation.PreDestroy;
import okhttp3.OkHttpClient;
import okhttp3.ResponseBody;
import org.bson.Document;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import retrofit2.Response;

import java.io.IOException;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Official LiveKit SDK adapter matching Node {@code utils/classes/livekit.js}.
 * No network client is usable unless the independent provider gate and all credentials are set.
 */
@Component
public class LiveKitServerProvider implements LiveKitProvider, AutoCloseable {

    private static final ObjectMapper ERROR_JSON = new ObjectMapper()
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
    private static final int MAX_ERROR_BYTES = 16 * 1024;

    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(LiveKitServerProvider.class);

    private final boolean enabled;
    private final String serverUrl;
    private final String apiKey;
    private final String apiSecret;
    private final long ttlMillis;
    private final String s3AccessKey;
    private final String s3Secret;
    private final String s3Region;
    private final String s3Bucket;
    private EgressServiceClient egressClient;
    private OkHttpClient egressHttpClient;
    private volatile boolean closed;

    public LiveKitServerProvider(
            @Value("${vedicmeet.livekit.enabled:false}") boolean enabled,
            @Value("${vedicmeet.livekit.server-url:}") String serverUrl,
            @Value("${vedicmeet.livekit.api-key:}") String apiKey,
            @Value("${vedicmeet.livekit.api-secret:}") String apiSecret,
            @Value("${vedicmeet.livekit.token-ttl-hours:10}") long ttlHours,
            @Value("${vedicmeet.aws.access-key:}") String s3AccessKey,
            @Value("${vedicmeet.aws.secret-key:}") String s3Secret,
            @Value("${vedicmeet.aws.region:}") String s3Region,
            @Value("${vedicmeet.aws.bucket:}") String s3Bucket) {
        this.enabled = enabled;
        this.serverUrl = value(serverUrl);
        this.apiKey = value(apiKey);
        this.apiSecret = value(apiSecret);
        this.ttlMillis = Duration.ofHours(Math.max(1, ttlHours)).toMillis();
        this.s3AccessKey = value(s3AccessKey);
        this.s3Secret = value(s3Secret);
        // Node livekit.js: region is AWS_REGION || 'ap-south-1', and the recordings bucket is
        // AWS_S3_BUCKET || 'vedicmeet-recordings' (not the 'vedic-meet-bucket' media default).
        this.s3Region = value(s3Region).isEmpty() ? "ap-south-1" : value(s3Region);
        this.s3Bucket = value(s3Bucket).isEmpty() ? "vedicmeet-recordings" : value(s3Bucket);
    }

    @Override
    public Map<String, Object> participantToken(String roomName, String identity, boolean canPublish) {
        requireReady();
        required(roomName, "ROOM_NAME_REQUIRED");
        required(identity, "PARTICIPANT_IDENTITY_REQUIRED");
        AccessToken token = new AccessToken(apiKey, apiSecret);
        token.setIdentity(identity);
        token.setTtl(ttlMillis);
        token.addGrants(new RoomJoin(true), new RoomName(roomName),
                new CanPublish(canPublish), new CanSubscribe(true));
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("token", token.toJwt());
        result.put("roomName", roomName);
        result.put("identity", identity);
        result.put("serverUrl", serverUrl);
        return result;
    }

    @Override
    public Document startAudioRecording(String roomName) {
        return startRecording(roomName, null, false);
    }

    /**
     * The pinned 735a12d behaviour: one room composite egress (audio-only for an audio call). The video chain
     * of Node 554e0d9 is the 5-argument overload, which the consultant start-recording route uses.
     */
    @Override
    public Document startRecording(String roomName, String sessionId, boolean isVideo) {
        requireReady();
        requireS3();
        required(roomName, "ROOM_NAME_REQUIRED");
        LivekitEgress.S3Upload destination = LivekitEgress.S3Upload.newBuilder()
                .setAccessKey(s3AccessKey).setSecret(s3Secret).setRegion(s3Region)
                .setBucket(s3Bucket).build();
        String prefix = sessionId == null || sessionId.isEmpty() ? roomName : sessionId;
        String extension = isVideo ? "mp4" : "ogg";
        LivekitEgress.EncodedFileType fileType = isVideo
                ? LivekitEgress.EncodedFileType.MP4 : LivekitEgress.EncodedFileType.OGG;
        String path = "recordings/" + prefix + "-" + System.currentTimeMillis() + "." + extension;
        LivekitEgress.EncodedFileOutput output = LivekitEgress.EncodedFileOutput.newBuilder()
                .setFileType(fileType).setFilepath(path).setDisableManifest(true)
                .setS3(destination).build();
        try {
            Response<LivekitEgress.EgressInfo> response = egress().startRoomCompositeEgress(
                    roomName, new EncodedOutputs(output, null, null, null),
                    "", null, null, !isVideo, false, "").execute();
            return body(response, "LIVEKIT_START_RECORDING_FAILED");
        } catch (IOException failure) {
            throw new IllegalStateException("LIVEKIT_START_RECORDING_FAILED", failure);
        }
    }

    /** A room participant as far as the egress choice is concerned. */
    record ParticipantView(String identity, boolean publishesVideo) {}

    /**
     * Node target selection: the first non-egress participant publishing video, else the consultant, else
     * the user, else the first non-egress participant, else the consultant or user identity. With no
     * participants (or a failed lookup) the target stays the consultant identity.
     */
    static String pickEgressIdentity(List<ParticipantView> participants, String consultantIdentity, String userIdentity) {
        if (participants == null || participants.isEmpty()) return consultantIdentity;
        ParticipantView withVideo = null, firstReal = null, matchConsultant = null, matchUser = null;
        for (ParticipantView p : participants) {
            boolean egressBot = p.identity() != null && p.identity().startsWith("EG_");
            if (withVideo == null && !egressBot && p.publishesVideo()) withVideo = p;
            if (firstReal == null && !egressBot) firstReal = p;
            if (matchConsultant == null && consultantIdentity != null && consultantIdentity.equals(p.identity())) matchConsultant = p;
            if (matchUser == null && userIdentity != null && userIdentity.equals(p.identity())) matchUser = p;
        }
        if (withVideo != null) return withVideo.identity();
        if (matchConsultant != null) return matchConsultant.identity();
        if (matchUser != null) return matchUser.identity();
        if (firstReal != null) return firstReal.identity();
        if (consultantIdentity != null && !consultantIdentity.isEmpty()) return consultantIdentity;
        return userIdentity;
    }

    // The three LiveKit calls the video chain is made of, separate so the chain can be tested.
    List<ParticipantView> listParticipants(String roomName) throws IOException {
        egress(); // creates the shared HTTP client
        String httpUrl = serverUrl.replaceFirst("^wss://", "https://").replaceFirst("^ws://", "http://");
        Response<List<livekit.LivekitModels.ParticipantInfo>> response = io.livekit.server.RoomServiceClient
                .createClient(httpUrl, apiKey, apiSecret, () -> egressHttpClient).listParticipants(roomName).execute();
        if (!response.isSuccessful() || response.body() == null) {
            throw new IllegalStateException("LIVEKIT_LIST_PARTICIPANTS_FAILED_HTTP_" + response.code());
        }
        List<ParticipantView> views = new java.util.ArrayList<>();
        for (livekit.LivekitModels.ParticipantInfo info : response.body()) {
            boolean video = info.getTracksList().stream()
                    .anyMatch(t -> t.getType() == livekit.LivekitModels.TrackType.VIDEO);
            views.add(new ParticipantView(info.getIdentity(), video));
        }
        return views;
    }

    Document startParticipantEgress(String roomName, String identity, LivekitEgress.EncodedFileOutput output)
            throws IOException {
        return body(egress().startParticipantEgress(roomName, identity,
                new EncodedOutputs(output, null, null, null)).execute(), "LIVEKIT_START_RECORDING_FAILED");
    }

    Document startCompositeEgress(String roomName, LivekitEgress.EncodedFileOutput output, String layout,
                                  boolean audioOnly) throws IOException {
        return body(egress().startRoomCompositeEgress(roomName, new EncodedOutputs(output, null, null, null),
                layout, null, null, audioOnly, false, "").execute(), "LIVEKIT_START_RECORDING_FAILED");
    }

    @Override
    public Document startRecording(String roomName, String sessionId, boolean isVideo,
                                   String consultantIdentity, String userIdentity) {
        if (!isVideo) return startRecording(roomName, sessionId, false);
        requireReady();
        requireS3();
        required(roomName, "ROOM_NAME_REQUIRED");
        LivekitEgress.S3Upload destination = LivekitEgress.S3Upload.newBuilder()
                .setAccessKey(s3AccessKey).setSecret(s3Secret).setRegion(s3Region)
                .setBucket(s3Bucket).build();
        String prefix = sessionId == null || sessionId.isEmpty() ? roomName : sessionId;
        String extension = isVideo ? "mp4" : "ogg";
        LivekitEgress.EncodedFileType fileType = isVideo
                ? LivekitEgress.EncodedFileType.MP4 : LivekitEgress.EncodedFileType.OGG;
        String path = "recordings/" + prefix + "-" + System.currentTimeMillis() + "." + extension;
        LivekitEgress.EncodedFileOutput output = LivekitEgress.EncodedFileOutput.newBuilder()
                .setFileType(fileType).setFilepath(path).setDisableManifest(true)
                .setS3(destination).build();
        try {
            // video call (Node 554e0d9): participant egress -> composite grid -> audio-only
            String target = consultantIdentity;
            try {
                target = pickEgressIdentity(listParticipants(roomName), consultantIdentity, userIdentity);
            } catch (IOException | RuntimeException listFailure) {
                log.warn("LiveKit could not list room participants before egress: {}", listFailure.getMessage());
            }
            if (target != null && !target.isEmpty()) {
                try {
                    return startParticipantEgress(roomName, target, output);
                } catch (IOException | RuntimeException participantFailure) {
                    log.warn("LiveKit participant video egress failed: {}", participantFailure.getMessage());
                }
            }
            try {
                return startCompositeEgress(roomName, output, "grid", false);
            } catch (IOException | RuntimeException compositeFailure) {
                log.warn("LiveKit room composite video egress failed: {}", compositeFailure.getMessage());
            }
            log.warn("LiveKit all video egress methods failed, falling back to audio-only egress");
            LivekitEgress.EncodedFileOutput audioOutput = LivekitEgress.EncodedFileOutput.newBuilder()
                    .setFileType(LivekitEgress.EncodedFileType.OGG)
                    .setFilepath("recordings/" + prefix + "-" + System.currentTimeMillis() + ".ogg")
                    .setDisableManifest(true).setS3(destination).build();
            return startCompositeEgress(roomName, audioOutput, "", true);
        } catch (IOException failure) {
            throw new IllegalStateException("LIVEKIT_START_RECORDING_FAILED", failure);
        }
    }

    @Override
    public Document stopRecording(String egressId) {
        requireReady();
        if (egressId == null || egressId.isEmpty()) return null;
        try {
            Response<LivekitEgress.EgressInfo> response = egress().stopEgress(egressId).execute();
            if (!response.isSuccessful() && isAlreadyStopped(response)) return completed(egressId);
            return body(response, "LIVEKIT_STOP_RECORDING_FAILED");
        } catch (IOException failure) {
            if (completionMessage(failure.getMessage())) return completed(egressId);
            throw new IllegalStateException("LIVEKIT_STOP_RECORDING_FAILED", failure);
        }
    }

    @Override
    public List<Document> activeRecordings(String roomName) {
        requireReady();
        try {
            Response<List<LivekitEgress.EgressInfo>> response = egress()
                    .listEgress(roomName == null ? "" : roomName, "", true).execute();
            if (!response.isSuccessful() || response.body() == null) {
                throw new IllegalStateException("LIVEKIT_LIST_RECORDINGS_FAILED_HTTP_" + response.code());
            }
            return response.body().stream().map(this::document).toList();
        } catch (IOException failure) {
            throw new IllegalStateException("LIVEKIT_LIST_RECORDINGS_FAILED", failure);
        }
    }

    @Override
    public boolean isReady() {
        return !closed && enabled && !serverUrl.isBlank() && !apiKey.isBlank() && !apiSecret.isBlank();
    }

    synchronized EgressServiceClient egress() {
        requireReady();
        if (egressClient == null) {
            String httpUrl = serverUrl.replaceFirst("^wss://", "https://")
                    .replaceFirst("^ws://", "http://");
            egressHttpClient = newEgressHttpClient();
            try {
                egressClient = EgressServiceClient.createClient(httpUrl, apiKey, apiSecret,
                        () -> egressHttpClient);
            } catch (RuntimeException failure) {
                egressHttpClient.dispatcher().executorService().shutdown();
                egressHttpClient.connectionPool().evictAll();
                egressHttpClient = null;
                throw failure;
            }
        }
        return egressClient;
    }

    OkHttpClient newEgressHttpClient() {
        // Node Twirp uses a 60-second request deadline. Do not retry side-effecting POSTs opaquely.
        return new OkHttpClient.Builder().callTimeout(Duration.ofSeconds(60))
                .connectTimeout(Duration.ofSeconds(60)).readTimeout(Duration.ofSeconds(60))
                .writeTimeout(Duration.ofSeconds(60)).retryOnConnectionFailure(false).build();
    }

    @Override
    @PreDestroy
    public synchronized void close() {
        closed = true;
        if (egressHttpClient != null) {
            egressHttpClient.dispatcher().cancelAll();
            egressHttpClient.dispatcher().executorService().shutdown();
            egressHttpClient.connectionPool().evictAll();
        }
    }

    private static Document completed(String id) {
        return new Document("egressId", id).append("status", "EGRESS_COMPLETE");
    }

    private static boolean completionMessage(String message) {
        return message != null && (message.contains("EGRESS_COMPLETE")
                || message.contains("cannot be stopped") || message.contains("no response from servers"));
    }

    private static boolean isAlreadyStopped(Response<?> response) throws IOException {
        try (ResponseBody error = response.errorBody()) {
            if (response.code() == 412) return true;
            if (error == null) return false;
            // This is only a parser bound: Retrofit has already buffered the error body.
            byte[] bytes = error.byteStream().readNBytes(MAX_ERROR_BYTES + 1);
            if (bytes.length > MAX_ERROR_BYTES) return false;
            String raw = new String(bytes, java.nio.charset.StandardCharsets.UTF_8);
            if (raw.startsWith("\uFEFF")) raw = raw.substring(1);
            // The source SDK tests the exact Content-Type string, including absence of charset.
            if (!"application/json".equals(response.headers().get("Content-Type"))) {
                return completionMessage(raw);
            }
            try {
                JsonNode parsed = ERROR_JSON.readTree(raw);
                if (parsed == null || !parsed.isObject()) return false;
                return (parsed.path("code").isTextual()
                        && "failed_precondition".equals(parsed.path("code").textValue()))
                        || (parsed.has("msg") && completionMessage(errorMessageString(parsed.get("msg"))));
            } catch (com.fasterxml.jackson.core.JsonProcessingException malformed) {
                return false; // Node keeps its default error message after JSON parse failure.
            }
        }
    }

    private static String errorMessageString(JsonNode message) {
        if (message == null || message.isNull()) return "null";
        if (message.isObject()) return "[object Object]";
        if (message.isArray()) {
            List<String> items = new java.util.ArrayList<>();
            message.forEach(item -> items.add(item == null || item.isNull() ? "" : errorMessageString(item)));
            return String.join(",", items);
        }
        return message.asText();
    }

    private Document body(Response<LivekitEgress.EgressInfo> response, String error) {
        if (!response.isSuccessful() || response.body() == null) {
            throw new IllegalStateException(error + "_HTTP_" + response.code());
        }
        return document(response.body());
    }

    private Document document(LivekitEgress.EgressInfo info) {
        return LiveKitEgressProjection.document(info);
    }

    private void requireReady() {
        if (!isReady()) throw new IllegalStateException("LIVEKIT_NOT_CONFIGURED");
    }

    private void requireS3() {
        if (s3AccessKey.isBlank() || s3Secret.isBlank() || s3Region.isBlank() || s3Bucket.isBlank()) {
            throw new IllegalStateException("LIVEKIT_EGRESS_S3_NOT_CONFIGURED");
        }
    }

    private void required(String input, String error) {
        if (input == null || input.isBlank()) throw new IllegalArgumentException(error);
    }

    private static String value(String input) { return input == null ? "" : input.trim(); }
}
