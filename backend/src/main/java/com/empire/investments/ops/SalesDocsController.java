package com.empire.investments.ops;

import com.empire.investments.repository.SiteContentRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.context.request.WebRequest;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The flier and booklet the app makes from today's prices (MarketingDocs): the PDF and a picture of each page, for the
 * website, the staff share panel and the portals. With no plan given, the version follows Site Settings → Customer
 * financing. Each copy carries the signature of the figures it was made from, so a browser shows a new copy as soon as
 * a price change is approved.
 */
@RestController
@RequestMapping("/api/public/sales-docs")
public class SalesDocsController {

    private static final Logger log = LoggerFactory.getLogger(SalesDocsController.class);

    private final MarketingDocs docs;
    private final SiteContentRepository content;

    public SalesDocsController(MarketingDocs docs, SiteContentRepository content) {
        this.docs = docs;
        this.content = content;
    }

    private String feature(String key) {
        return content.findBySectionAndContentKey("features", key).map(c -> c.getValue() == null ? "" : c.getValue().trim()).orElse("");
    }

    boolean financingOn() { return "on".equalsIgnoreCase(feature("financing")); }

    /** Site Settings → "Fliers made by the app": on unless it was turned off. */
    boolean autoOn() { return !"off".equalsIgnoreCase(feature("auto_docs")); }

    private boolean finance(String plan) {
        if ("finance".equalsIgnoreCase(plan)) return true;
        if ("cash".equalsIgnoreCase(plan)) return false;
        return financingOn();
    }

    private static MarketingDocs.Doc doc(String d) {
        return switch (d.toLowerCase()) {
            case "flier" -> MarketingDocs.Doc.FLIER;
            case "booklet" -> MarketingDocs.Doc.BOOKLET;
            default -> throw new org.springframework.web.server.ResponseStatusException(HttpStatus.NOT_FOUND, "No such document");
        };
    }

    /** What the pages need to show the app-made copies: whether they are in use, their signature and page counts. */
    @GetMapping("/info")
    public Map<String, Object> info() {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("auto", autoOn());
        out.put("financing", financingOn());
        MarketingDocs.Inputs in = docs.inputs();
        out.put("signature", in.signature());
        out.put("flier_pages", Boolean.TRUE.equals(in.gen().get("available")) ? 3 : 2);
        out.put("booklet_pages", 5);
        return out;
    }

    @GetMapping("/{doc}/pdf")
    public ResponseEntity<byte[]> pdf(@PathVariable String doc, @RequestParam(required = false) String plan, WebRequest req) {
        MarketingDocs.Doc d = doc(doc);
        boolean fin = finance(plan);
        MarketingDocs.Made m = docs.get(d, fin);
        String tag = "\"" + m.signature() + (fin ? "f" : "c") + "\"";
        if (req.checkNotModified(tag)) return null;
        String name = "Empire_Own_Your_Power_" + (d == MarketingDocs.Doc.FLIER ? "Flier" : "Booklet") + (fin ? "" : "_Cash") + ".pdf";
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_PDF)
                .cacheControl(CacheControl.noCache())
                .eTag(tag)
                .header(HttpHeaders.CONTENT_DISPOSITION, "inline; filename=\"" + name + "\"")
                .body(m.pdf());
    }

    @GetMapping("/{doc}/page/{n}")
    public ResponseEntity<byte[]> page(@PathVariable String doc, @PathVariable int n, @RequestParam(required = false) String plan, WebRequest req) {
        MarketingDocs.Doc d = doc(doc);
        boolean fin = finance(plan);
        MarketingDocs.Made m = docs.get(d, fin);
        if (n < 1 || n > m.pages().size()) return ResponseEntity.notFound().build();
        String tag = "\"" + m.signature() + (fin ? "f" : "c") + n + "\"";
        if (req.checkNotModified(tag)) return null;
        return ResponseEntity.ok()
                .contentType(MediaType.IMAGE_JPEG)
                .cacheControl(CacheControl.noCache())
                .eTag(tag)
                .body(m.pages().get(n - 1));
    }

    /** Makes the copies in use ahead of the first visitor, and again after a price change. */
    @Scheduled(initialDelay = 90_000, fixedDelay = 10 * 60_000)
    public void warm() {
        if (!autoOn()) return;
        try {
            boolean fin = financingOn();
            docs.get(MarketingDocs.Doc.FLIER, fin);
            docs.get(MarketingDocs.Doc.BOOKLET, fin);
        } catch (Exception e) {
            log.warn("Could not make the flier and booklet: {}", e.getMessage());
        }
    }
}
