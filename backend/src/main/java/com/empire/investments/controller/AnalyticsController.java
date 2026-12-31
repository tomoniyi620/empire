package com.empire.investments.controller;

import com.empire.investments.dto.VisitRequest;
import com.empire.investments.service.AnalyticsService;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequiredArgsConstructor
public class AnalyticsController {

    private final AnalyticsService analyticsService;

    // Public: record a visit
    @PostMapping("/api/visit")
    public ResponseEntity<Void> recordVisit(@RequestBody VisitRequest req,
                                             HttpServletRequest httpRequest) {
        analyticsService.recordVisit(req, analyticsService.getClientIp(httpRequest), httpRequest.getHeader("User-Agent"),
                httpRequest.getHeader("CF-IPCountry"));
        return ResponseEntity.ok().build();
    }

    // Admin: dashboard stats
    @GetMapping("/api/admin/analytics/stats")
    public ResponseEntity<Map<String, Object>> getStats() {
        return ResponseEntity.ok(analyticsService.getDashboardStats());
    }

    // Admin: map data
    @GetMapping("/api/admin/analytics/map")
    public ResponseEntity<List<Map<String, Object>>> getMapData() {
        return ResponseEntity.ok(analyticsService.getMapData());
    }
}
