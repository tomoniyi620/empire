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
