package com.empire.investments.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Locale;

/**
 * One address for search engines: a page opened on empireinvestmentsintl.com (no www) is sent, permanently (301),
 * to the same page on www.empireinvestmentsintl.com, the address every page names as its own (canonical) and the
 * sitemap lists. Only the public website's pages move (the ones in the sitemap, see PUBLIC): the app itself (staff,
 * portal, admin, Automobile app, sign-in, its start page /open/ and its files) is served where it is opened. An app
 * added to a phone's home screen from the address without www belongs to that address: its notification permission
 * and its sign-in live there, so sending it to www made iPhones report notifications as blocked. The app's data calls
 * (/api/...) are never moved. The office address, localhost and the www address are untouched.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class WwwRedirectFilter extends OncePerRequestFilter {

    static final String BARE = "empireinvestmentsintl.com", WWW = "https://www." + BARE;

    /** The public website's pages (frontend lib/site.ts PUBLIC_PAGES), and the files search engines read. */
    static final java.util.Set<String> PUBLIC = java.util.Set.of("solar-energy", "automobile", "construction", "portfolio",
            "services", "about", "empire-international", "contact", "solar-installation", "get-app", "privacy", "terms");
    static final java.util.Set<String> SEARCH_FILES = java.util.Set.of("/sitemap.xml", "/robots.txt");

    static boolean publicPage(String p) {
        if (p.equals("/") || p.equals("/index.html") || SEARCH_FILES.contains(p)) return true;
        String first = p.substring(1).split("/", 2)[0];
        return PUBLIC.contains(first);
    }

    /** Where a request should be sent instead, or null to serve it here. */
    static String target(String host, String method, String path, String query) {
        if (host == null) return null;
        String h = host.toLowerCase(Locale.ROOT);
        int colon = h.indexOf(':');
        if (colon >= 0) h = h.substring(0, colon);
        if (!h.equals(BARE)) return null;
        if (!"GET".equalsIgnoreCase(method) && !"HEAD".equalsIgnoreCase(method)) return null;
        String p = path == null || path.isEmpty() ? "/" : path;
        if (!publicPage(p)) return null;   // the app, its files and /api stay where they are opened
        return WWW + p + (query == null || query.isEmpty() ? "" : "?" + query);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain) throws ServletException, IOException {
        String to = target(req.getHeader("Host"), req.getMethod(), req.getRequestURI(), req.getQueryString());
        if (to == null) { chain.doFilter(req, res); return; }
        res.setStatus(HttpServletResponse.SC_MOVED_PERMANENTLY);
        res.setHeader("Location", to);
        res.setHeader("Cache-Control", "public, max-age=3600");
    }
}
