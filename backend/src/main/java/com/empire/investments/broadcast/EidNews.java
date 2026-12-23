package com.empire.investments.broadcast;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.Month;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads Nigerian news for the announced dates of Islamic holidays (they follow the moon): "FG declares Monday,
 * Tuesday public holidays for Eid-el-Fitr", "Sultan declares Sunday as Eid day" and the like.
 */
final class EidNews {

    private EidNews() {
    }

    /** Publisher feeds (not Google News). */
    static final Map<String, String> FEEDS = new LinkedHashMap<>();
    static {
        FEEDS.put("Premium Times", "https://www.premiumtimesng.com/feed");
        FEEDS.put("Punch", "https://punchng.com/feed/");
        FEEDS.put("Vanguard", "https://www.vanguardngr.com/feed/");
        FEEDS.put("Channels TV", "https://www.channelstv.com/feed/");
        FEEDS.put("Daily Trust", "https://dailytrust.com/feed/");
    }

    record Item(String title, String text, String link, LocalDate date, String source) { }

    private static Pattern p(String re) {
        return Pattern.compile(re, Pattern.CASE_INSENSITIVE);
    }

    static final Pattern FITR = p("fitr|ramadan|ramadhan|sallah|salah|eid\\b|id-el");
    static final Pattern KABIR = p("kabir|adha|sallah|salah|eid\\b|id-el");
    static final Pattern MAULUD = p("maulud|mawlid|mouloud|prophet'?s birthday|eid-el-maulud");
    static final Pattern ANNOUNCED = p("declare|announce|approve|public holiday|work-free|holidays?\\b|moon|crescent|sighted|sighting|sultan");
    private static final Pattern MONTH_DAY = p("\\b(january|february|march|april|may|june|july|august|september|october|november|december)\\s+(\\d{1,2})(?:st|nd|rd|th)?\\b");
    private static final Pattern DAY_MONTH = p("\\b(\\d{1,2})(?:st|nd|rd|th)?(?:\\s*(?:,|and|&)\\s*\\d{1,2}(?:st|nd|rd|th)?)*\\s+(?:of\\s+)?(january|february|march|april|may|june|july|august|september|october|november|december)\\b");
    private static final Pattern WEEKDAY = p("\\b(monday|tuesday|wednesday|thursday|friday|saturday|sunday)\\b");

    /** Which of our holidays a news item is about, by name: "fitr", "kabir", "maulud" or null. */
    static String kindOf(String holidayName) {
        String n = holidayName.toLowerCase(Locale.ROOT);
        if (n.contains("fitr")) return "fitr";
        if (n.contains("kabir") || n.contains("adha")) return "kabir";
        if (n.contains("maulud") || n.contains("mawlid")) return "maulud";
        return null;
    }

    static boolean about(String kind, String text) {
        if (!ANNOUNCED.matcher(text).find()) return false;
        return switch (kind) {
            case "maulud" -> MAULUD.matcher(text).find();
            case "fitr" -> FITR.matcher(text).find() && !MAULUD.matcher(text).find() && !p("kabir|adha").matcher(text).find();
            case "kabir" -> KABIR.matcher(text).find() && !MAULUD.matcher(text).find() && !p("fitr|ramadan").matcher(text).find();
            default -> false;
        };
    }

    /**
     * The first day a news item names for the holiday, close to our current estimate: a date ("March 10") or a weekday
     * ("Monday", the next one on or after the day the news came out). Null when it names none near the estimate.
     */
    static LocalDate announcedDate(Item item, LocalDate estimate) {
        String t = item.title() + " " + item.text();
        List<LocalDate> found = new ArrayList<>();
        Matcher m = MONTH_DAY.matcher(t);
        while (m.find()) add(found, estimate, m.group(1), m.group(2));
        m = DAY_MONTH.matcher(t);
        while (m.find()) add(found, estimate, m.group(2), m.group(1));
        if (found.isEmpty()) {
            LocalDate base = item.date() == null ? estimate.minusDays(5) : item.date();
            m = WEEKDAY.matcher(t);
            while (m.find()) {
                DayOfWeek d = DayOfWeek.valueOf(m.group(1).toUpperCase(Locale.ROOT));
                LocalDate x = base;
                while (x.getDayOfWeek() != d) x = x.plusDays(1);
                found.add(x);
            }
        }
        return found.stream().filter(d -> Math.abs(d.toEpochDay() - estimate.toEpochDay()) <= 10).min(Comparator.naturalOrder()).orElse(null);
    }

    private static void add(List<LocalDate> out, LocalDate estimate, String month, String day) {
        try {
            int dd = Integer.parseInt(day);
            Month mm = Month.valueOf(month.toUpperCase(Locale.ROOT));
            for (int y = estimate.getYear() - 1; y <= estimate.getYear() + 1; y++) out.add(LocalDate.of(y, mm, dd));
        } catch (Exception ignored) {
            // not a real date
        }
    }

    /** Items of an RSS feed, with their summary. External entities are off. */
    static List<Item> parse(String xml, String source) throws Exception {
        DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
        f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        f.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
        f.setExpandEntityReferences(false);
        Document doc = f.newDocumentBuilder().parse(new ByteArrayInputStream(xml.trim().getBytes(StandardCharsets.UTF_8)));
        List<Item> out = new ArrayList<>();
        NodeList items = doc.getElementsByTagName("item");
        for (int i = 0; i < items.getLength(); i++) {
            Element e = (Element) items.item(i);
            String title = clean(text(e, "title"));
            String link = text(e, "link");
            if (title.isBlank() || link.isBlank()) continue;
            out.add(new Item(title, clean(text(e, "description")), link.trim(), date(text(e, "pubDate")), source));
        }
        return out;
    }

    private static String text(Element e, String tag) {
        NodeList n = e.getElementsByTagName(tag);
        return n.getLength() == 0 ? "" : n.item(0).getTextContent().trim();
    }

    static LocalDate date(String s) {
        try {
            return ZonedDateTime.parse(s.trim(), DateTimeFormatter.RFC_1123_DATE_TIME).toLocalDate();
        } catch (Exception e) {
            return null;
        }
    }

    static String clean(String s) {
        String t = s.replaceAll("<[^>]+>", " ").replace("&amp;", "&").replace("&#8217;", "'").replace("&#8216;", "'").replace("&#8211;", "-")
                .replace("&#038;", "&").replace("&quot;", "\"").replace("&nbsp;", " ").replace('\u2019', '\'').replaceAll("\\s+", " ").trim();
        return t.length() > 600 ? t.substring(0, 600) : t;
    }
}
