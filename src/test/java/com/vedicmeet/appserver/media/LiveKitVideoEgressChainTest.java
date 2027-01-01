package com.vedicmeet.appserver.media;

import livekit.LivekitEgress;
import org.bson.Document;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import static com.vedicmeet.appserver.media.LiveKitServerProvider.ParticipantView;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** Node 554e0d9 video egress: participant egress, then room composite grid, then audio-only. */
class LiveKitVideoEgressChainTest {

    private static ParticipantView p(String id, boolean video) {
        return new ParticipantView(id, video);
    }

    @Test
    void theParticipantPublishingVideoWins() {
        assertEquals("u1", LiveKitServerProvider.pickEgressIdentity(
                List.of(p("EG_bot", true), p("c1", false), p("u1", true)), "c1", "u1"));
    }

    @Test
    void withoutVideoTheConsultantThenTheUserThenTheFirstRealParticipantIsRecorded() {
        assertEquals("c1", LiveKitServerProvider.pickEgressIdentity(List.of(p("u1", false), p("c1", false)), "c1", "u1"));
        assertEquals("u1", LiveKitServerProvider.pickEgressIdentity(List.of(p("EG_x", false), p("u1", false)), "c1", "u1"));
        assertEquals("other", LiveKitServerProvider.pickEgressIdentity(List.of(p("EG_x", false), p("other", false)), "c1", "u1"));
        assertEquals("c1", LiveKitServerProvider.pickEgressIdentity(List.of(p("EG_x", false)), "c1", "u1"));
    }

    @Test
    void noParticipantsKeepTheConsultantIdentity() {
        assertEquals("c1", LiveKitServerProvider.pickEgressIdentity(List.of(), "c1", "u1"));
        assertNull(LiveKitServerProvider.pickEgressIdentity(null, null, "u1"));
    }

    /** A provider whose three LiveKit calls are scripted. */
    private static final class Scripted extends LiveKitServerProvider {
        final List<String> calls = new ArrayList<>();
        boolean participantFails, compositeFails, listFails;

        Scripted() {
            super(true, "wss://lk.example", "key", "secret", 1, "ak", "sk", "ap-south-1", "bucket");
        }

        @Override
        List<ParticipantView> listParticipants(String roomName) {
            calls.add("list");
            if (listFails) throw new IllegalStateException("list failed");
            return List.of(p("c1", true));
        }

        @Override
        Document startParticipantEgress(String roomName, String identity, LivekitEgress.EncodedFileOutput output) {
            calls.add("participant:" + identity + ":" + output.getFileType());
            if (participantFails) throw new IllegalStateException("participant failed");
            return new Document("egressId", "participant");
        }

        @Override
        Document startCompositeEgress(String roomName, LivekitEgress.EncodedFileOutput output, String layout,
                                      boolean audioOnly) throws IOException {
            calls.add("composite:" + layout + ":" + audioOnly + ":" + output.getFileType());
            if (compositeFails && !audioOnly) throw new IOException("composite failed");
            return new Document("egressId", audioOnly ? "audio" : "composite");
        }
    }

    /** Node livekit.js: AWS_REGION || 'ap-south-1' and AWS_S3_BUCKET || 'vedicmeet-recordings'. */
    @Test
    void anUnsetRegionAndBucketUseTheNodeRecordingDefaults() {
        List<LivekitEgress.EncodedFileOutput> outputs = new ArrayList<>();
        LiveKitServerProvider provider = new LiveKitServerProvider(true, "wss://lk.example", "key", "secret", 1,
                "ak", "sk", "", "") {
            @Override
            List<ParticipantView> listParticipants(String roomName) { return List.of(p("c1", true)); }

            @Override
            Document startParticipantEgress(String roomName, String identity, LivekitEgress.EncodedFileOutput output) {
                outputs.add(output);
                return new Document("egressId", "participant");
            }
        };
        provider.startRecording("room", "S1", true, "c1", "u1");
        assertEquals("ap-south-1", outputs.get(0).getS3().getRegion());
        assertEquals("vedicmeet-recordings", outputs.get(0).getS3().getBucket());
        assertEquals(true, outputs.get(0).getFilepath().matches("recordings/S1-\\d+\\.mp4"));
    }

    @Test
    void aVideoRecordingStartsParticipantEgressFirst() {
        Scripted provider = new Scripted();
        assertEquals("participant", provider.startRecording("room", "S1", true, "c1", "u1").get("egressId"));
        assertEquals(List.of("list", "participant:c1:MP4"), provider.calls);
    }

    @Test
    void whenParticipantEgressFailsTheRoomCompositeGridIsTried() {
        Scripted provider = new Scripted();
        provider.participantFails = true;
        assertEquals("composite", provider.startRecording("room", "S1", true, "c1", "u1").get("egressId"));
        assertEquals("composite:grid:false:MP4", provider.calls.get(provider.calls.size() - 1));
    }

    @Test
    void whenEverythingFailsItFallsBackToAudioOnlyOgg() {
        Scripted provider = new Scripted();
        provider.participantFails = true;
        provider.compositeFails = true;
        assertEquals("audio", provider.startRecording("room", "S1", true, "c1", "u1").get("egressId"));
        assertEquals("composite::true:OGG", provider.calls.get(provider.calls.size() - 1));
    }

    @Test
    void aFailedParticipantListStillRecordsTheConsultant() {
        Scripted provider = new Scripted();
        provider.listFails = true;
        assertEquals("participant", provider.startRecording("room", "S1", true, "c1", "u1").get("egressId"));
        assertEquals("participant:c1:MP4", provider.calls.get(1));
    }

    @Test
    void theInterfaceDefaultFallsBackToTheThreeArgumentCall() {
        LiveKitProvider plain = new LiveKitProvider() {
            public java.util.Map<String, Object> participantToken(String r, String i, boolean c) { return null; }
            public Document startAudioRecording(String r) { return null; }
            public Document startRecording(String r, String s, boolean v) { return new Document("viaThree", v); }
            public Document stopRecording(String e) { return null; }
            public List<Document> activeRecordings(String r) { return List.of(); }
            public boolean isReady() { return true; }
        };
        assertEquals(true, plain.startRecording("room", "S", true, "c", "u").get("viaThree"));
        assertEquals(false, plain.startRecording("r", "s", false, null, null).get("viaThree"));
    }
}
