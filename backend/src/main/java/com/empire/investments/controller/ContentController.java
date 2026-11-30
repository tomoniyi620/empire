package com.empire.investments.controller;

import com.empire.investments.dto.ContentDto;
import com.empire.investments.model.SiteContent;
import com.empire.investments.service.ContentService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequiredArgsConstructor
public class ContentController {

    private final ContentService contentService;

    // Public: get content for a specific section
    @GetMapping("/api/content/{section}")
    public ResponseEntity<Map<String, String>> getSection(@PathVariable String section) {
        return ResponseEntity.ok(contentService.getSection(section));
    }

    // Admin: get all content
    @GetMapping("/api/admin/content")
    public ResponseEntity<List<SiteContent>> getAll() {
        return ResponseEntity.ok(contentService.getAll());
    }

    // Admin: upsert a single content entry
    @PutMapping("/api/admin/content")
    public ResponseEntity<SiteContent> upsert(@Valid @RequestBody ContentDto dto,
                                               @AuthenticationPrincipal UserDetails user) {
        return ResponseEntity.ok(contentService.upsert(dto, user.getUsername()));
    }

    // Admin: bulk upsert
    @PutMapping("/api/admin/content/bulk")
    public ResponseEntity<List<SiteContent>> bulkUpsert(@RequestBody List<ContentDto> dtos,
                                                         @AuthenticationPrincipal UserDetails user) {
        return ResponseEntity.ok(contentService.bulkUpsert(dtos, user.getUsername()));
    }

    // Admin: delete
    @DeleteMapping("/api/admin/content/{id}")
    public ResponseEntity<Void> delete(@PathVariable Long id,
                                        @AuthenticationPrincipal UserDetails user) {
        contentService.delete(id, user.getUsername());
        return ResponseEntity.noContent().build();
    }
}
