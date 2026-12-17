package com.vedicmeet.appserver.media;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.mock.web.MockMultipartFile;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class SupportAudioNodeParityTest {
    @ParameterizedTest
    @ValueSource(strings = {"voice.m4a", "voice.M4A", "voice.mp4", "voice.MP4"})
    void supportAudioUploadsConvertedMp3BytesAndContentType(String name) throws Exception {
        S3Client s3 = mock(S3Client.class);
        SupportAudioTranscoder audio = mock(SupportAudioTranscoder.class);
        byte[] source = {1, 2};
        byte[] mp3 = {73, 68, 51, 3};
        when(audio.convert(eq(source), anyString(), eq(10485760L))).thenReturn(mp3);
        MediaUploadService service = new MediaUploadService("ap-south-1", "test-bucket", "Vedic_Meet", s3, audio);

        String key = service.upload(new MockMultipartFile("file", name, "audio/mp4", source), "support/chat");

        assertTrue(key.startsWith("Vedic_Meet/support/chat/"));
        assertTrue(key.endsWith(".mp3"));
        assertUpload(s3, key, "audio/mpeg", mp3);
    }

    @Test
    void failedConversionExplicitlyFallsBackToTheOriginalFileLikeNode() throws Exception {
        S3Client s3 = mock(S3Client.class);
        SupportAudioTranscoder audio = mock(SupportAudioTranscoder.class);
        byte[] source = {1, 2};
        when(audio.convert(any(), anyString(), anyLong())).thenThrow(new IOException("test conversion failure"));
        MediaUploadService service = new MediaUploadService("ap-south-1", "test-bucket", "Vedic_Meet", s3, audio);

        String key = service.upload(new MockMultipartFile("file", "voice.m4a", "audio/mp4", source), "support/chat");

        assertTrue(key.endsWith(".m4a"));
        assertUpload(s3, key, "audio/mp4", source);
    }

    @Test
    void nonSupportVideoIsNeverTranscoded() throws Exception {
        S3Client s3 = mock(S3Client.class);
        SupportAudioTranscoder audio = mock(SupportAudioTranscoder.class);
        MediaUploadService service = new MediaUploadService("ap-south-1", "test-bucket", "Vedic_Meet", s3, audio);
        byte[] source = {1, 2};

        String key = service.upload(new MockMultipartFile("file", "video.mp4", "video/mp4", source), "general");

        verifyNoInteractions(audio);
        assertTrue(key.endsWith(".mp4"));
        assertUpload(s3, key, "video/mp4", source);
    }

    @ParameterizedTest
    @ValueSource(strings = {".m4a", ".MP4"})
    void converterUsesTheNodeCodecSettingsAndCleansOnlyItsOwnTemporaryFiles(String extension) throws Exception {
        SupportAudioTranscoder audio = spy(new SupportAudioTranscoder("test-only-ffmpeg"));
        Process child = mock(Process.class);
        when(child.waitFor(30, TimeUnit.SECONDS)).thenReturn(true);
        when(child.exitValue()).thenReturn(0);
        AtomicReference<List<String>> captured = new AtomicReference<>();
        byte[] source = {1, 2};
        byte[] converted = {73, 68, 51};
        doAnswer(invocation -> {
            List<String> command = invocation.getArgument(0);
            captured.set(List.copyOf(command));
            int inputIndex = command.indexOf("-i") + 1;
            assertArrayEquals(source, Files.readAllBytes(Path.of(command.get(inputIndex))));
            Files.write(Path.of(command.get(command.size() - 1)), converted);
            return child;
        }).when(audio).start(anyList());

        assertArrayEquals(converted, audio.convert(source, extension, 1024));

        List<String> command = captured.get();
        int inputIndex = command.indexOf("-i") + 1;
        Path input = Path.of(command.get(inputIndex));
        Path output = Path.of(command.get(command.size() - 1));
        assertEquals(".MP4".equals(extension), command.contains("-vn"));
        assertEquals(List.of("-acodec", "libmp3lame", "-b:a", "128k", "-ac", "2", "-ar", "44100",
                        "-f", "mp3", "-fs", "1025", output.toString()),
                command.subList(command.indexOf("-acodec"), command.size()));
        assertFalse(Files.exists(input));
        assertFalse(Files.exists(output));
        assertFalse(Files.exists(input.getParent()));
    }

    @Test
    void timeoutKillsOnlyTheStartedChildAndRemovesItsTemporaryDirectory() throws Exception {
        SupportAudioTranscoder audio = spy(new SupportAudioTranscoder("test-only-ffmpeg"));
        Process child = mock(Process.class);
        AtomicReference<Path> input = new AtomicReference<>();
        doAnswer(invocation -> {
            List<String> command = invocation.getArgument(0);
            input.set(Path.of(command.get(command.indexOf("-i") + 1)));
            return child;
        }).when(audio).start(anyList());

        assertEquals("SUPPORT_AUDIO_TRANSCODE_TIMEOUT", assertThrows(IOException.class,
                () -> audio.convert(new byte[]{1, 2}, ".m4a", 1024)).getMessage());

        verify(child).destroyForcibly();
        assertFalse(Files.exists(input.get().getParent()));
    }

    private static void assertUpload(S3Client s3, String key, String contentType, byte[] bytes) throws IOException {
        var request = ArgumentCaptor.forClass(PutObjectRequest.class);
        var body = ArgumentCaptor.forClass(RequestBody.class);
        verify(s3).putObject(request.capture(), body.capture());
        assertEquals(key, request.getValue().key());
        assertEquals(contentType, request.getValue().contentType());
        try (var stream = body.getValue().contentStreamProvider().newStream()) {
            assertArrayEquals(bytes, stream.readAllBytes());
        }
    }
}
