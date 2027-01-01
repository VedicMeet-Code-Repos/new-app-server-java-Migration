package com.vedicmeet.appserver.media;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class MediaUploadBoundaryTest {
    @Test void incompleteLegacyCredentialsDoNotSilentlyFallBackToAnotherIamPrincipal() {
        assertThrows(IllegalStateException.class, () -> new MediaUploadService("test-only-key", "", "ap-south-1", "test-bucket", "Vedic_Meet").credentialsProvider());
    }
    @Test void reportedOversizedFileIsRejectedBeforeLoadingItOrContactingS3() {
        S3Client s3 = mock(S3Client.class);
        var service = new MediaUploadService("ap-south-1", "test-bucket", "Vedic_Meet", s3);
        MockMultipartFile file = new MockMultipartFile("profileImage", "sample.png", "image/png", new byte[]{1}) {
            @Override public long getSize() { return 10485761; }
            @Override public byte[] getBytes() { throw new AssertionError("Oversized bytes must not be loaded"); }
        };
        assertThrows(IllegalArgumentException.class, () -> service.upload(file, "general")); verifyNoInteractions(s3);
    }
    @Test void routeSpecificLimitAllowsVideoLargerThanTheSharedDefault() {
        S3Client s3 = mock(S3Client.class);
        var service = new MediaUploadService("ap-south-1", "test-bucket", "Vedic_Meet", s3);
        MockMultipartFile file = new MockMultipartFile("exploreMedia", "clip.mp4", "video/mp4", new byte[]{1}) {
            @Override public long getSize() { return 11L * 1024 * 1024; }
        };

        assertTrue(service.upload(file, "explore", 40L * 1024 * 1024).startsWith("Vedic_Meet/explore/"));
        verify(s3).putObject(any(PutObjectRequest.class), any(RequestBody.class));
    }
    @Test void decodedPixelGuardRunsBeforeRasterAllocation() throws Exception {
        byte[] png = png();
        assertThrows(java.io.IOException.class, () -> LegacyImageProcessor.prepare(png, ".png", 3));
    }
    @Test void legacyUppercaseExtensionDoesNotTriggerTheLowercaseCompressionBranch() throws Exception {
        byte[] png = png(); assertSame(png, LegacyImageProcessor.prepare(png, ".PNG", 40000000));
    }
    private byte[] png() throws Exception {
        ByteArrayOutputStream encoded = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(2, 2, BufferedImage.TYPE_INT_RGB), "png", encoded);
        return encoded.toByteArray();
    }
}
