package com.empire.investments.assistant;

import com.anthropic.core.JsonValue;
import com.anthropic.errors.AnthropicServiceException;
import com.anthropic.models.messages.*;
import com.empire.investments.model.User;
import com.empire.investments.notify.Notifier;
import com.empire.investments.ops.OpsService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.io.InputStream;
import java.net.*;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Competitor prices, loaded by themselves: once a week (and when an admin presses "Find prices now") Claude searches
 * the web for complete solar systems on sale in Nigeria near our package sizes and lists each with the page it is on.
 * Nothing is taken on Claude's word: this server then opens every page itself and keeps a listing only when its
 * price is written on that page. Kept listings go into Competitor prices like a typed one (the app works out our
 * closest package and the comparison), marked as found automatically. Setting competitorAutoOn switches it off.
 */
@Service
public class CompetitorScout {

    private static final Logger log = LoggerFactory.getLogger(CompetitorScout.class);
    static final String SHEET = "Competitor_Prices";
    static final String BY = "competitor-search";
    static final ZoneId LAGOS = ZoneId.of("Africa/Lagos");
    static final int MAX_NEW = 15;
    static final double MIN_PRICE = 300_000, MAX_PRICE = 200_000_000;
    static final int MAX_PAGE_BYTES = 3_000_000;

