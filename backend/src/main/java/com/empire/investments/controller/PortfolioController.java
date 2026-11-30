package com.empire.investments.controller;

import com.empire.investments.dto.PortfolioDto;
import com.empire.investments.model.PortfolioItem;
import com.empire.investments.service.PortfolioService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequiredArgsConstructor
public class PortfolioController {

    private final PortfolioService portfolioService;

    // Public: visible items only
    @GetMapping("/api/portfolio")
    public ResponseEntity<List<PortfolioItem>> getPublic() {
        return ResponseEntity.ok(portfolioService.getPublicItems());
    }

    @GetMapping("/api/portfolio/{id}")
    public ResponseEntity<PortfolioItem> getOne(@PathVariable Long id) {
        return ResponseEntity.ok(portfolioService.getById(id));
    }

    // Admin: all items
    @GetMapping("/api/admin/portfolio")
    public ResponseEntity<List<PortfolioItem>> getAll() {
        return ResponseEntity.ok(portfolioService.getAllItems());
    }

    @PostMapping("/api/admin/portfolio")
    public ResponseEntity<PortfolioItem> create(@Valid @RequestBody PortfolioDto dto,
                                                 @AuthenticationPrincipal UserDetails user) {
        return ResponseEntity.ok(portfolioService.create(dto, user.getUsername()));
    }

    @PutMapping("/api/admin/portfolio/{id}")
    public ResponseEntity<PortfolioItem> update(@PathVariable Long id,
                                                 @Valid @RequestBody PortfolioDto dto,
                                                 @AuthenticationPrincipal UserDetails user) {
        return ResponseEntity.ok(portfolioService.update(id, dto, user.getUsername()));
    }

    @DeleteMapping("/api/admin/portfolio/{id}")
    public ResponseEntity<Void> delete(@PathVariable Long id,
                                        @AuthenticationPrincipal UserDetails user) {
        portfolioService.delete(id, user.getUsername());
        return ResponseEntity.noContent().build();
    }
}
