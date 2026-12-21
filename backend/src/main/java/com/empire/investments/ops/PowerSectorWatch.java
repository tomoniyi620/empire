package com.empire.investments.ops;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.regex.Pattern;

/**
 * The solar and power sector watch: headlines from public news feeds (RSS), kept only when they touch solar,
 * renewable energy or what drives solar demand (tariffs, grid failures), each with a topic, whether it is an
 * opportunity or a risk for us, and what to do. Fixed rules, no AI: the advice is the rule's, the headline the paper's.
 */
final class PowerSectorWatch {

    private PowerSectorWatch() {}

    /** Publisher feeds read each morning (meant for feed readers): name and address. */
    static final Map<String, String> FEEDS = new LinkedHashMap<>();
    static {
        FEEDS.put("Nairametrics (energy)", "https://nairametrics.com/category/energy/feed/");
        FEEDS.put("Premium Times (business)", "https://www.premiumtimesng.com/category/business/business-news/feed");
        FEEDS.put("Nairametrics", "https://nairametrics.com/feed/");
    }

    record Item(String title, String link, LocalDate date, String source) { }

    record Verdict(String topic, String impact, String advice) { }

    private static Pattern p(String re) { return Pattern.compile(re, Pattern.CASE_INSENSITIVE); }

    private static final Pattern SOLAR = p("\\bsolar|renewable|green energy|clean energy|energy transition|photovoltaic|\\bpv\\b|inverter|battery storage|lithium|mini-?grid|off-?grid");
    private static final Pattern TAX = p("\\bdut(y|ies)\\b|\\bvat\\b|\\btax|customs|levy|\\bban\\b|import|tariff waiver|incentive|exempt|waiver|policy|\\bbill\\b|\\bact\\b");
    private static final Pattern GOOD_TAX = p("waiver|waive|exempt|remov|scrap|cut|reduc|incentive|suspend|zero");
    private static final Pattern BAD_TAX = p("levy|\\bban\\b|increase|hike|impose|new tax|raise");
    private static final Pattern FUNDING = p("fund|grant|loan|financ|programme|program\\b|initiative|scheme|\\brea\\b|rural electrification|dares|world bank|afdb|investment|bond|partnership|\\bmou\\b|agreement");
    private static final Pattern FACTORY = p("factory|plant|manufactur|assembl|made in nigeria|export|local production");
    private static final Pattern MODULES = p("module|panel");
    private static final Pattern OFFGRID = p("mini-?grid|off-?grid|interconnected|distributed energy|\\bder\\b|embedded generation|captive power|net metering");
    private static final Pattern TARIFF = p("tariff|band a|cost-reflective|electricity bill|electricity subsid|power subsid");
    private static final Pattern POWER = p("electric|power|nerc|disco|\\bband\\b|grid");
    private static final Pattern UP = p("increase|hike|raise|rise|up\\b|new tariff|review|jump|soar|higher");
    private static final Pattern GRID = p("grid collaps|national grid|blackout|outage|load.?shedding|power supply (drops|plunges|falls)|grid (supply )?(plunges|drops|falls)|nationwide darkness");
    private static final Pattern RULES = p("electricity act|state electricity|regulat|\\bnerc\\b|\\bniso\\b|\\bdiscos?\\b|\\btcn\\b|licen[cs]e|metering|\\bmeters?\\b");
    private static final Pattern FUEL = p("petrol|diesel|\\bpms\\b|\\bago\\b");
    private static final Pattern PRICE = p("price|cost|pump");
    private static final Pattern FOREIGN = p("egypt|ghana|kenya|south africa|ethiopia|morocco|senegal|angola|tanzania|uganda|zambia|zimbabwe|cameroon|india|pakistan|"
            + "\\buk\\b|britain|europe|\\beu\\b|u\\.s\\.|united states|america|germany|saudi|\\buae\\b|dubai|russia|ukraine|japan|australia|brazil|mexico");
    private static final Pattern NIGERIA = p("nigeria|naira|lagos|abuja|\\bfg\\b|federal government|\\bnerc\\b|\\bniso\\b|\\btcn\\b|disco|\\brea\\b|nnpc|dangote|"
            + "kano|kaduna|ogun|rivers|enugu|oyo|edo|delta|anambra|imo|plateau|katsina|bauchi|ondo|ekiti|osun|kwara|niger state|benue|abia|akwa ibom|cross river");

