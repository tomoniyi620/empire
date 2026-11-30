package com.empire.investments.service;

import com.maxmind.geoip2.DatabaseReader;
import com.maxmind.geoip2.model.CityResponse;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.io.File;
import java.net.InetAddress;
import java.util.Map;
import java.util.Optional;

@Service
@Slf4j
public class GeoLocationService {

    @Value("${app.geoip.db-path:#{null}}")
    private String geoIpDbPath;

    private DatabaseReader dbReader;

    private final RestClient restClient = RestClient.create();

    @PostConstruct
    public void init() {
        if (geoIpDbPath != null && !geoIpDbPath.isBlank()) {
            try {
                File dbFile = new File(geoIpDbPath);
                if (dbFile.exists()) {
                    dbReader = new DatabaseReader.Builder(dbFile).build();
                    log.info("GeoIP database loaded from {}", geoIpDbPath);
                } else {
                    log.warn("GeoIP database not found at {}. Falling back to HTTP lookup.", geoIpDbPath);
                }
            } catch (Exception e) {
                log.warn("Failed to load GeoIP database: {}. Falling back to HTTP lookup.", e.getMessage());
            }
        } else {
            log.info("GeoIP database not configured. Using HTTP-based lookup (ip-api.com).");
        }
    }

    public record GeoInfo(String country, String countryCode, String city, String region,
                          Double latitude, Double longitude) {}

    public Optional<GeoInfo> lookup(String ipAddress) {
        if (ipAddress == null || isPrivateIp(ipAddress)) return Optional.empty();

        if (dbReader != null) {
            return lookupViaMaxMind(ipAddress);
        }
        return lookupViaHttp(ipAddress);
    }

    private boolean isPrivateIp(String ip) {
        return ip.equals("127.0.0.1")
            || ip.equals("::1")
            || ip.equals("0:0:0:0:0:0:0:1")
            || ip.startsWith("192.168.")
            || ip.startsWith("10.")
            || ip.startsWith("172.16.")
            || ip.startsWith("172.17.")
            || ip.startsWith("172.18.")
            || ip.startsWith("172.19.")
            || ip.startsWith("172.2")
            || ip.startsWith("172.30.")
            || ip.startsWith("172.31.");
    }

    private Optional<GeoInfo> lookupViaMaxMind(String ipAddress) {
        try {
            InetAddress inet = InetAddress.getByName(ipAddress);
            CityResponse response = dbReader.city(inet);
            return Optional.of(new GeoInfo(
                    response.getCountry().getName(),
                    response.getCountry().getIsoCode(),
                    response.getCity().getName(),
                    response.getMostSpecificSubdivision().getName(),
                    response.getLocation().getLatitude(),
                    response.getLocation().getLongitude()
            ));
        } catch (Exception e) {
            log.debug("MaxMind lookup failed for {}: {}", ipAddress, e.getMessage());
            return Optional.empty();
        }
    }

    /**
     * Free fallback: ip-api.com — 45 req/min, no key needed, HTTP only.
     * Called only from @Async context so latency doesn't affect the user.
     */
    private Optional<GeoInfo> lookupViaHttp(String ipAddress) {
        try {
            Map<String, Object> body = restClient.get()
                .uri("http://ip-api.com/json/{ip}?fields=status,country,countryCode,regionName,city,lat,lon",
                     ipAddress)
                .retrieve()
                .body(new ParameterizedTypeReference<Map<String, Object>>() {});

            if (body == null || !"success".equals(body.get("status"))) {
                return Optional.empty();
            }

            return Optional.of(new GeoInfo(
                    getString(body, "country"),
                    getString(body, "countryCode"),
                    getString(body, "city"),
                    getString(body, "regionName"),
                    toDouble(body.get("lat")),
                    toDouble(body.get("lon"))
            ));
        } catch (Exception e) {
            log.debug("HTTP GeoIP lookup failed for {}: {}", ipAddress, e.getMessage());
            return Optional.empty();
        }
    }

    private String getString(Map<String, Object> map, String key) {
        Object v = map.get(key);
        return v == null ? null : v.toString();
    }

    private Double toDouble(Object v) {
        if (v == null) return null;
        if (v instanceof Double d) return d;
        if (v instanceof Number n) return n.doubleValue();
        try { return Double.parseDouble(v.toString()); } catch (Exception e) { return null; }
    }
}
