package com.empire.investments.assistant;

import com.anthropic.models.messages.Message;
import com.anthropic.models.messages.Usage;
import com.empire.investments.model.User;
import com.empire.investments.ops.OpsService;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * What Claude costs: every call (Ask Empire, video commands, music ideas) is priced from the tokens it used, at list
 * price for the model, and kept. The Claude account's real credit balance cannot be read by the app, so an admin types
 * in the balance shown on the Anthropic billing page and the app takes off everything spent since: an estimate.
 */
@Service
public class ClaudeMeter {

    static final ZoneId LAGOS = ZoneId.of("Africa/Lagos");
    /** US dollars per million tokens (claude-opus-5-5 list price) and per web search. */
    static final double INPUT = 4.0, OUTPUT = 20.0, CACHE_WRITE = 5.0, CACHE_READ = 0.20, SEARCH = 0.01;
    public static final String BILLING_URL = "https://console.anthropic.com/settings/billing";

    private final ClaudeUsageRepository repo;
    private final OpsService ops;

    public ClaudeMeter(ClaudeUsageRepository repo, OpsService ops) {
        this.repo = repo;
        this.ops = ops;
    }

    static double price(long in, long out, long cacheWrite, long cacheRead, long searches) {
        return (in * INPUT + out * OUTPUT + cacheWrite * CACHE_WRITE + cacheRead * CACHE_READ) / 1_000_000.0 + searches * SEARCH;
    }

    /** Records one call; returns its cost in US dollars. Never fails the caller. */
    public double record(User user, String feature, Message m) {
        try {
            Usage u = m.usage();
            long cw = u.cacheCreationInputTokens().orElse(0L), cr = u.cacheReadInputTokens().orElse(0L);
            long searches = u.serverToolUse().map(s -> s.webSearchRequests()).orElse(0L);
            ClaudeUsage r = new ClaudeUsage();
            r.setAt(LocalDateTime.now(LAGOS));
            r.setUsername(user == null ? "" : user.getUsername());
            r.setFeature(feature);
            r.setInputTokens(u.inputTokens());
            r.setOutputTokens(u.outputTokens());
            r.setCacheWriteTokens(cw);
            r.setCacheReadTokens(cr);
            r.setWebSearches(searches);
            r.setCostUsd(price(u.inputTokens(), u.outputTokens(), cw, cr, searches));
            repo.save(r);
            return r.getCostUsd();
        } catch (Exception e) {
            return 0;
        }
    }

    double rate() {
        ObjectNode s = ops.settings();
        double r = s.path("claudeNgnPerUsd").asDouble(1600);
        return r > 0 ? r : 1600;
    }

    /** Spend today, this month and since the balance was entered, and the estimated balance left. */
    public Map<String, Object> summary() {
        ObjectNode s = ops.settings();
        double rate = rate();
        LocalDate today = LocalDate.now(LAGOS);
        double day = repo.costSince(today.atStartOfDay()), month = repo.costSince(today.withDayOfMonth(1).atStartOfDay());
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("ngnPerUsd", rate);
        out.put("todayUsd", day);
        out.put("monthUsd", month);
        out.put("monthCalls", repo.callsSince(today.withDayOfMonth(1).atStartOfDay()));
        String at = s.path("claudeCreditAt").asText("");
        double credit = s.path("claudeCreditUsd").asDouble(0);
        double reloadAt = s.path("claudeReloadAtUsd").asDouble(0), reloadTo = s.path("claudeReloadToUsd").asDouble(0);
        boolean auto = reloadAt > 0 && reloadTo > reloadAt;
        if (auto) { out.put("reloadAtUsd", reloadAt); out.put("reloadToUsd", reloadTo); }
        if (!at.isBlank()) {
            double since = repo.costSince(LocalDateTime.parse(at));
            out.put("balanceSetUsd", credit);
            out.put("balanceSetAt", at);
            out.put("spentSinceUsd", since);
            double[] b = estimate(credit, since, reloadAt, reloadTo);
            out.put("balanceUsd", b[0]);
            if (auto) { out.put("reloadsSince", (long) b[1]); out.put("reloadedUsd", b[2]); }
        }
        out.put("billingUrl", BILLING_URL);
        return out;
    }

    /**
     * The balance after spending, with auto-reload: whenever it would fall to reloadAt, the account is topped back up to
     * reloadTo (charged to the card). Returns {balance, top-ups, dollars added}. Without auto-reload it is just credit - spent.
     */
    static double[] estimate(double credit, double spent, double reloadAt, double reloadTo) {
        if (!(reloadAt > 0 && reloadTo > reloadAt)) return new double[]{credit - spent, 0, 0};
        double b = credit - spent;
        long n = 0;
        double added = 0;
        if (credit <= reloadAt) { added += reloadTo - credit; b += reloadTo - credit; n++; } // already at the line: topped up first
        while (b <= reloadAt && n < 10_000) {
            double top = reloadTo - Math.max(b, 0);
            b += top; added += top; n++;
        }
        return new double[]{b, n, added};
    }

    /** An admin types in the balance from the billing page (and, if they like, the naira rate and the auto-reload rule). */
    public Map<String, Object> setBalance(User user, Double balanceUsd, Double ngnPerUsd, Double reloadAt, Double reloadTo) {
        if (user == null || (user.getRole() != User.Role.ADMIN && user.getRole() != User.Role.SUPER_ADMIN))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Admins only");
        Map<String, Object> changes = new LinkedHashMap<>();
        if (balanceUsd != null) {
            if (balanceUsd < 0 || balanceUsd > 1_000_000) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Enter the balance in US dollars");
            changes.put("claudeCreditUsd", balanceUsd);
            changes.put("claudeCreditAt", LocalDateTime.now(LAGOS).withNano(0).toString());
        }
        if (ngnPerUsd != null) {
            if (ngnPerUsd < 100 || ngnPerUsd > 100_000) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Enter naira to one US dollar, e.g. 1600");
            changes.put("claudeNgnPerUsd", ngnPerUsd);
        }
        if (reloadAt != null || reloadTo != null) {
            double a = reloadAt == null ? 0 : reloadAt, t = reloadTo == null ? 0 : reloadTo;
            if (a < 0 || t < 0 || (a > 0 && t <= a)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Auto-reload: the top-up amount must be more than the trigger, e.g. at $5 bring back to $20 (0 and 0 for none)");
            changes.put("claudeReloadAtUsd", a);
            changes.put("claudeReloadToUsd", t);
        }
        if (!changes.isEmpty()) ops.saveSettings(changes, user);
        return summary();
    }

    /** One person's own "Super intelligence use": what their calls cost today and this month, in naira. */
    public Map<String, Object> mine(User user) {
        Map<String, Object> out = new LinkedHashMap<>();
        if (user == null) return out;
        double rate = rate();
        LocalDate today = LocalDate.now(LAGOS);
        LocalDateTime day = today.atStartOfDay(), month = today.withDayOfMonth(1).atStartOfDay();
        out.put("todayNgn", Math.round(repo.costSinceFor(user.getUsername(), day) * rate));
        out.put("todayCalls", repo.callsSinceFor(user.getUsername(), day));
        out.put("monthNgn", Math.round(repo.costSinceFor(user.getUsername(), month) * rate));
        out.put("monthCalls", repo.callsSinceFor(user.getUsername(), month));
        return out;
    }

    /** The cost of one call, in both currencies, with the summary after it. */
    public Map<String, Object> costOf(double usd) {
        Map<String, Object> c = new LinkedHashMap<>();
        c.put("usd", usd);
        c.put("ngn", usd * rate());
        c.put("meter", summary());
        return c;
    }
}
