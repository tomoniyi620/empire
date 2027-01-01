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
 * sitemap lists. Only page visits (GET and HEAD) move; the app's data calls (/api/...) and anything else are served
 * where they are, so nothing in use breaks. The office address, localhost and the www address are untouched.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class WwwRedirectFilter extends OncePerRequestFilter {

    static final String BARE = "empireinvestmentsintl.com", WWW = "https://www." + BARE;

    /** Where a request should be sent instead, or null to serve it here. */
    static String target(String host, String method, String path, String query) {
        if (host == null) return null;
        String h = host.toLowerCase(Locale.ROOT);
        int colon = h.indexOf(':');
        if (colon >= 0) h = h.substring(0, colon);
        if (!h.equals(BARE)) return null;
        if (!"GET".equalsIgnoreCase(method) && !"HEAD".equalsIgnoreCase(method)) return null;
        String p = path == null || path.isEmpty() ? "/" : path;
        if (p.startsWith("/api/") || p.equals("/api") || p.startsWith("/.well-known/")) return null;
        return WWW + p + (query == null || query.isEmpty() ? "" : "?" + query);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain) throws ServletException, IOException {
        String to = target(req.getHeader("Host"), req.getMethod(), req.getRequestURI(), req.getQueryString());
        if (to == null) { chain.doFilter(req, res); return; }
        res.setStatus(HttpServletResponse.SC_MOVED_PERMANENTLY);
        res.setHeader("Location", to);
        res.setHeader("Cache-Control", "public, max-age=86400");
    }
}
