package com.vedicmeet.appserver.media;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageReadParam;
import javax.imageio.ImageReader;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageInputStream;
import javax.imageio.stream.MemoryCacheImageOutputStream;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Iterator;
import java.util.Set;

/** Node sharp.resize({width:1280}).jpeg({quality:70}) semantic replacement, not byte-identical libvips. */
final class LegacyImageProcessor {
    private static final Set<String> COMPRESSED = Set.of(".jpg", ".jpeg", ".png", ".webp");
    static byte[] prepare(byte[] bytes, String extension, long maximumPixels) throws IOException {
        // The production helper's extension comparison is case-sensitive.
        if (!COMPRESSED.contains(extension)) return bytes;
        try (ImageInputStream input = ImageIO.createImageInputStream(new ByteArrayInputStream(bytes))) {
            Iterator<ImageReader> readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) throw new IOException("Unsupported or corrupt image");
            ImageReader reader = readers.next();
            try {
                reader.setInput(input, true, true);
                int width = reader.getWidth(0), height = reader.getHeight(0);
                long pixels = (long) width * height;
                if (width <= 0 || height <= 0 || pixels > maximumPixels) throw new IOException("Image pixel limit exceeded");
                long targetHeightLong = Math.max(1L, Math.round(height * (1280.0 / width)));
                if (targetHeightLong > Integer.MAX_VALUE || 1280L * targetHeightLong > maximumPixels) throw new IOException("Resized image pixel limit exceeded");
                int targetHeight = (int) targetHeightLong;
                BufferedImage source = reader.read(0, new ImageReadParam());
                BufferedImage target = new BufferedImage(1280, targetHeight, BufferedImage.TYPE_INT_RGB);
                Graphics2D graphics = target.createGraphics();
                try {
                    graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
                    graphics.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
                    graphics.drawImage(source, 0, 0, 1280, targetHeight, null);
                } finally { graphics.dispose(); }
                Iterator<ImageWriter> writers = ImageIO.getImageWritersByFormatName("jpeg");
                if (!writers.hasNext()) throw new IOException("JPEG codec is unavailable");
                ImageWriter writer = writers.next();
                ByteArrayOutputStream encoded = new ByteArrayOutputStream();
                try (MemoryCacheImageOutputStream output = new MemoryCacheImageOutputStream(encoded)) {
                    writer.setOutput(output);
                    ImageWriteParam options = writer.getDefaultWriteParam();
                    options.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
                    options.setCompressionQuality(.70f);
                    writer.write(null, new IIOImage(target, null, null), options);
                    output.flush();
                } finally { writer.dispose(); }
                return encoded.toByteArray();
            } finally { reader.dispose(); }
        }
    }
}
