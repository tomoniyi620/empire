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

    public PublicGeneratorController(OpsService service, OpsSchema schema) {
        this.service = service;
        this.schema = schema;
    }

    private volatile Map<String, Object> pricesCached;
    private volatile long pricesAt = 0;

    /** Today's package cash prices (excl. VAT), with any price change the owner approved, for the public site. */
    @GetMapping("/api/public/package-prices")
    public Map<String, Object> prices() {
        long now = System.currentTimeMillis();
        if (pricesCached != null && now - pricesAt < 5 * 60 * 1000) return pricesCached;   // a price change shows within 5 minutes
        Map<String, Object> out = new java.util.LinkedHashMap<>();
        out.put("prices", new java.util.LinkedHashMap<>(service.packagePrices()));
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