    /** What a headline means for us, or null when it is not about solar or what drives solar demand. */
    static Verdict classify(String title) {
        String t = title == null ? "" : title;
        // another country's news, unless it is also about Nigeria
        if (FOREIGN.matcher(t).find() && !NIGERIA.matcher(t).find()) return null;
        boolean solar = SOLAR.matcher(t).find();
        if (solar && TAX.matcher(t).find()) {
            if (GOOD_TAX.matcher(t).find())
                return new Verdict("Solar policy and tax", "Opportunity", "Equipment may get cheaper: ask suppliers for new landed prices before the next "
                        + "order, update standard costs, and tell customers solar now costs less.");
            if (BAD_TAX.matcher(t).find())
                return new Verdict("Solar policy and tax", "Risk", "Equipment may cost more: buy the stock you need before it takes effect, update "
                        + "standard costs and re-price open quotes.");
            return new Verdict("Solar policy and tax", "Watch", "Read it: check whether it changes what panels, inverters and batteries cost to bring in or sell.");
        }
        if (solar && MODULES.matcher(t).find() && FACTORY.matcher(t).find())
            return new Verdict("Local manufacturing", "Opportunity", "Compare local panels with imported ones on price, warranty and quality: local "
                    + "supply avoids the dollar and import duty.");
        if (solar && FUNDING.matcher(t).find())
            return new Verdict("Programmes and funding", "Opportunity", "Check whether we can take part: register as an installer or vendor, and offer "
                    + "financing that fits the programme to our customers.");
        if (OFFGRID.matcher(t).find())
            return new Verdict("Mini-grids and off-grid", "Opportunity", "Estates, schools, hospitals and businesses can buy power differently: offer "
                    + "solar for whole sites and talk to estate and facility managers.");
        if (TARIFF.matcher(t).find() && POWER.matcher(t).find()) {
            if (UP.matcher(t).find())
                return new Verdict("Electricity tariff", "Opportunity", "Higher grid bills make solar pay back faster: update the payback figures in "
                        + "quotes and call Band A homes and businesses.");
            return new Verdict("Electricity tariff", "Watch", "Grid prices are changing: check how it changes the savings we promise customers.");
        }
        if (GRID.matcher(t).find())
            return new Verdict("Grid failures", "Opportunity", "Blackouts push people to backup power: post a 'stay powered with solar' message on "
                    + "WhatsApp and social media, follow up open quotes, and check battery and inverter stock.");
        if (FUEL.matcher(t).find() && PRICE.matcher(t).find() && UP.matcher(t).find())
            return new Verdict("Fuel and gas", "Opportunity", "Generators cost more to run: use the generator-cost figures in Business insights when selling solar.");
        if (solar && RULES.matcher(t).find())
            return new Verdict("Regulation", "Watch", "Rules for producing and selling power are changing: watch for chances to supply estates, schools and businesses.");
        if (solar)
            return new Verdict("Other", "Watch", "Solar news: read it for marketing ideas, partners and what competitors are doing.");
        return null;
    }

    /** The items of an RSS 2.0 (or Atom) feed. External entities are off. */
    static List<Item> parse(String xml, String source) throws Exception {
        DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
        f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        f.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
        f.setExpandEntityReferences(false);
        f.setNamespaceAware(false);
        Document doc = f.newDocumentBuilder().parse(new ByteArrayInputStream(xml.trim().getBytes(StandardCharsets.UTF_8)));
        List<Item> out = new ArrayList<>();
        NodeList items = doc.getElementsByTagName("item");
        boolean atom = items.getLength() == 0;
        if (atom) items = doc.getElementsByTagName("entry");
        for (int i = 0; i < items.getLength(); i++) {
            Element e = (Element) items.item(i);
            String title = text(e, "title");
            String link = atom ? attr(e, "link", "href") : text(e, "link");
            LocalDate date = parseDate(atom ? first(text(e, "updated"), text(e, "published")) : text(e, "pubDate"));
            if (!title.isBlank() && !link.isBlank()) out.add(new Item(clean(title), link.trim(), date, source));
        }
        return out;
    }

    private static String first(String a, String b) { return a.isBlank() ? b : a; }

    private static String text(Element e, String tag) {
        NodeList n = e.getElementsByTagName(tag);
        return n.getLength() == 0 ? "" : n.item(0).getTextContent().trim();
    }

    private static String attr(Element e, String tag, String a) {
        NodeList n = e.getElementsByTagName(tag);
        return n.getLength() == 0 ? "" : ((Element) n.item(0)).getAttribute(a);
    }

    static String clean(String s) {
        return s.replaceAll("<[^>]+>", "").replace('\u2019', '\'').replace('\u2018', '\'').replace('\u2013', '-').replace('\u00a0', ' ').replace("&#8217;", "'").replace("&#8216;", "'").replace("&#8211;", "-").replace("&#8212;", "-")
                .replace("&amp;", "&").replace("&#038;", "&").replace("&quot;", "\"").replaceAll("\\s+", " ").trim();
    }

    static LocalDate parseDate(String s) {
        if (s == null || s.isBlank()) return null;
        try { return ZonedDateTime.parse(s.trim(), DateTimeFormatter.RFC_1123_DATE_TIME).withZoneSameInstant(ZoneId.of("Africa/Lagos")).toLocalDate(); } catch (Exception ignored) { }
        try { return ZonedDateTime.parse(s.trim()).withZoneSameInstant(ZoneId.of("Africa/Lagos")).toLocalDate(); } catch (Exception ignored) { }
        try { return LocalDate.parse(s.trim().substring(0, 10)); } catch (Exception ignored) { }
        return null;
    }
}
