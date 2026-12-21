package com.empire.investments.audit;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.*;

/**
 * Lets the code that handles a request say, in plain words, what the user did and what changed.
 * The audit interceptor writes it to the audit log when the request ends; outside a request it does nothing.
 */
public final class Audit {

    static final String ACTION = "audit.action", TARGET = "audit.target", DETAILS = "audit.details", USER = "audit.user";
    private static final int MAX_VALUE = 120;

    private Audit() {}

    private static HttpServletRequest request() {
        return RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes a ? a.getRequest() : null;
    }

    /** What the user did, e.g. "Changed a row", the record, and the details (changes). Later calls in the same request add to the details. */
    public static void note(String action, String target, String details) {
        HttpServletRequest r = request();
        if (r == null) return;
        if (r.getAttribute(ACTION) == null) {
            r.setAttribute(ACTION, action);
            r.setAttribute(TARGET, target);
        }
        if (details != null && !details.isBlank()) {
            Object old = r.getAttribute(DETAILS);
            r.setAttribute(DETAILS, old == null ? details : old + "\n" + details);
        }
    }

    /** The username a sign-in was attempted with (the user is not signed in yet). */
    public static void attemptedUser(String username) {
        HttpServletRequest r = request();
        if (r != null && username != null) r.setAttribute(USER, username.length() > 50 ? username.substring(0, 50) : username);
    }

    private static String show(Object v) {
        if (v == null) return "(blank)";
        String s = String.valueOf(v);
        if (s.isBlank()) return "(blank)";
        return s.length() > MAX_VALUE ? s.substring(0, MAX_VALUE) + "…" : s;
    }

    /** "status: Draft → Paid; amount: 100 → 200" for the fields that changed. */
    public static String diff(Map<String, Object> before, Map<String, Object> after) {
        List<String> out = new ArrayList<>();
        Set<String> keys = new LinkedHashSet<>(after.keySet());
        keys.addAll(before.keySet());
        for (String k : keys) {
            if (k.startsWith("_")) continue;
            Object a = before.get(k), b = after.get(k);
            if (Objects.equals(a == null ? null : String.valueOf(a), b == null ? null : String.valueOf(b))) continue;
            out.add(k + ": " + show(a) + " → " + show(b));
        }
        return String.join("; ", out);
    }

    /** "name: Ada; amount: 5000" for a whole row (added or deleted). */
    public static String summary(Map<String, Object> row) {
        List<String> out = new ArrayList<>();
        for (Map.Entry<String, Object> e : row.entrySet()) {
            if (e.getKey().startsWith("_") || e.getValue() == null || String.valueOf(e.getValue()).isBlank()) continue;
            out.add(e.getKey() + ": " + show(e.getValue()));
        }
        return String.join("; ", out);
    }
}
