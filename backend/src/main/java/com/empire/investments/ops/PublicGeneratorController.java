package com.empire.investments.ops;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.*;

/**
 * The website's "Generator or solar?" comparison: for each package, what the typical generator for that home costs to
 * run (fuel at the latest Market figures, plus servicing) against the package, and how soon the package pays for
 * itself. The same estimates as on a quote (RunningCosts). Refreshed at most every 30 minutes; nothing when there are
 * no fuel prices yet.
 */
@RestController
public class PublicGeneratorController {

    private static final long TTL_MS = 30 * 60 * 1000;

    private final OpsService service;
    private final OpsSchema schema;
    private volatile Map<String, Object> cached;
    private volatile long cachedAt = 0;

    private final com.empire.investments.repository.SiteContentRepository content;

    public PublicGeneratorController(OpsService service, OpsSchema schema, com.empire.investments.repository.SiteContentRepository content) {
        this.service = service;
        this.schema = schema;
        this.content = content;
    }

    private volatile Map<String, Object> pricesCached;
    private volatile long pricesAt = 0;

    /**
     * Today's package cash prices (excl. VAT), with any price change the owner approved, for the public site; with
     * Site Settings → Customer financing on, each package's standard finance plan too.
     */
    @GetMapping("/api/public/package-prices")
    public Map<String, Object> prices() {
        long now = System.currentTimeMillis();
        boolean fin = content.findBySectionAndContentKey("features", "financing")
                .map(c -> c.getValue() != null && "on".equalsIgnoreCase(c.getValue().trim())).orElse(false);
        // an approved price change shows within a minute (as on the flier and booklet); the financing switch at once
        if (pricesCached != null && now - pricesAt < 60 * 1000 && fin == pricesCached.containsKey("finance")) return pricesCached;
        Map<String, Object> out = new java.util.LinkedHashMap<>();
        out.put("prices", new java.util.LinkedHashMap<>(service.packagePrices()));
        // VAT on solar equipment suspended today (Nigeria Tax Act 2025): the site says so instead of "excluding VAT"
        out.put("vatSuspended", OpsCalculator.vatSuspendedOn(service.settings(), java.time.LocalDate.now(java.time.ZoneId.of("Africa/Lagos"))));
        if (fin) out.put("finance", new java.util.LinkedHashMap<>(service.packageFinance()));
        pricesCached = out;
        pricesAt = now;
        return out;
    }

    @GetMapping("/api/public/generator-vs-solar")
    public Map<String, Object> compare() {
        long now = System.currentTimeMillis();
        if (cached != null && now - cachedAt < TTL_MS) return cached;
        Map<String, Object> out = RunningCosts.forPackages(service.computedAll(), service.settings(), schema.packages(), service.packagePrices());
        cached = out;
        cachedAt = now;
        return out;
    }
}
