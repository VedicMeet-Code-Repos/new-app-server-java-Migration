package com.vedicmeet.appserver.media;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/** Node support/chat conversion: MP3, libmp3lame, 128k, stereo, 44100 Hz. */
@Component
public class SupportAudioTranscoder {
    private static final Logger log = LoggerFactory.getLogger(SupportAudioTranscoder.class);
    private final String executable;

    public SupportAudioTranscoder(@Value("${vedicmeet.media.ffmpeg-path:}") String executable) {
        this.executable = executable;
    }

    public byte[] convert(byte[] inputBytes, String extension, long maximumBytes) throws IOException {
        if (executable == null || executable.isBlank()) {
            throw new IllegalStateException("SUPPORT_AUDIO_TRANSCODER_NOT_CONFIGURED");
        }
        Path directory = Files.createTempDirectory("vedicmeet-support-audio-");
        Path input = directory.resolve("input" + (".mp4".equalsIgnoreCase(extension) ? ".mp4" : ".m4a"));
        Path output = directory.resolve("output.mp3");
        Process process = null;
        try {
            Files.write(input, inputBytes);
            List<String> command = new ArrayList<>(List.of(executable, "-nostdin", "-y", "-hide_banner",
                    "-loglevel", "error", "-i", input.toString()));
            if (".mp4".equalsIgnoreCase(extension)) command.add("-vn");
            command.addAll(List.of("-acodec", "libmp3lame", "-b:a", "128k", "-ac", "2", "-ar", "44100",
                    "-f", "mp3", "-fs", Long.toString(maximumBytes + 1), output.toString()));
            process = start(command);
            if (!process.waitFor(30, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                process.waitFor(5, TimeUnit.SECONDS);
                throw new IOException("SUPPORT_AUDIO_TRANSCODE_TIMEOUT");
            }
            if (process.exitValue() != 0 || !Files.isRegularFile(output)) {
                throw new IOException("SUPPORT_AUDIO_TRANSCODE_FAILED");
            }
            long size = Files.size(output);
            if (size == 0 || size > maximumBytes) throw new IOException("SUPPORT_AUDIO_TRANSCODE_SIZE_INVALID");
            return Files.readAllBytes(output);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IOException("SUPPORT_AUDIO_TRANSCODE_INTERRUPTED");
        } finally {
            if (process != null && process.isAlive()) process.destroyForcibly();
            for (Path path : List.of(output, input, directory)) {
                try {
                    Files.deleteIfExists(path);
                } catch (IOException cleanup) {
                    log.warn("Support audio temporary-file cleanup failed: {}", cleanup.getClass().getSimpleName());
                }
            }
        }
    }

    Process start(List<String> command) throws IOException {
        return new ProcessBuilder(command).redirectOutput(ProcessBuilder.Redirect.DISCARD)
                .redirectError(ProcessBuilder.Redirect.DISCARD).start();
    }
}
