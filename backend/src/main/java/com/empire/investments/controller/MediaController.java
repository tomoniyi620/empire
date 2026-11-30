package com.empire.investments.controller;

import com.empire.investments.model.MediaFile;
import com.empire.investments.service.MediaService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.List;

@RestController
@RequestMapping("/api/admin/media")
@RequiredArgsConstructor
public class MediaController {

    private final MediaService mediaService;

    @GetMapping
    public ResponseEntity<List<MediaFile>> getAll() {
        return ResponseEntity.ok(mediaService.getAll());
    }

    @PostMapping("/upload")
    public ResponseEntity<MediaFile> upload(
            @RequestParam("file") MultipartFile file,
            @RequestParam(value = "altText", required = false) String altText,
            @AuthenticationPrincipal UserDetails user) throws IOException {
        return ResponseEntity.ok(mediaService.upload(file, altText, user.getUsername()));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable Long id,
                                        @AuthenticationPrincipal UserDetails user) throws IOException {
        mediaService.delete(id, user.getUsername());
        return ResponseEntity.noContent().build();
    }
}
