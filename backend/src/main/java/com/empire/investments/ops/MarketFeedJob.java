package com.empire.investments.ops;

import com.empire.investments.model.User;
import com.empire.investments.notify.Notifier;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;

import static com.empire.investments.ops.OpsCalculator.*;

/**
 * Keeps the Market figures tab (Business insights) up to date every morning:
 * <ul>
 *   <li>the official naira to dollar rate from the CBN (its public rates feed; open.er-api.com when the CBN does not
 *       answer): this month's row is updated daily, and earlier months with no rate get their month-end rate;</li>
 *   <li>inflation and petrol and diesel prices have no free daily feed: from the 18th, Accounts and the admins are
 *       reminded once if last month's figures are still missing (NBS publishes them mid-month).</li>
 * </ul>
 * Settings → marketFeedOn switches it off.
 */
@Component
public class MarketFeedJob {

    private static final Logger log = LoggerFactory.getLogger(MarketFeedJob.class);
    private static final ZoneId LAGOS = ZoneId.of("Africa/Lagos");
    static final String SHEET = "Market_Indicators";
    static final String CBN_URL = "https://www.cbn.gov.ng/api/GetAllExchangeRates";
    static final String FALLBACK_URL = "https://open.er-api.com/v6/latest/USD";
    private static final String BY = "market-feed";
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH);

    private final OpsService ops;
    private final Notifier notifier;
    private final DueReminderRepository reminders;
    private final ObjectMapper mapper = new ObjectMapper();
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(20))
            .followRedirects(HttpClient.Redirect.NORMAL).build();

    public MarketFeedJob(OpsService ops, Notifier notifier, DueReminderRepository reminders) {
        this.ops = ops;
        this.notifier = notifier;
        this.reminders = reminders;
    }

    @Scheduled(cron = "0 15 10 * * *", zone = "Africa/Lagos")
    public void morning() { runSafe(); }

    @EventListener(ApplicationReadyEvent.class)
    public void onStart() {
        Thread t = new Thread(this::runSafe, "market-feed");
        t.setDaemon(true);
        t.start();
    }

    private void runSafe() {
        try {
            if ("no".equalsIgnoreCase(ops.settings().path("marketFeedOn").asText("Yes").trim())) return;
            LocalDate today = LocalDate.now(LAGOS);
            Rates rates = fetch();
            if (rates != null) log.info("Market figures: {} naira rate(s) saved ({})", save(rates, today), rates.source());
            else log.warn("Market figures: no naira rate today (the CBN and the backup did not answer)");
            remind(today);
        } catch (Exception e) {
            log.warn("Market figures update failed: {}", e.toString());
        }
        try {
            if ("no".equalsIgnoreCase(ops.settings().path("powerWatchOn").asText("Yes").trim())) return;
            watch(LocalDate.now(LAGOS));
        } catch (Exception e) {
            log.warn("Solar and power sector watch failed: {}", e.toString());
        }
    }

    static final String WATCH = "Power_Sector_Watch";

    /** Reads the news feeds and keeps the new solar and power-sector headlines, with what they mean for us. */
    private void watch(LocalDate today) {
        List<PowerSectorWatch.Item> items = new ArrayList<>();
        for (Map.Entry<String, String> f : PowerSectorWatch.FEEDS.entrySet()) {
            try {
                items.addAll(PowerSectorWatch.parse(get(f.getValue()), f.getKey()));
            } catch (Exception e) {
                log.info("News feed {}: {}", f.getKey(), e.toString());
            }
        }
        int added = save(items, today);
        log.info("Solar and power sector watch: {} headline(s) read, {} new", items.size(), added);
        int figures = 0;
        try { figures = figures(items); } catch (Exception e) { log.warn("Market figures from headlines failed: {}", e.toString()); }
        if (figures > 0) log.info("Market figures: {} figure(s) filled in from NBS / NNPC headlines", figures);
    }

    private static final Map<String, String> FIELD_NAME = Map.of("petrol_price", "petrol", "diesel_price", "diesel", "inflation_pct", "inflation");

    /**
     * Fills petrol, diesel and inflation into Market figures from NBS and NNPC headlines. A figure typed by a person is
     * never replaced; one filled in from a headline is updated by a newer headline for the same month.
     */
    int figures(List<PowerSectorWatch.Item> items) {
        List<MarketHeadlines.Figure> found = new ArrayList<>();
        for (PowerSectorWatch.Item it : items) found.addAll(MarketHeadlines.read(it.title(), it.date()));
        if (found.isEmpty()) return 0;
        int changed = 0;
        for (MarketHeadlines.Figure f : found) {
            Map<String, Object> row = null;
            for (Map<String, Object> r : ops.computedAll().getOrDefault(SHEET, List.of())) {
                LocalDate m = date(r, "month");
                if (m != null && YearMonth.from(m).equals(f.month())) { row = r; break; }
            }
            String name = FIELD_NAME.get(f.field());
            String note = name + ": " + f.source();
            if (row == null) {
                Map<String, Object> v = new LinkedHashMap<>();
                v.put("month", f.month().atDay(1).toString());
                v.put(f.field(), f.value());
                v.put("figures_source", note);
                ops.systemCreate(SHEET, v, BY);
                changed++;
                continue;
            }
            String src = str(row, "figures_source");
            boolean fromHeadline = src.contains(name + ": ");
            if (has(row, f.field()) && (!fromHeadline || num(row, f.field()) == f.value())) continue;
            // keep the other figures' sources, replace this one's
            List<String> parts = new ArrayList<>();
            for (String part : src.split(" \\| ")) if (!part.isBlank() && !part.startsWith(name + ": ")) parts.add(part);
            parts.add(note);
            ops.systemUpdate(SHEET, str(row, "_key"), Map.of(f.field(), f.value(), "figures_source", String.join(" | ", parts)), BY);
            changed++;
        }
        return changed;
    }

    /** Adds the relevant headlines not seen before (last 14 days); tells Sales and the admins about new opportunities and risks. */
    int save(List<PowerSectorWatch.Item> items, LocalDate today) {
        Set<String> seen = new HashSet<>();
        for (Map<String, Object> r : ops.computedAll().getOrDefault(WATCH, List.of())) {
            seen.add(str(r, "link").toLowerCase(Locale.ROOT));
            seen.add(str(r, "headline").toLowerCase(Locale.ROOT));
        }
        List<String> news = new ArrayList<>();
        int added = 0;
        for (PowerSectorWatch.Item it : items) {
            LocalDate d = it.date() == null ? today : it.date();
            if (d.isBefore(today.minusDays(14)) || d.isAfter(today.plusDays(1))) continue;
            if (seen.contains(it.link().toLowerCase(Locale.ROOT)) || seen.contains(it.title().toLowerCase(Locale.ROOT))) continue;
            PowerSectorWatch.Verdict v = PowerSectorWatch.classify(it.title());
            if (v == null) continue;
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("date", d.toString());
            row.put("headline", it.title());
            row.put("topic", v.topic());
            row.put("impact", v.impact());
            row.put("advice", v.advice());
            row.put("source", it.source());
            row.put("link", it.link());
            row.put("status", "New");
            ops.systemCreate(WATCH, row, BY);
            seen.add(it.link().toLowerCase(Locale.ROOT));
            seen.add(it.title().toLowerCase(Locale.ROOT));
            added++;
            if (!"Watch".equals(v.impact())) news.add(v.impact() + ": " + it.title());
        }
        String key = "psw|" + today;
        if (!news.isEmpty() && !reminders.existsByReminderKey(key)) {
            String title = "Solar and power sector: " + news.size() + " new item" + (news.size() > 1 ? "s" : "");
            String body = String.join("\n", news.subList(0, Math.min(4, news.size()))) + (news.size() > 4 ? "\n…" : "");
            Set<String> admins = notifier.staffOf(List.of(), true);
            Set<String> sales = new HashSet<>(notifier.staffOf(List.of(User.Department.SALES), false));
            sales.removeAll(admins);
            notifier.send(admins, null, title, body, "/admin/insights/?v=power");
            notifier.send(sales, null, title, body, "/staff/sheet/?s=" + WATCH);
            DueReminder r = new DueReminder();
            r.setReminderKey(key);
            r.setSentAt(LocalDateTime.now(LAGOS));
            reminders.save(r);
        }
        return added;
    }

    /** The naira to dollar rate by day, newest last, and where it came from. */
    record Rates(TreeMap<LocalDate, Double> byDay, String source) { }

    private Rates fetch() {
        try {
            Rates r = parseCbn(get(CBN_URL));
            if (r != null && !r.byDay().isEmpty()) return r;
        } catch (Exception e) {
            log.info("CBN rates feed: {}", e.toString());
        }
        try {
            return parseFallback(get(FALLBACK_URL));
        } catch (Exception e) {
            log.info("Backup rates feed: {}", e.toString());
            return null;
        }
    }

    private String get(String url) throws Exception {
        HttpRequest req = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(120))
                .header("Accept", "application/json").header("User-Agent", "Mozilla/5.0 (compatible; OpsApp/1.0)").GET().build();
        HttpResponse<String> res = http.send(req, HttpResponse.BodyHandlers.ofString());
        if (res.statusCode() != 200) throw new IllegalStateException(url + " answered " + res.statusCode());
        return res.body();
    }

    /** The CBN feed: [{currency: "US DOLLAR", ratedate: "2026-12-16", centralrate: "1398.8812"}, ...]. */
    Rates parseCbn(String body) throws Exception {
        JsonNode arr = mapper.readTree(body);
        if (!arr.isArray()) return null;
        TreeMap<LocalDate, Double> out = new TreeMap<>();
        for (JsonNode n : arr) {
            String cur = n.path("currency").asText("").trim().toUpperCase(Locale.ROOT);
            if (!cur.equals("US DOLLAR") && !cur.equals("USD")) continue;
            try {
                LocalDate d = LocalDate.parse(n.path("ratedate").asText("").trim().substring(0, 10));
                double v = Double.parseDouble(n.path("centralrate").asText("").replace(",", "").trim());
                if (v > 0) out.put(d, v);
            } catch (Exception ignored) {
            }
        }
        return new Rates(out, "CBN official rate");
    }

    /** The backup feed: {rates: {NGN: 1384.67}, time_last_update_unix: ...}. */
    Rates parseFallback(String body) throws Exception {
        JsonNode j = mapper.readTree(body);
        double v = j.path("rates").path("NGN").asDouble(0);
        if (v <= 0) return null;
        long t = j.path("time_last_update_unix").asLong(0);
        LocalDate d = t > 0 ? Instant.ofEpochSecond(t).atZone(LAGOS).toLocalDate() : LocalDate.now(LAGOS);
        LocalDate today = LocalDate.now(LAGOS);
        if (d.isAfter(today)) d = today;
        TreeMap<LocalDate, Double> out = new TreeMap<>();
        out.put(d, v);
        return new Rates(out, "Market rate (open.er-api.com; the CBN did not answer)");
    }

    /**
     * Puts the rates into Market figures: this month's row always takes the latest rate; earlier months (up to a
     * year back) get their month-end rate only where no rate was typed. Returns how many rows changed.
     */
    int save(Rates rates, LocalDate today) {
        if (rates.byDay().isEmpty()) return 0;
        List<Map<String, Object>> rows = new ArrayList<>(ops.computedAll().getOrDefault(SHEET, List.of()));
        Map<YearMonth, Map<String, Object>> byMonth = new HashMap<>();
        for (Map<String, Object> r : rows) {
            LocalDate m = date(r, "month");
            if (m != null) byMonth.putIfAbsent(YearMonth.from(m), r);
        }
        // the last rate of each month
        TreeMap<YearMonth, Map.Entry<LocalDate, Double>> monthEnd = new TreeMap<>();
        for (Map.Entry<LocalDate, Double> e : rates.byDay().entrySet()) monthEnd.put(YearMonth.from(e.getKey()), e);
        YearMonth now = YearMonth.from(today);
        int changed = 0;
        for (Map.Entry<YearMonth, Map.Entry<LocalDate, Double>> e : monthEnd.entrySet()) {
            YearMonth m = e.getKey();
            if (m.isAfter(now) || m.isBefore(now.minusMonths(12))) continue;
            double rate = Math.round(e.getValue().getValue() * 100) / 100.0;
            String day = e.getValue().getKey().toString();
            Map<String, Object> row = byMonth.get(m);
            boolean current = m.equals(now);
            if (row == null) {
                Map<String, Object> v = new LinkedHashMap<>();
                v.put("month", m.atDay(1).toString());
                v.put("usd_rate", rate);
                v.put("rate_date", day);
                v.put("rate_source", rates.source());
                v.put("notes", "Added by the daily market update: type inflation and fuel prices when NBS publishes them");
                ops.systemCreate(SHEET, v, BY);
                changed++;
            } else if (current ? !(day.equals(str(row, "rate_date")) && num(row, "usd_rate") == rate) : !has(row, "usd_rate")) {
                ops.systemUpdate(SHEET, str(row, "_key"), Map.of("usd_rate", rate, "rate_date", day, "rate_source", rates.source()), BY);
                changed++;
            }
        }
        return changed;
    }

    /** From the 18th: last month's inflation or fuel prices still missing → one reminder to Accounts and the admins. */
    private void remind(LocalDate today) {
        if (today.getDayOfMonth() < 18) return;
        YearMonth last = YearMonth.from(today).minusMonths(1);
        String key = "mkt-missing|" + last;
        if (reminders.existsByReminderKey(key)) return;
        Map<String, Object> row = null;
        for (Map<String, Object> r : ops.computedAll().getOrDefault(SHEET, List.of())) {
            LocalDate m = date(r, "month");
            if (m != null && YearMonth.from(m).equals(last)) row = r;
        }
        List<String> missing = new ArrayList<>();
        if (row == null || !has(row, "inflation_pct")) missing.add("inflation");
        if (row == null || !has(row, "petrol_price")) missing.add("petrol price");
        if (row == null || !has(row, "diesel_price")) missing.add("diesel price");
        if (missing.isEmpty()) return;
        String month = last.getMonth().getDisplayName(java.time.format.TextStyle.FULL, Locale.ENGLISH) + " " + last.getYear();
        String body = "Add " + String.join(", ", missing) + " for " + month + " in Market figures "
                + "(NBS publishes them mid-month). The naira rate is filled in automatically.";
        Set<String> admins = notifier.staffOf(List.of(), true);
        Set<String> to = new HashSet<>(notifier.staffOf(List.of(User.Department.ACCOUNTS), false));
        to.removeAll(admins);
        notifier.send(admins, null, "Market figures for " + month, body, "/admin/insights/?v=market");
        notifier.send(to, null, "Market figures for " + month, body, "/staff/sheet/?s=" + SHEET);
        to.addAll(admins);
        DueReminder d = new DueReminder();
        d.setReminderKey(key);
        d.setSentAt(LocalDateTime.now(LAGOS));
        reminders.save(d);
        log.info("Market figures: reminded {} people about {} for {} ({})", to.size(), missing, month, DAY.format(today));
    }
}
