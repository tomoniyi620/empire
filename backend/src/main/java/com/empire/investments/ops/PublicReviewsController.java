package com.empire.investments.ops;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.*;

import static com.empire.investments.ops.OpsCalculator.*;

/**
 * Customer reviews for the public home page: Feedback from customers rated 3 stars or more, who agreed
 * to have it shown (NDPA 2023), not hidden by staff. Only the first name and last-name initial, the
 * rating, the comment and the month are published. Refreshed at most every 5 minutes.
 */
@RestController
@RequestMapping("/api/public/reviews")
public class PublicReviewsController {

    private static final long TTL_MS = 5 * 60 * 1000;
    private static final int MAX = 9;

    private final OpsService service;
    private volatile List<Map<String, Object>> cached = List.of();
    private volatile long cachedAt = 0;

    public PublicReviewsController(OpsService service) {
        this.service = service;
    }

    @GetMapping
    public List<Map<String, Object>> reviews() {
        long now = System.currentTimeMillis();
        if (now - cachedAt < TTL_MS) return cached;
        List<Map<String, Object>> list = new ArrayList<>();
        for (Map<String, Object> f : service.computedAll().getOrDefault("Feedback", List.of()))
            if (LegalCalculator.showOnWebsite(f)) list.add(f);
        list.sort(Comparator.comparing((Map<String, Object> f) -> str(f, "date")).reversed());
        List<Map<String, Object>> out = new ArrayList<>();
        for (Map<String, Object> f : list.subList(0, Math.min(MAX, list.size()))) {
            Map<String, Object> r = new LinkedHashMap<>();
            r.put("name", LegalCalculator.websiteName(str(f, "from_name")));
            r.put("rating", (int) Math.round(Math.min(5, num(f, "overall_rating"))));
            String text = str(f, "comments");
            r.put("text", text.length() > 400 ? text.substring(0, 397) + "..." : text);
            String date = str(f, "date");
            r.put("month", date.length() >= 7 ? date.substring(0, 7) : "");
            r.put("business", LegalCalculator.business(f));
            r.put("from", LegalCalculator.reviewerLabel(f));
            out.add(r);
        }
        cached = out;
        cachedAt = now;
        return out;
    }
}
