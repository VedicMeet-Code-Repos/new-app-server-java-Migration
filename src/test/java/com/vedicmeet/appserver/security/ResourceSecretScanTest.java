package com.vedicmeet.appserver.security;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Fails the build if any file under {@code src/main/resources} contains a literal
 * production credential. This guards the packaged resources against the four
 * highest-signal secret shapes:
 * <ul>
 *   <li>a MongoDB connection string with an inline password
 *       ({@code mongodb(+srv)://user:pass@host});</li>
 *   <li>an AWS access-key id ({@code AKIA...});</li>
 *   <li>a Razorpay live key ({@code rzp_live_...});</li>
 *   <li>a PEM private key block ({@code -----BEGIN ... PRIVATE KEY-----}).</li>
 * </ul>
 *
 * Real values must come from environment variables / AWS Secrets Manager at
 * runtime (see application-prod.yml.example). Placeholders like
 * {@code ${MONGO_URI:}} do not match and are allowed.
 *
 * This is a plain JUnit 5 test (no Spring context) so it runs fast and offline.
 */
class ResourceSecretScanTest {

    /** Pattern name -> matcher. Names only ever appear in failure output; never a value. */
    private static final Map<String, Pattern> PATTERNS = new LinkedHashMap<>();
    static {
        PATTERNS.put("MONGO_INLINE_PASSWORD",
                Pattern.compile("mongodb(\\+srv)?://[^\\s:/@]+:[^\\s@]+@", Pattern.CASE_INSENSITIVE));
        PATTERNS.put("AWS_AKIA_ACCESS_KEY", Pattern.compile("AKIA[0-9A-Z]{16}"));
        PATTERNS.put("RAZORPAY_LIVE_KEY", Pattern.compile("rzp_live_[0-9A-Za-z]+"));
        PATTERNS.put("PEM_PRIVATE_KEY", Pattern.compile("-----BEGIN [A-Z0-9 ]*PRIVATE KEY-----"));
    }

    private static Path resolveResourcesDir() {
        // Surefire's working directory is the module root, so this resolves there.
        Path primary = Paths.get("src", "main", "resources");
        if (Files.isDirectory(primary)) {
            return primary;
        }
        // Fallback: locate the module root by walking up from the test-class location.
        try {
            Path here = Paths.get(ResourceSecretScanTest.class
                    .getProtectionDomain().getCodeSource().getLocation().toURI());
            for (Path p = here; p != null; p = p.getParent()) {
                Path candidate = p.resolve(Paths.get("src", "main", "resources"));
                if (Files.isDirectory(candidate)) {
                    return candidate;
                }
            }
        } catch (Exception ignored) {
            // fall through to the assertion below
        }
        return primary;
    }

    @Test
    void mainResourcesContainNoLiteralSecrets() throws IOException {
        Path resources = resolveResourcesDir();
        assertTrue(Files.isDirectory(resources),
                "src/main/resources must exist to scan for secrets (resolved: "
                        + resources.toAbsolutePath() + ")");

        List<String> violations = new ArrayList<>();
        int[] filesScanned = {0};

        try (Stream<Path> walk = Files.walk(resources)) {
            for (Path file : (Iterable<Path>) walk.filter(Files::isRegularFile)::iterator) {
                filesScanned[0]++;
                byte[] raw = Files.readAllBytes(file);
                // Decode leniently so a stray binary resource never throws.
                String text = new String(raw, StandardCharsets.UTF_8);
                String[] lines = text.split("\n", -1);
                for (int i = 0; i < lines.length; i++) {
                    for (Map.Entry<String, Pattern> e : PATTERNS.entrySet()) {
                        if (e.getValue().matcher(lines[i]).find()) {
                            // Report the location and the KIND of secret only — never the value.
                            violations.add(e.getKey() + "  " + resources.relativize(file) + ":" + (i + 1));
                        }
                    }
                }
            }
        }

        // Guard against a silent pass if the directory resolved but was empty/wrong.
        assertTrue(filesScanned[0] > 0,
                "Expected to scan at least one file under " + resources.toAbsolutePath());

        assertTrue(violations.isEmpty(),
                "Literal secret(s) found in src/main/resources — move them to env vars / Secrets Manager:\n  "
                        + String.join("\n  ", violations));
    }
}
