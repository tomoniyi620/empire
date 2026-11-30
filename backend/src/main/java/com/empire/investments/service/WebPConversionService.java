package com.empire.investments.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.concurrent.TimeUnit;

@Slf4j
@Service
public class WebPConversionService {

    private static final Set<String> CONVERTIBLE_TYPES = Set.of(
            "image/jpeg", "image/png", "image/gif"
    );

    @Value("${app.webp.quality:80}")
    private int quality;

    @Value("${app.webp.cwebp-path:cwebp}")
    private String cwebpPath;

    public boolean isConvertible(String mimeType) {
        return mimeType != null && CONVERTIBLE_TYPES.contains(mimeType);
    }

    /**
     * Converts the given image file to WebP format using cwebp.
     * Returns the path to the new .webp file, or null if conversion failed.
     * The original file is deleted on success.
     */
    public Path convertToWebP(Path sourceFile) throws IOException {
        String sourceName = sourceFile.getFileName().toString();
        String webpName = sourceName.replaceAll("\\.[^.]+$", ".webp");
        Path webpFile = sourceFile.getParent().resolve(webpName);

        try {
            ProcessBuilder pb = new ProcessBuilder(
                    cwebpPath, "-q", String.valueOf(quality),
                    sourceFile.toAbsolutePath().toString(),
                    "-o", webpFile.toAbsolutePath().toString()
            );
            pb.redirectErrorStream(true);
            Process process = pb.start();

            boolean finished = process.waitFor(30, TimeUnit.SECONDS);
            if (!finished) {
                process.destroyForcibly();
                log.error("cwebp timed out converting: {}", sourceName);
                return null;
            }

            if (process.exitValue() != 0) {
                String output = new String(process.getInputStream().readAllBytes());
                log.error("cwebp failed for {}: {}", sourceName, output);
                return null;
            }

            // Delete original file after successful conversion
            Files.deleteIfExists(sourceFile);
            log.info("Converted {} to WebP ({} bytes)", sourceName, Files.size(webpFile));
            return webpFile;

        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            log.error("WebP conversion interrupted for: {}", sourceName);
            return null;
        }
    }
}