    private final StaffAssistant assistant;
    private final OpsService ops;
    private final Notifier notifier;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15))
            .followRedirects(HttpClient.Redirect.NEVER).build();
    private final AtomicBoolean running = new AtomicBoolean(false);
    private volatile Map<String, Object> last = Map.of();

    public CompetitorScout(StaffAssistant assistant, OpsService ops, Notifier notifier) {
        this.assistant = assistant;
        this.ops = ops;
        this.notifier = notifier;
    }

    /** One listing as Claude found it. */
    record Listing(String competitor, String location, String what, double kva, double kwh, double kwp,
                   String installation, double price, String vat, String link, String dateOnPage) { }

    public boolean on() {
        return !"No".equalsIgnoreCase(ops.settings().path("competitorAutoOn").asText("Yes").trim());
    }

    /** The first Monday of the 4-week cycle: the search runs on this date and every 28 days after it. */
    static final LocalDate CYCLE_START = LocalDate.of(2026, 12, 28);

    /** True on the Mondays the search runs: every 4 weeks from CYCLE_START (fixed dates, so a restart changes nothing). */
    static boolean searchDay(LocalDate d) {
        return d.getDayOfWeek() == DayOfWeek.MONDAY && Math.floorMod(d.toEpochDay() - CYCLE_START.toEpochDay(), 28) == 0;
    }

    /** The next date the search runs by itself, today included. */
    static LocalDate nextSearchDay(LocalDate today) {
        long n = Math.floorMod(CYCLE_START.toEpochDay() - today.toEpochDay(), 28);
        return today.plusDays(n);
    }

    /** Every 4th Monday at 9:20 (Lagos). */
    @Scheduled(cron = "0 20 9 * * MON", zone = "Africa/Lagos")
    public void weekly() {
        if (!searchDay(LocalDate.now(LAGOS)) || !on() || !assistant.configured()) return;
        if (!running.compareAndSet(false, true)) return;
        try { run(null); } catch (Throwable e) { failed(e, null); } finally { running.set(false); }
    }

    /** An admin's "Find prices now": runs in the background; the admins are told what was found. */
    public Map<String, Object> start(User user) {
        if (user == null || (user.getRole() != User.Role.ADMIN && user.getRole() != User.Role.SUPER_ADMIN))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Admins only");
        if (!assistant.configured()) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Not set up yet: an admin needs to add the super intelligence key");
        if (!running.compareAndSet(false, true)) throw new ResponseStatusException(HttpStatus.CONFLICT, "Already looking for prices: you will get a notice when it is done");
        Thread t = new Thread(() -> {
            try { run(user); } catch (Throwable e) { failed(e, user); } finally { running.set(false); }
        }, "competitor-search");
        t.setDaemon(true);
        t.start();
        return status();
    }

    /** Keeps why the search stopped, for the page and the notice (the full error goes to the log). */
    private void failed(Throwable e, User by) {
        log.warn("Competitor price search failed", e);
        String msg = "The search did not finish: " + why(e);
        last = Map.of("at", LocalDateTime.now(LAGOS).withNano(0).toString(), "message", msg);
        try {
            if (by != null) notifier.send(List.of(by.getUsername()), null, "Competitor prices: the search did not finish", msg, "/admin/insights/?v=competitors");
        } catch (Exception ignored) { }
    }

    /** A short reason in plain words. */
    static String why(Throwable e) {
        if (e instanceof AnthropicServiceException a) {
            String m = String.valueOf(a.getMessage()).replaceAll("\\s+", " ");
            return "Claude answered " + a.statusCode() + (a.statusCode() == 429 ? " (too many requests or no credit left)"
                    : a.statusCode() == 401 ? " (the key was not accepted)" : "") + ": " + (m.length() > 220 ? m.substring(0, 220) + "…" : m);
        }
        String all = String.valueOf(e) + (e.getCause() == null ? "" : " " + e.getCause());
        if (all.toLowerCase(Locale.ROOT).contains("timeout") || all.toLowerCase(Locale.ROOT).contains("timed out"))
            return "Claude took too long to answer; please try again";
        String m = e.getClass().getSimpleName() + (e.getMessage() == null ? "" : ": " + e.getMessage());
        return m.length() > 220 ? m.substring(0, 220) + "…" : m;
    }

    public Map<String, Object> status() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("on", on());
        m.put("configured", assistant.configured());
        m.put("running", running.get());
        LocalDateTime now = LocalDateTime.now(LAGOS);
        LocalDate next = nextSearchDay(now.toLocalDate());
        if (next.equals(now.toLocalDate()) && now.toLocalTime().isAfter(LocalTime.of(9, 20))) next = next.plusDays(28);
        m.put("next", next.toString());
        m.put("last", last);
        return m;
    }

    // ------------------------------------------------------------------ the search

    static final String GUIDE = """
            You find competitor prices for Empire International Limited, a solar installer in Nigeria. Search the web for \
            complete solar power systems or package deals on sale in Nigeria now (put Nigeria or a Nigerian city in each search): an inverter with a battery (and usually \
            solar panels), priced in naira, from installers, solar shops and marketplaces. Prefer sizes near the packages \
            listed in the request. Open each page (web fetch) and record only listings whose naira price is written on \
            that page: never a price from a search snippet, an old article or your memory, and never a price you worked \
            out. Skip "call for price", single components (a panel or a battery on its own), prices outside Nigeria, \
            and listings older than about three months where the page shows a date. Copy the price exactly as shown. \
            Give the inverter size in kVA (5000 VA is 5 kVA), the battery in kWh (a 48 V 200 Ah lithium battery is \
            about 9.6 kWh; leave it out if you cannot tell), and the panels in kWp in total (8 x 550 W is 4.4 kWp). \
            Leave out any size or detail the page does not give. The competitor is the business's name only: no phone \
            numbers, emails or people's names. Do not include empireinvestmentsintl.com. When you are done, call \
            record_prices once with up to 15 listings (an empty list if you found none you could check).""";

    private static Map<String, Object> s(String d) { return Map.of("type", "string", "description", d); }
    private static Map<String, Object> n(String d) { return Map.of("type", "number", "description", d); }

    static Tool tool() {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("type", "object");
        Map<String, Object> p = new LinkedHashMap<>();
        p.put("competitor", s("The seller's business name"));
        p.put("location", s("City or area, if the page says"));
        p.put("what_it_is", s("The listing's title or what it includes, briefly"));
        p.put("inverter_kva", n("Inverter size in kVA"));
        p.put("battery_kwh", n("Battery size in kWh in total"));
        p.put("panels_kwp", n("Panels in kWp in total"));
        p.put("includes_installation", Map.of("type", "string", "enum", List.of("Yes", "No", "Not stated")));
        p.put("price", n("The price in naira, as a plain number"));
        p.put("price_includes_vat", Map.of("type", "string", "enum", List.of("Yes", "No", "Not stated")));
        p.put("link", s("The address of the page that shows the price"));
        p.put("date_on_page", s("The date the page shows for the listing or price, if any"));
        item.put("properties", p);
        item.put("required", List.of("competitor", "what_it_is", "price", "link"));
        return Tool.builder()
                .name("record_prices")
                .description("Record the competitor listings found, each with the page that shows its price.")
                .inputSchema(Tool.InputSchema.builder()
                        .properties(Tool.InputSchema.Properties.builder()
                                .putAdditionalProperty("listings", JsonValue.from(Map.of("type", "array", "items", item))).build())
                        .required(List.of("listings"))
                        .build())
                .build();
    }

    MessageCreateParams params(List<MessageParam> messages, boolean fallbacks, boolean fetch) {
        List<String> blocked = List.of("empireinvestmentsintl.com");
        MessageCreateParams.Builder b = MessageCreateParams.builder()
                .model(StaffAssistant.MODEL)
                .maxTokens(16000L)
                .systemOfTextBlockParams(List.of(TextBlockParam.builder().text(GUIDE).build()))
                .thinking(ThinkingConfigAdaptive.builder().build())
                .outputConfig(OutputConfig.builder().effort(OutputConfig.Effort.MEDIUM).build())
                .addTool(WebSearchTool20260318.builder().maxUses(6L).blockedDomains(blocked).build())
                .addTool(tool())
                .messages(messages);
        if (fetch) b.addTool(WebFetchTool20260318.builder().maxUses(12L).maxContentTokens(15000L).blockedDomains(blocked).build());
        if (fallbacks) {
            b.putAdditionalHeader("anthropic-beta", "server-side-fallback-2026-07-01");
            b.putAdditionalBodyProperty("fallbacks", JsonValue.from("default"));
        }
        return b.build();
    }

    /** Fallbacks and page reading are dropped for the rest of a search when Claude does not accept them. */
    private boolean useFallbacks, useFetch;

    private Message call(List<MessageParam> messages) {
        var client = assistant.client().withOptions(o -> o.timeout(Duration.ofMinutes(8)));
        for (int attempt = 0; ; attempt++) {
            try {
                return client.messages().create(params(messages, useFallbacks, useFetch));
            } catch (AnthropicServiceException e) {
                String m = String.valueOf(e.getMessage()).toLowerCase(Locale.ROOT);
                if (attempt < 2 && e.statusCode() == 400 && useFallbacks && m.contains("fallback")) { useFallbacks = false; continue; }
                if (attempt < 2 && e.statusCode() == 400 && useFetch && m.contains("fetch")) {
                    log.info("Competitor prices: page reading not accepted, searching without it");
                    useFetch = false;
                    continue;
                }
                throw e;
            }
        }
    }

    /** Asks Claude for listings (following on when the search pauses), then keeps those this server can check. */
    void run(User by) {
        useFallbacks = true;
        useFetch = true;
        LocalDate today = LocalDate.now(LAGOS);
        List<Map<String, Object>> rows = ops.computedAll().getOrDefault(SHEET, List.of());
        Set<String> known = new HashSet<>();
        List<String> links = new ArrayList<>();
        for (Map<String, Object> r : rows) {
            String l = link(str(r, "source_link"));
            if (l.isEmpty()) continue;
            known.add(l + "|" + Math.round(num(r.get("price"))));
            if (!links.contains(l) && links.size() < 40) links.add(l);
        }
        String ask = "Today is " + today + ". Our packages, to compare with:\n- " + String.join("\n- ", ops.packageSizes())
                + (links.isEmpty() ? "" : "\nPages already recorded (look for others; include one again only if its price has changed):\n- " + String.join("\n- ", links))
                + "\nFind current listings and call record_prices.";
        List<MessageParam> messages = new ArrayList<>();
        messages.add(MessageParam.ofUser(ask));
        List<Listing> found = null;
        double usd = 0;
        boolean nudged = false;
        for (int i = 0; i < 5 && found == null; i++) {
            Message m = call(messages);
            if (assistant.meter != null) usd += assistant.meter.record(by, "Competitor prices", m);
            StopReason stop = m.stopReason().orElse(StopReason.END_TURN);
            if (StopReason.REFUSAL.equals(stop)) break;
            for (ContentBlock c : m.content())
                if (c.isToolUse() && "record_prices".equals(c.asToolUse().name())) {
                    try { found = listings(c.asToolUse()._input().convert(Map.class)); } catch (Exception e) { found = List.of(); }
                }
            if (found != null) break;
            messages.add(m.toParam());
            if (StopReason.PAUSE_TURN.equals(stop)) continue;
            if (nudged) break;
            messages.add(MessageParam.ofUser("Please call record_prices now with what you found."));
            nudged = true;
        }
        if (found == null) found = List.of();

        int kept = 0, notOnPage = 0, unreadable = 0, already = 0;
        List<String> news = new ArrayList<>();
        for (Listing l : found) {
            if (kept >= MAX_NEW) break;
            String url = link(l.link());
            if (url.isEmpty() || l.price() < MIN_PRICE || l.price() > MAX_PRICE || (l.kva() <= 0 && l.kwh() <= 0)) { notOnPage++; continue; }
            if (known.contains(url + "|" + Math.round(l.price()))) { already++; continue; }
            String text;
            try { text = pageText(fetch(url)); } catch (Exception | StackOverflowError e) {
                log.info("Competitor page {} not checked: {}", host(url), e.getMessage());
                unreadable++;
                continue;
            }
            if (!priceOnPage(text, l.price())) { notOnPage++; continue; }
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("date_seen", today.toString());
            row.put("competitor", tidy(l.competitor(), 80));
            row.put("location", tidy(l.location(), 60));
            row.put("what_it_is", tidy(l.what(), 200));
            if (l.kva() > 0) row.put("inverter_kva", l.kva());
            if (l.kwh() > 0) row.put("battery_kwh", l.kwh());
            if (l.kwp() > 0) row.put("panels_kwp", l.kwp());
            row.put("includes_installation", choice(l.installation()));
            row.put("price", Math.round(l.price()));
            row.put("price_vat", choice(l.vat()));
            row.put("source", source(url));
            row.put("source_link", url);
            row.put("notes", "Found automatically on " + today + "; the price was checked on the page"
                    + (l.dateOnPage().isBlank() ? "" : " (page dated " + tidy(l.dateOnPage(), 40) + ")") + ". Check the sizes.");
            try { ops.systemCreate(SHEET, row, BY); } catch (Exception e) {
                log.warn("Competitor price from {} not saved: {}", host(url), e.toString());
                notOnPage++;
                continue;
            }
            known.add(url + "|" + Math.round(l.price()));
            kept++;
            news.add(tidy(l.competitor(), 40) + ": ₦" + String.format(Locale.ENGLISH, "%,d", Math.round(l.price())) + " (" + tidy(l.what(), 60) + ")");
        }
        long ngn = assistant.meter == null ? 0 : Math.round(usd * assistant.meter.rate());
        String msg = kept + " new price" + (kept == 1 ? "" : "s") + " added from " + found.size() + " found"
                + (notOnPage > 0 ? "; " + notOnPage + " left out (price not on the page or no size)" : "")
                + (unreadable > 0 ? "; " + unreadable + " page" + (unreadable == 1 ? "" : "s") + " could not be opened" : "")
                + (already > 0 ? "; " + already + " already recorded" : "") + ". Cost about ₦" + String.format(Locale.ENGLISH, "%,d", ngn) + ".";
        last = Map.of("at", LocalDateTime.now(LAGOS).withNano(0).toString(), "message", msg, "added", kept);
        log.info("Competitor prices: {}", msg);
        Set<String> admins = notifier.staffOf(List.of(), true);
        if (kept > 0 || by != null) {
            String body = msg + (news.isEmpty() ? "" : "\n" + String.join("\n", news.subList(0, Math.min(4, news.size()))) + (news.size() > 4 ? "\n…" : ""));
            notifier.send(by != null && kept == 0 ? List.of(by.getUsername()) : admins, null,
                    "Competitor prices: " + kept + " new", body, "/admin/insights/?v=competitors");
        }
    }

    // ------------------------------------------------------------------ helpers (tested)

    static List<Listing> listings(Map<?, ?> input) {
        List<Listing> out = new ArrayList<>();
        Object arr = input == null ? null : input.get("listings");
        if (!(arr instanceof List<?> list)) return out;
        for (Object o : list) {
            if (!(o instanceof Map<?, ?> m)) continue;
            out.add(new Listing(sv(m, "competitor"), sv(m, "location"), sv(m, "what_it_is"), num(m.get("inverter_kva")),
                    num(m.get("battery_kwh")), num(m.get("panels_kwp")), sv(m, "includes_installation"), num(m.get("price")),
                    sv(m, "price_includes_vat"), sv(m, "link"), sv(m, "date_on_page")));
        }
        return out;
    }

    private static final Pattern NUMBER = Pattern.compile("(?<![\\d.,])(\\d{1,3}(?:[,. ]\\d{3})+|\\d+)(?:\\.(\\d{1,2}))?(?:\\s?(million|mil|m|k)\\b)?",
            Pattern.CASE_INSENSITIVE);

    /** True when the page shows the price: 2,450,000 / 2.450.000 / 2 450 000 / 2450000(.00), or 2.45m / 2.45 million / 850k. */
    static boolean priceOnPage(String text, double price) {
        if (text == null || price <= 0) return false;
        Matcher m = NUMBER.matcher(text.replace('\u00a0', ' ').replace('\u202f', ' '));
        while (m.find()) {
            String whole = m.group(1).replaceAll("[,. ]", "");
            double v;
            try { v = Double.parseDouble(whole + (m.group(2) == null ? "" : "." + m.group(2))); } catch (NumberFormatException e) { continue; }
            String unit = m.group(3) == null ? "" : m.group(3).toLowerCase(Locale.ROOT);
            if (unit.isEmpty()) {
                if (Math.abs(v - price) < 1) return true;
            } else {
                v *= unit.equals("k") ? 1_000 : 1_000_000;
                if (Math.abs(v - price) <= price * 0.005) return true;
            }
        }
        return false;
    }

    /** The words on a page: styles and comments out, tags to spaces (scripts kept, as prices often sit in page data). */
    static String pageText(String html) {
        if (html == null) return "";
        String t = html.replaceAll("(?is)<style[^>]*>.*?</style>", " ").replaceAll("(?s)<!--.*?-->", " ").replaceAll("<[^>]+>", " ");
        Matcher m = Pattern.compile("&#(x?)([0-9a-fA-F]+);").matcher(t);
        StringBuilder sb = new StringBuilder();
        while (m.find()) {
            String rep;
            try { rep = new String(Character.toChars(Integer.parseInt(m.group(2), m.group(1).isEmpty() ? 10 : 16))); } catch (Exception e) { rep = " "; }
            m.appendReplacement(sb, Matcher.quoteReplacement(rep));
        }
        m.appendTail(sb);
        return sb.toString().replace("&nbsp;", " ").replace("&amp;", "&").replace("&naira;", "₦").replaceAll("\\s+", " ");
    }

    /** An http(s) address without its #part; "" for anything else. */
    static String link(String raw) {
        String s = raw == null ? "" : raw.trim();
        int h = s.indexOf('#');
        if (h >= 0) s = s.substring(0, h);
        try {
            URI u = new URI(s);
            if (u.getHost() == null || !("http".equalsIgnoreCase(u.getScheme()) || "https".equalsIgnoreCase(u.getScheme()))) return "";
            if (u.getHost().toLowerCase(Locale.ROOT).endsWith("empireinvestmentsintl.com")) return "";
            return s.length() > 500 ? "" : s;
        } catch (URISyntaxException e) {
            return "";
        }
    }

    /** Only addresses on the public internet: never this server's own network. */
    static boolean publicAddress(InetAddress a) {
        if (a.isAnyLocalAddress() || a.isLoopbackAddress() || a.isSiteLocalAddress() || a.isLinkLocalAddress() || a.isMulticastAddress()) return false;
        byte[] b = a.getAddress();
        if (b.length == 16 && (b[0] & 0xfe) == 0xfc) return false;                 // fc00::/7
        if (b.length == 4 && (b[0] & 0xff) == 100 && (b[1] & 0xc0) == 64) return false; // 100.64.0.0/10
        return true;
    }

    /** What robots.txt says for every robot (User-agent: *): the longest matching Allow or Disallow wins. */
    static boolean robotsAllow(String robots, String path) {
        if (robots == null || robots.isBlank()) return true;
        String p = path == null || path.isEmpty() ? "/" : path;
        boolean inStar = false, lastWasAgent = false;
        int best = -1;
        boolean allow = true;
        for (String line : robots.split("\\r?\\n")) {
            String l = line.replaceAll("#.*", "").trim();
            int c = l.indexOf(':');
            if (c < 0) continue;
            String k = l.substring(0, c).trim().toLowerCase(Locale.ROOT), v = l.substring(c + 1).trim();
            if (k.equals("user-agent")) {
                if (!lastWasAgent) inStar = false;
                if (v.equals("*")) inStar = true;
                lastWasAgent = true;
                continue;
            }
            lastWasAgent = false;
            if (!inStar || !(k.equals("allow") || k.equals("disallow")) || v.isEmpty()) continue;
            String rule = v.replace("*", "");
            boolean end = rule.endsWith("$");
            if (end) rule = rule.substring(0, rule.length() - 1);
            boolean match = end ? p.equals(rule) : p.startsWith(rule);
            if (match && rule.length() >= best) {
                if (rule.length() > best || k.equals("allow")) allow = k.equals("allow");
                best = rule.length();
            }
        }
        return allow;
    }

    private String get(URI u) throws Exception {
        for (InetAddress a : InetAddress.getAllByName(u.getHost()))
            if (!publicAddress(a)) throw new IllegalStateException("not a public address");
        HttpRequest req = HttpRequest.newBuilder(u).timeout(Duration.ofSeconds(25))
                .header("User-Agent", "Mozilla/5.0 (compatible; EmpireOpsPriceCheck/1.0)")
                .header("Accept", "text/html,application/xhtml+xml,*/*;q=0.8").GET().build();
        HttpResponse<InputStream> res = http.send(req, HttpResponse.BodyHandlers.ofInputStream());
        int code = res.statusCode();
        if (code >= 300 && code < 400) {
            res.body().close();
            String to = res.headers().firstValue("location").orElse("");
            throw new Redirect(u.resolve(to));
        }
        try (InputStream in = res.body()) {
            if (code != 200) throw new IllegalStateException("answered " + code);
            byte[] bytes = in.readNBytes(MAX_PAGE_BYTES);
            return new String(bytes, StandardCharsets.UTF_8);
        }
    }

    private static final class Redirect extends Exception {
        final URI to;
        Redirect(URI to) { super("redirect", null, false, false); this.to = to; }
    }

    /** The page, after robots.txt says we may read it; up to 4 redirects, each checked again. */
    String fetch(String url) throws Exception {
        URI u = new URI(url);
        for (int hop = 0; hop < 5; hop++) {
            if (!("http".equalsIgnoreCase(u.getScheme()) || "https".equalsIgnoreCase(u.getScheme())) || u.getHost() == null)
                throw new IllegalStateException("not a web address");
            String robots = "";
            try { robots = get(new URI(u.getScheme(), u.getAuthority(), "/robots.txt", null, null)); } catch (Exception ignored) { }
            String path = u.getRawPath() == null || u.getRawPath().isEmpty() ? "/" : u.getRawPath();
            if (u.getRawQuery() != null) path += "?" + u.getRawQuery();
            if (!robotsAllow(robots, path)) throw new IllegalStateException("robots.txt asks robots not to read it");
            try { return get(u); } catch (Redirect r) { u = r.to; }
        }
        throw new IllegalStateException("too many redirects");
    }

    static String source(String url) {
        String h = host(url);
        if (h.contains("jiji") || h.contains("jumia") || h.contains("konga")) return "Jiji / marketplace";
        if (h.contains("facebook") || h.contains("instagram")) return "Instagram / Facebook";
        return "Website";
    }

    static String host(String url) {
        try { String h = new URI(url).getHost(); return h == null ? "" : h.toLowerCase(Locale.ROOT); } catch (Exception e) { return ""; }
    }

    static String choice(String v) {
        String s = v == null ? "" : v.trim();
        return s.equalsIgnoreCase("yes") ? "Yes" : s.equalsIgnoreCase("no") ? "No" : "Not stated";
    }

    /** Text from a web page, with phone numbers and emails taken out. */
    static String tidy(String v, int max) {
        String s = v == null ? "" : v.replaceAll("[\\w.+-]+@[\\w-]+\\.[\\w.]+", "").replaceAll("\\+?\\d[\\d\\s-]{8,}\\d", "").replaceAll("\\s+", " ").trim();
        return s.length() > max ? s.substring(0, max).trim() : s;
    }

    private static String sv(Map<?, ?> m, String k) { Object v = m.get(k); return v == null ? "" : String.valueOf(v).trim(); }

    private static String str(Map<String, Object> m, String k) { Object v = m.get(k); return v == null ? "" : String.valueOf(v).trim(); }

    static double num(Object o) {
        if (o instanceof Number x) return Double.isFinite(x.doubleValue()) ? x.doubleValue() : 0;
        if (o == null) return 0;
        try { return Double.parseDouble(String.valueOf(o).replaceAll("[^0-9.]", "")); } catch (NumberFormatException e) { return 0; }
    }
}
