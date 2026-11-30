package com.empire.investments.service;

import com.empire.investments.model.MediaFile;
import com.empire.investments.model.PortfolioItem;
import com.empire.investments.model.SiteContent;
import com.empire.investments.repository.MediaFileRepository;
import com.empire.investments.repository.PortfolioItemRepository;
import com.empire.investments.repository.SiteContentRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Slf4j
@Component
@RequiredArgsConstructor
public class WebPMigrationRunner {

    private final MediaFileRepository mediaFileRepository;
    private final PortfolioItemRepository portfolioItemRepository;
    private final SiteContentRepository siteContentRepository;
    private final WebPConversionService webPConversionService;
    private final R2StorageService r2StorageService;

    @Value("${app.upload.dir:./uploads}")
    private String uploadDir;

    @EventListener(ApplicationReadyEvent.class)
    @Transactional
    public void migrateExistingImages() {
        Path markerFile = Paths.get(uploadDir, ".r2-url-rewrite-done");
        if (Files.exists(markerFile)) {
            return;
        }

        log.info("Starting one-time R2 migration of existing images...");

        // Build mapping of old URLs to new R2 URLs from already-migrated media files
        Map<String, String> urlMapping = new HashMap<>();
        List<MediaFile> allMedia = mediaFileRepository.findAll();
        int migrated = 0;

        for (MediaFile media : allMedia) {
            try {
                if (media.getFilePath().startsWith("empire/media/")) {
                    // Already on R2 — record all possible old URL variants for rewriting
                    String webpFilename = media.getFilename();
                    urlMapping.put("/uploads/" + webpFilename, media.getPublicUrl());
                    // Also map the pre-conversion filename (replace .webp with common extensions)
                    String baseName = webpFilename.replaceAll("\\.[^.]+$", "");
                    for (String ext : List.of(".jpg", ".jpeg", ".png", ".gif")) {
                        urlMapping.put("/uploads/" + baseName + ext, media.getPublicUrl());
                    }
                    continue;
                }

                Path sourcePath = Paths.get(media.getFilePath());
                if (!Files.exists(sourcePath)) {
                    log.warn("File not found, skipping: {}", sourcePath);
                    continue;
                }

                // Remember old URL before conversion
                String oldFilename = media.getFilename();
                String oldLocalUrl = "/uploads/" + oldFilename;

                String mimeType = media.getMimeType();
                String filename = media.getFilename();

                if (webPConversionService.isConvertible(mimeType)) {
                    Path webpPath = webPConversionService.convertToWebP(sourcePath);
                    if (webpPath != null) {
                        sourcePath = webpPath;
                        filename = webpPath.getFileName().toString();
                        mimeType = "image/webp";
                    }
                }

                String r2Key = "empire/media/" + filename;
                String newPublicUrl = r2StorageService.upload(sourcePath, r2Key, mimeType);

                media.setFilename(filename);
                media.setFilePath(r2Key);
                media.setPublicUrl(newPublicUrl);
                media.setMimeType(mimeType);
                media.setFileSize(Files.size(sourcePath));
                mediaFileRepository.save(media);

                Files.deleteIfExists(sourcePath);
                migrated++;

                // Map both old filename URL and new filename URL
                urlMapping.put(oldLocalUrl, newPublicUrl);
                if (!oldFilename.equals(filename)) {
                    urlMapping.put("/uploads/" + filename, newPublicUrl);
                }
            } catch (IOException e) {
                log.error("Failed to migrate {}: {}", media.getOriginalName(), e.getMessage());
            }
        }

        // Rewrite image URLs in SiteContent
        rewriteSiteContentUrls(urlMapping);

        // Rewrite image URLs in PortfolioItems
        rewritePortfolioUrls(urlMapping);

        try {
            Files.createDirectories(Paths.get(uploadDir));
            Files.writeString(markerFile, "Migration completed. " + migrated + " files migrated to R2.");
        } catch (IOException e) {
            log.error("Failed to write migration marker file", e);
        }

        log.info("R2 migration complete. Migrated {} media files, rewrote URLs in content tables.", migrated);
    }

    private void rewriteSiteContentUrls(Map<String, String> urlMapping) {
        List<SiteContent> imageContents = siteContentRepository.findAll().stream()
                .filter(c -> c.getValue() != null && c.getValue().startsWith("/uploads/"))
                .toList();

        for (SiteContent content : imageContents) {
            String newUrl = urlMapping.get(content.getValue());
            if (newUrl != null) {
                content.setValue(newUrl);
                siteContentRepository.save(content);
                log.info("Rewrote SiteContent [{}/{}]: {}", content.getSection(), content.getContentKey(), newUrl);
            }
        }
    }

    private void rewritePortfolioUrls(Map<String, String> urlMapping) {
        List<PortfolioItem> items = portfolioItemRepository.findAll();

        for (PortfolioItem item : items) {
            boolean changed = false;

            if (item.getBeforeImage() != null && urlMapping.containsKey(item.getBeforeImage())) {
                item.setBeforeImage(urlMapping.get(item.getBeforeImage()));
                changed = true;
            }
            if (item.getAfterImage() != null && urlMapping.containsKey(item.getAfterImage())) {
                item.setAfterImage(urlMapping.get(item.getAfterImage()));
                changed = true;
            }
            if (item.getBeforeImages() != null) {
                List<String> rewritten = item.getBeforeImages().stream()
                        .map(url -> urlMapping.getOrDefault(url, url))
                        .collect(Collectors.toList());
                if (!rewritten.equals(item.getBeforeImages())) {
                    item.setBeforeImages(rewritten);
                    changed = true;
                }
            }
            if (item.getAfterImages() != null) {
                List<String> rewritten = item.getAfterImages().stream()
                        .map(url -> urlMapping.getOrDefault(url, url))
                        .collect(Collectors.toList());
                if (!rewritten.equals(item.getAfterImages())) {
                    item.setAfterImages(rewritten);
                    changed = true;
                }
            }

            if (changed) {
                portfolioItemRepository.save(item);
                log.info("Rewrote PortfolioItem [{}] image URLs", item.getTitle());
            }
        }
    }
}
