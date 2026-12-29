package com.empire.investments.service;

import com.empire.investments.dto.VisitRequest;
import com.empire.investments.model.VisitorLog;
import com.empire.investments.repository.ActivityLogRepository;
import com.empire.investments.repository.VisitorLogRepository;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.*;

@Service
@RequiredArgsConstructor
public class AnalyticsService {

    private final VisitorLogRepository visitorLogRepository;
    private final ActivityLogRepository activityLogRepository;
    private final GeoLocationService geoLocationService;

    @Async
    @Transactional
    public void recordVisit(VisitRequest req, String ip, String userAgent) {
        // ip and userAgent are read in the request: the request is gone by the time this runs in the background
        VisitorLog log = new VisitorLog();
        log.setIpAddress(ip);
        log.setPagePath(req.getPagePath());
        log.setReferrer(req.getReferrer());
        log.setSessionId(req.getSessionId());
        log.setUserAgent(userAgent);

        geoLocationService.lookup(ip).ifPresent(geo -> {
            log.setCountry(geo.country());
            log.setCountryCode(geo.countryCode());
            log.setCity(geo.city());
            log.setRegion(geo.region());
            log.setLatitude(geo.latitude());
            log.setLongitude(geo.longitude());
        });

        visitorLogRepository.save(log);
    }

    public Map<String, Object> getDashboardStats() {
        LocalDateTime thirtyDaysAgo = LocalDateTime.now().minusDays(30);
        LocalDateTime sevenDaysAgo = LocalDateTime.now().minusDays(7);
        LocalDateTime oneDayAgo = LocalDateTime.now().minusDays(1);

        Map<String, Object> stats = new LinkedHashMap<>();
        stats.put("totalVisits30d", visitorLogRepository.countByVisitedAtAfter(thirtyDaysAgo));
        stats.put("totalVisits7d", visitorLogRepository.countByVisitedAtAfter(sevenDaysAgo));
        stats.put("totalVisits24h", visitorLogRepository.countByVisitedAtAfter(oneDayAgo));
        stats.put("adminActions30d", activityLogRepository.countByCreatedAtAfter(thirtyDaysAgo));
        stats.put("dailyVisits", formatDailyVisits(visitorLogRepository.getDailyVisits(thirtyDaysAgo)));
        stats.put("topPages", formatTopPages(visitorLogRepository.getTopPages(thirtyDaysAgo)));
        stats.put("visitsByHour", formatVisitsByHour(visitorLogRepository.getVisitsByHour(sevenDaysAgo)));
        stats.put("visitsByCountry", formatCountryData(visitorLogRepository.countVisitsByCountry(thirtyDaysAgo)));
        return stats;
    }

    public List<Map<String, Object>> getMapData() {
        LocalDateTime thirtyDaysAgo = LocalDateTime.now().minusDays(30);
        List<Map<String, Object>> result = new ArrayList<>();
        for (Object[] row : visitorLogRepository.getMapData(thirtyDaysAgo)) {
            Map<String, Object> point = new LinkedHashMap<>();
            point.put("lat", row[0]);
            point.put("lng", row[1]);
            point.put("city", row[2]);
            point.put("country", row[3]);
            point.put("visits", row[4]);
            result.add(point);
        }
        return result;
    }

    private List<Map<String, Object>> formatDailyVisits(List<Object[]> rows) {
        return rows.stream().map(r -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("date", r[0].toString());
            m.put("visits", r[1]);
            return m;
        }).toList();
    }

    private List<Map<String, Object>> formatTopPages(List<Object[]> rows) {
        return rows.stream().limit(10).map(r -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("page", r[0]);
            m.put("visits", r[1]);
            return m;
        }).toList();
    }

    private List<Map<String, Object>> formatVisitsByHour(List<Object[]> rows) {
        return rows.stream().map(r -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("hour", r[0]);
            m.put("visits", r[1]);
            return m;
        }).toList();
    }

    private List<Map<String, Object>> formatCountryData(List<Object[]> rows) {
        return rows.stream().limit(20).map(r -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("country", r[0]);
            m.put("code", r[1]);
            m.put("visits", r[2]);
            return m;
        }).toList();
    }

    public String getClientIp(HttpServletRequest request) {
        String ip = request.getHeader("X-Forwarded-For");
        if (ip == null || ip.isBlank()) ip = request.getHeader("X-Real-IP");
        if (ip == null || ip.isBlank()) ip = request.getRemoteAddr();
        if (ip != null && ip.contains(",")) ip = ip.split(",")[0].trim();
        return ip;
    }
}
