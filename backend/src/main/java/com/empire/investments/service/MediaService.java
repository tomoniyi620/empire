package com.empire.investments.service;

import com.empire.investments.model.ActivityLog;
import com.empire.investments.model.MediaFile;
import com.empire.investments.model.User;
import com.empire.investments.repository.MediaFileRepository;
import com.empire.investments.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.apache.commons.io.FilenameUtils;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.*;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class MediaService {

    private final MediaFileRepository mediaFileRepository;
    private final UserRepository userRepository;
    private final ActivityLogService activityLogService;
    private final WebPConversionService webPConversionService;
    private final R2StorageService r2StorageService;

    @Value("${app.upload.dir:./uploads}")
    private String uploadDir;

    private static final List<String> ALLOWED_TYPES = List.of(
            "image/jpeg", "image/png", "image/gif", "image/webp", "image/svg+xml",
            "application/pdf"  // campaign fliers
    );

    private static final long MAX_FILE_SIZE = 10 * 1024 * 1024; // 10MB

    @Transactional
    public MediaFile upload(MultipartFile file, String altText, String username) throws IOException {
        User user = userRepository.findByUsername(username).orElseThrow();

        if (!ALLOWED_TYPES.contains(file.getContentType())) {
            throw new IllegalArgumentException("File type not allowed: " + file.getContentType());
        }
        if (file.getSize() > MAX_FILE_SIZE) {
            throw new IllegalArgumentException("File too large. Max size is 10MB.");
        }

        String ext = FilenameUtils.getExtension(file.getOriginalFilename());
        String filename = UUID.randomUUID() + "." + ext;

        Path uploadPath = Paths.get(uploadDir);
        Files.createDirectories(uploadPath);
        Path filePath = uploadPath.resolve(filename);
        Files.copy(file.getInputStream(), filePath, StandardCopyOption.REPLACE_EXISTING);

        // Convert to WebP if the image type is convertible
        String mimeType = file.getContentType();
        long fileSize = file.getSize();
        if (webPConversionService.isConvertible(mimeType)) {
            Path webpPath = webPConversionService.convertToWebP(filePath);
            if (webpPath != null) {
                filePath = webpPath;
                filename = webpPath.getFileName().toString();
                mimeType = "image/webp";
                fileSize = Files.size(webpPath);
            }
        }

        // Upload to R2
        String r2Key = "empire/media/" + filename;
        String publicUrl = r2StorageService.upload(filePath, r2Key, mimeType);

        // Clean up local temp file
        Files.deleteIfExists(filePath);

        MediaFile media = new MediaFile();
        media.setFilename(filename);
        media.setOriginalName(file.getOriginalFilename());
        media.setFilePath(r2Key);
        media.setPublicUrl(publicUrl);
        media.setMimeType(mimeType);
        media.setFileSize(fileSize);
        media.setAltText(altText);
        media.setUploadedBy(user);

        MediaFile saved = mediaFileRepository.save(media);
        activityLogService.log(user, ActivityLog.ActionType.MEDIA_UPLOAD,
                "Uploaded: " + file.getOriginalFilename(), "MediaFile", saved.getId(), null);
        return saved;
    }

    @Transactional(readOnly = true)
    public List<MediaFile> getAll() {
        return mediaFileRepository.findAllByOrderByCreatedAtDesc();
    }

    @Transactional
    public void delete(Long id, String username) throws IOException {
        User user = userRepository.findByUsername(username).orElseThrow();
        MediaFile media = mediaFileRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("Media not found: " + id));

        r2StorageService.delete(media.getFilePath());
        mediaFileRepository.delete(media);

        activityLogService.log(user, ActivityLog.ActionType.MEDIA_DELETE,
                "Deleted: " + media.getOriginalName(), "MediaFile", id, null);
    }
}
