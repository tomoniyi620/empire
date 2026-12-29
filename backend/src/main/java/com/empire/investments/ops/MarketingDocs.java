package com.empire.investments.ops;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.openhtmltopdf.outputdevice.helper.BaseRendererBuilder.FontStyle;
import com.openhtmltopdf.pdfboxout.PdfRendererBuilder;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.rendering.ImageType;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageOutputStream;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDate;
import java.time.format.TextStyle;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The Own Your Power flier (3 pages) and booklet (5 pages), made by the app from today's prices: the package prices
 * (with every approved price change), the standard finance plan from Settings, the yearly maintenance fees and, on the
 * flier's page 3, the generator comparison from the latest Market figures. A cash version (no finance plans) and a
 * finance version of each. Remade by itself whenever any of those figures change, so a copy offered anywhere always
 * matches the app. Same layout and wording as the December 2026 files they replace.
 */
@Component
public class MarketingDocs {

    private static final Logger log = LoggerFactory.getLogger(MarketingDocs.class);
    private static final ObjectMapper M = new ObjectMapper();

    public enum Doc { FLIER, BOOKLET }

    /** What a package is (its parts and what it runs); the prices come from the app. */
    record Spec(String name, String shortName, String label, int panels, int invCount, int invKva, int batCount, int batKwh,
                String flierText, String bookletText) {
        boolean solar() { return panels > 0; }
    }

    static final List<Spec> HOME = List.of(
            new Spec("Starter (1 bed)", "Starter", "1 BEDROOM", 6, 1, 6, 1, 10,
                    "Solar panels, inverter and battery. Runs lights, fans, TV, fridge, freezer, WiFi, daytime washing machine and 1 inverter AC (6–8 hrs).",
                    "Runs lights, fans, TV, fridge, freezer, WiFi, a daytime washing machine and 1 inverter AC (6–8 hrs)."),
            new Spec("Standard (2 bed)", "Standard", "2 BEDROOM", 10, 1, 10, 1, 15,
                    "Solar panels, inverter and battery. Everything in Starter plus 2 inverter ACs (6–8 hrs each), water pump and washing machine.",
                    "Adds a 2nd inverter AC (6–8 hrs each), water pump and washing machine, with limited microwave and electric cooker use."),
            new Spec("Premium (3 bed)", "Premium", "3 BEDROOM", 12, 1, 10, 2, 15,
                    "Solar panels, inverter and battery. Standard plus 2 inverter ACs overnight, daytime pump and washing machine, kettle and iron.",
                    "2 inverter ACs overnight, daytime water pump and washing machine, kettle and iron, with limited microwave, cooker and water heater."),
            new Spec("Heavy (4 bed)", "Heavy", "4 BEDROOM", 16, 2, 10, 3, 15,
                    "Solar panels, inverter and battery. Everything in Premium plus up to 4 inverter ACs (staggered), 2 freezers and a daytime washing machine.",
                    "Up to 4 inverter ACs (staggered), fridge, 2 freezers, daytime washing machine, limited heavy appliances."),
            new Spec("Heavy (5 bed)", "Heavy", "5 BEDROOM", 24, 2, 10, 4, 15,
                    "Solar panels, inverter and battery. Up to 6 inverter ACs (staggered), 2 fridges, 2 freezers, limited heavy appliances.",
                    "Up to 6 inverter ACs (staggered), 2 fridges, 2 freezers, limited heavy appliances."));

    static final List<Spec> BASIC = List.of(
            new Spec("Basic Lite", "Basic Lite", "ESSENTIALS", 0, 1, 3, 1, 5,
                    "Inverter and battery. Runs lights, fans, TV, fridge, WiFi, laptop and phones, plus 1 inverter AC (2–3 hrs).",
                    "Runs lights, fans, TV, fridge, WiFi, laptop and phones, plus 1 inverter AC (2–3 hrs)."),
            new Spec("Basic Plus", "Basic Plus", "SMALL HOME", 0, 1, 6, 1, 10,
                    "Inverter and battery. Adds a freezer, 1 inverter AC (6–8 hrs), and washing machine, kettle, iron or microwave (one at a time).",
                    "Adds a freezer, 1 inverter AC (6–8 hrs), and washing machine, kettle, iron or microwave (one at a time)."),
            new Spec("Basic Max", "Basic Max", "SMALL HOME+", 0, 1, 6, 1, 15,
                    "Inverter and battery. 2 inverter ACs (5–6 hrs each), fridge, freezer, washing machine, kettle, iron or microwave.",
                    "2 inverter ACs (5–6 hrs each), fridge, freezer, washing machine, kettle, iron or microwave."));

    static final int PANEL_W = 620;
    static final String PHONE = "09066059936", EMAIL = "info@empireinvestmentsintl.com", ADDRESS = "11 Crescent C Close House 7, Kado Estate, Abuja",
            RC = "RC 1224024", MOTTO = "Powering Progress. Moving Possibilities. Building Legacies.";

    /** Everything the documents print: when any of it changes, they are made again. */
    record Inputs(Map<String, Double> prices, Map<String, Map<String, Double>> finance, Map<String, Double> maint,
                  Map<String, String> daily, double minDep, int term, boolean maintInLoan, Map<String, Object> gen, String signature) {

        double price(String n) { return prices.getOrDefault(n, 0d); }
        Map<String, Double> plan(String n) { return finance.getOrDefault(n, Map.of()); }
        String daily(String n) { return daily.getOrDefault(n, "").replace("-", "–"); }
        int depPct() { return (int) Math.round(minDep * 100); }
        /** VAT on solar equipment suspended today (Nigeria Tax Act 2025): the prices carry no VAT. */
        boolean vatOff() { return gen != null && Boolean.TRUE.equals(gen.get("vatSuspended")); }
        /** "excl. VAT", or that there is none on the equipment while it is suspended. */
        String exVat() { return vatOff() ? "no VAT on solar equipment" : "excl. VAT"; }
        String exVatLong() { return vatOff() ? "no VAT on solar equipment (Nigeria Tax Act 2025)" : "excluding VAT"; }
    }

    private final OpsService service;
    private final OpsSchema schema;
    private volatile Inputs inputs;
    private volatile long inputsAt;
    private final Map<String, Made> made = new ConcurrentHashMap<>();
    private static volatile String logo;

    /** One made document: its PDF and the picture of each page. */
    record Made(String signature, byte[] pdf, List<byte[]> pages, long at) { }

    public MarketingDocs(OpsService service, OpsSchema schema) {
        this.service = service;
        this.schema = schema;
    }

    // ------------------------------------------------------------------ inputs and making

    /** Today's figures, read again at most once a minute. */
    public Inputs inputs() {
        long now = System.currentTimeMillis();
        Inputs in = inputs;
        if (in != null && now - inputsAt < 60_000) return in;
        Map<String, List<Map<String, Object>>> data = service.computedAll();
        JsonNode settings = service.settings();
        OpsCalculator c = new OpsCalculator(data, settings, schema.packages(), LocalDate.now(java.time.ZoneId.of("Africa/Lagos")));
        c.run();
        Map<String, Double> maint = new LinkedHashMap<>();
        Map<String, String> daily = new LinkedHashMap<>();
        for (JsonNode p : schema.packages()) {
            maint.put(p.path("name").asText(), p.path("maintFee").asDouble(0));
            daily.put(p.path("name").asText(), p.path("dailyUse").asText(""));
        }
        Map<String, Object> gen = new LinkedHashMap<>(RunningCosts.forPackages(data, settings, schema.packages(), c.packagePrices()));
        gen.put("vatSuspended", OpsCalculator.vatSuspendedOn(settings, LocalDate.now(java.time.ZoneId.of("Africa/Lagos"))));
        in = build(new TreeMap<>(c.packagePrices()), c.packageFinance(), maint, daily,
                settings.path("minDeposit").asDouble(0.6), settings.path("termMonths").asInt(12),
                "yes".equalsIgnoreCase(settings.path("maintInLoan").asText("")), gen);
        inputs = in;
        inputsAt = now;
        return in;
    }

    static Inputs build(Map<String, Double> prices, Map<String, Map<String, Double>> finance, Map<String, Double> maint,
                        Map<String, String> daily, double minDep, int term, boolean maintInLoan, Map<String, Object> gen) {
        Map<String, Object> sig = new LinkedHashMap<>();
        sig.put("v", 2);   // the layout: raise when the design changes, so every copy is made again
        sig.put("prices", prices);
        sig.put("finance", finance);
        sig.put("maint", maint);
        sig.put("daily", daily);
        sig.put("terms", List.of(minDep, term, maintInLoan));
        Map<String, Object> g = new LinkedHashMap<>(gen);
        g.remove("catalogue");
        sig.put("gen", g);
        String hash;
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(M.writeValueAsBytes(sig));
            hash = HexFormat.of().formatHex(d, 0, 8);
        } catch (Exception e) {
            hash = Integer.toHexString(sig.toString().hashCode());
        }
        return new Inputs(prices, finance, maint, daily, minDep, term, maintInLoan, gen, hash);
    }

    /** The document with today's figures, made now if they changed since it was last made. */
    public Made get(Doc doc, boolean finance) {
        Inputs in = inputs();
        String key = doc + (finance ? "-finance" : "-cash");
        Made m = made.get(key);
        if (m != null && m.signature().equals(in.signature())) return m;
        synchronized (this) {
            m = made.get(key);
            if (m != null && m.signature().equals(in.signature())) return m;
            long t = System.currentTimeMillis();
            byte[] pdf = render(html(doc, finance, in));
            m = new Made(in.signature(), pdf, pictures(pdf), System.currentTimeMillis());
            made.put(key, m);
            log.info("Made the {} ({}) from today's prices in {} ms ({})", doc.name().toLowerCase(), finance ? "finance" : "cash",
                    System.currentTimeMillis() - t, in.signature());
            return m;
        }
    }

    static byte[] render(String html) {
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PdfRendererBuilder b = new PdfRendererBuilder();
            b.useFastMode();
            for (Object[] f : new Object[][]{{"Regular", 400}, {"SemiBold", 600}, {"Bold", 700}, {"ExtraBold", 800}, {"Black", 900}}) {
                String file = "fonts/Inter-" + f[0] + ".ttf";
                b.useFont(() -> MarketingDocs.class.getClassLoader().getResourceAsStream(file), "Inter", (Integer) f[1], FontStyle.NORMAL, true);
            }
            b.withHtmlContent(html, null);
            b.toStream(out);
            b.run();
            return out.toByteArray();
        } catch (Exception e) {
            throw new IllegalStateException("Could not make the PDF: " + e.getMessage(), e);
        }
    }

    /** A JPEG of each page, 909 pixels wide like the built-in pictures. */
    static List<byte[]> pictures(byte[] pdf) {
        List<byte[]> out = new ArrayList<>();
        try (PDDocument d = PDDocument.load(pdf)) {
            PDFRenderer r = new PDFRenderer(d);
            for (int i = 0; i < d.getNumberOfPages(); i++) {
                BufferedImage img = r.renderImageWithDPI(i, 110, ImageType.RGB);
                ByteArrayOutputStream b = new ByteArrayOutputStream();
                ImageWriter w = ImageIO.getImageWritersByFormatName("jpeg").next();
                ImageWriteParam p = w.getDefaultWriteParam();
                p.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
                p.setCompressionQuality(0.86f);
                try (ImageOutputStream ios = ImageIO.createImageOutputStream(b)) {
                    w.setOutput(ios);
                    w.write(null, new IIOImage(img, null, null), p);
                } finally {
                    w.dispose();
                }
                out.add(b.toByteArray());
            }
        } catch (Exception e) {
            throw new IllegalStateException("Could not make the page pictures: " + e.getMessage(), e);
        }
        return out;
    }

    // ------------------------------------------------------------------ the pages

    static String html(Doc doc, boolean fin, Inputs in) {
        StringBuilder h = new StringBuilder();
        h.append("<!DOCTYPE html><html><head><meta charset=\"utf-8\"/><title>")
                .append(doc == Doc.FLIER ? "Own Your Power Flier" : "Own Your Power Booklet").append("</title><style>").append(CSS).append("</style></head><body>");
        if (doc == Doc.FLIER) {
            h.append(flierHome(fin, in)).append(flierBasic(fin, in));
            if (Boolean.TRUE.equals(in.gen().get("available"))) h.append(flierGenerator(in));
        } else {
            h.append(bookletCover(fin)).append(bookletOverview(fin, in)).append(bookletHome(fin, in))
                    .append(bookletBasic(fin, in)).append(bookletLoads(fin, in));
        }
        // the last page must not push an empty page after it
        int last = h.lastIndexOf("<div class=\"page");
        h.replace(last, last + "<div class=\"page".length(), "<div class=\"page last");
        return h.append("</body></html>").toString();
    }

    private static final String NAVY = "#0A1F3C", GOLD = "#F5A623";

    static final String CSS = """
            @page { size: 794px 1123px; margin: 0; }
            * { margin: 0; padding: 0; }
            body { font-family: Inter; color: #0A1F3C; font-size: 11px; }
            .page { width: 794px; height: 1123px; position: relative; overflow: hidden; background: #F5F1E6; page-break-after: always; }
            .page.last { page-break-after: auto; }
            .dark { background: #0A1F3C; }
            .in { position: absolute; left: 40px; top: 28px; width: 714px; }
            .hero { background: #0A1F3C; border-radius: 20px; color: #fff; position: relative; }
            .eyebrow { color: #F5A623; font-size: 11px; font-weight: 800; letter-spacing: 2.2px; }
            .rc { color: #fff; font-size: 11px; font-weight: 800; letter-spacing: 2.2px; white-space: nowrap; }
            .h1 { font-weight: 900; font-size: 45px; line-height: 44px; letter-spacing: -1px; }
            .gold { color: #F5A623; }
            .sub { color: #D5DCE8; font-size: 12.5px; line-height: 18px; }
            .row { width: 100%; }
            .sectitle { font-size: 19px; font-weight: 800; letter-spacing: -0.3px; }
            .note { color: #5B6472; font-size: 10.5px; text-align: right; }
            table.grid { border-collapse: separate; border-spacing: 0; width: 100%; }
            table.grid td { vertical-align: top; }
            .card { background: #fff; border: 1px solid #E5DFD0; border-radius: 14px; position: relative; }
            .lbl { color: #A0561C; font-size: 8.5px; font-weight: 800; letter-spacing: 1.6px; }
            .name { font-size: 23px; font-weight: 800; letter-spacing: -0.4px; line-height: 27px; }
            .est { color: #5B6472; font-size: 11.5px; }
            .desc { font-size: 10.5px; line-height: 15.5px; color: #1F2A3C; }
            .cap { color: #5B6472; font-size: 8.5px; font-weight: 700; letter-spacing: 1.6px; }
            .price { font-size: 24px; font-weight: 900; letter-spacing: -0.5px; line-height: 28px; }
            .dash { border-top: 1px dashed #D7CDB4; }
            table.kv { width: 100%; border-collapse: collapse; }
            table.kv td { font-size: 11px; color: #5B6472; padding: 1.5px 0; white-space: nowrap; }
            table.kv td.v { text-align: right; color: #0A1F3C; font-weight: 700; }
            .band { background: #0A1F3C; border-radius: 9px; color: #fff; text-align: center; }
            .band b { color: #F5A623; font-weight: 800; }
            .chip { background: #FFF3DC; border: 1px solid #E8B467; color: #8A5A1E; border-radius: 10px; font-size: 8px; font-weight: 800; letter-spacing: 1px; padding: 2px 7px; }
            .goldbox { background: #F5A623; border-radius: 14px; color: #0A1F3C; }
            .navybox { background: #0A1F3C; border-radius: 14px; color: #fff; }
            .refer { color: #F5A623; font-weight: 900; font-size: 19px; line-height: 19px; }
            .small { color: #5B6472; font-size: 8.5px; line-height: 12px; }
            .foot { position: absolute; left: 40px; bottom: 20px; width: 714px; }
            .footline { border-top: 1px solid #DDD5C2; }
            .footsmall { font-size: 11px; line-height: 16px; color: #1F2A3C; }
            .motto { font-size: 10px; font-weight: 700; text-align: center; color: #0A1F3C; }
            .logo { width: 62px; height: 58px; border: 1px solid #E5DFD0; border-radius: 8px; background: #fff; }
            .step { background: #fff; border: 1px solid #E5DFD0; border-radius: 12px; }
            .stepn { color: #A0561C; font-size: 9px; font-weight: 800; letter-spacing: 1.6px; }
            .steph { font-size: 15px; font-weight: 800; }
            .stept { font-size: 10.5px; line-height: 15px; color: #3B4556; }
            .bhead { position: absolute; left: 40px; top: 26px; width: 714px; border-bottom: 2px solid #0A1F3C; padding-bottom: 7px; }
            .bhead td { font-size: 10px; font-weight: 800; letter-spacing: 2px; }
            .btitle { font-size: 33px; font-weight: 900; letter-spacing: -0.8px; line-height: 38px; }
            .bsub { color: #5B6472; font-size: 11.5px; line-height: 16px; }
            .spec { background: #F1ECE0; border-radius: 9px; }
            .spec.none { background: #FFF3DC; border: 1px solid #E8B467; }
            .speccap { color: #5B6472; font-size: 8px; font-weight: 800; letter-spacing: 1.4px; }
            .specv { font-size: 14.5px; font-weight: 800; }
            .specs { color: #5B6472; font-size: 9px; }
            table.glance { width: 100%; border-collapse: collapse; background: #fff; }
            table.glance th { background: #0A1F3C; color: #fff; font-size: 8.5px; font-weight: 800; letter-spacing: 1px; text-align: left; padding: 7px 8px; }
            table.glance td { font-size: 10.5px; padding: 5px 8px; border-bottom: 1px solid #EFEAE0; }
            table.load { width: 100%; border-collapse: collapse; background: #fff; }
            table.load th { background: #0A1F3C; color: #fff; font-size: 8.5px; font-weight: 800; padding: 5px 3px; text-align: center; line-height: 11px; }
            table.load td { font-size: 9.5px; padding: 0 3px; height: 23px; border-bottom: 1px solid #EFEAE0; text-align: center; font-weight: 700; }
            table.load td.a { text-align: left; font-weight: 700; padding-left: 8px; }
            .yes { color: #1E7A4F; } .no { color: #A3A9B3; font-weight: 400; } .mid { color: #9A5B13; background: #FFF6E6; }
            table.gen { width: 100%; border-collapse: collapse; background: #fff; }
            table.gen th { color: #fff; font-size: 10px; font-weight: 700; text-align: left; padding: 9px 10px; line-height: 13px; }
            table.gen td { padding: 7px 10px; border-bottom: 1px solid #EFEAE0; font-size: 12px; }
            """;

    // ---------- pieces

    static String money(double v) { return "₦" + String.format(Locale.ENGLISH, "%,.0f", v); }

    static String esc(String s) { return s == null ? "" : s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;"); }

    static String nb(String s) { return esc(s).replace(" × ", "&#160;×&#160;"); }

    private static String logoImg(int w, int hgt) {
        String l = logo();
        return l.isEmpty() ? "" : "<img src=\"" + l + "\" style=\"width:" + w + "px;height:" + hgt + "px;\"/>";
    }

    /** The company logo as a picture inside the page (empty if the app has no copy of it). */
    static String logo() {
        String l = logo;
        if (l != null) return l;
        try (InputStream in = MarketingDocs.class.getClassLoader().getResourceAsStream("static/images/logo.png")) {
            if (in == null) return logo = "";
            BufferedImage src = ImageIO.read(in);
            int w = 240, hh = (int) Math.round(240.0 * src.getHeight() / src.getWidth());
            BufferedImage img = new BufferedImage(w, hh, BufferedImage.TYPE_INT_RGB);
            java.awt.Graphics2D g = img.createGraphics();
            g.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, java.awt.RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            g.setColor(Color.WHITE);
            g.fillRect(0, 0, w, hh);
            g.drawImage(src, 0, 0, w, hh, null);
            g.dispose();
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            ImageIO.write(img, "png", b);
            return logo = "data:image/png;base64," + Base64.getEncoder().encodeToString(b.toByteArray());
        } catch (Exception e) {
            return logo = "";
        }
    }

    /** The faint grid on the booklet cover. */
    private static String gridPattern() {
        BufferedImage img = new BufferedImage(48, 48, BufferedImage.TYPE_INT_RGB);
        java.awt.Graphics2D g = img.createGraphics();
        g.setColor(new Color(0x0A, 0x1F, 0x3C));
        g.fillRect(0, 0, 48, 48);
        g.setColor(new Color(0x1A, 0x31, 0x52));
        g.drawLine(0, 0, 47, 0);
        g.drawLine(0, 0, 0, 47);
        g.dispose();
        try {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            ImageIO.write(img, "png", b);
            return "data:image/png;base64," + Base64.getEncoder().encodeToString(b.toByteArray());
        } catch (Exception e) {
            return "";
        }
    }

    private static String footer() {
        return "<div class=\"foot\"><div class=\"footline\" style=\"height:12px;\"></div>"
                + "<table class=\"row\" style=\"border-collapse:collapse;\"><tr><td style=\"width:74px;vertical-align:top;\"><div class=\"logo\">"
                + "<div style=\"padding:3px 4px;\">" + logoImg(54, 50) + "</div></div></td>"
                + "<td style=\"vertical-align:top;\" class=\"footsmall\"><b>Empire International Limited</b> · " + RC + "<br/>Call or chat: <b>" + PHONE
                + "</b> · Email: <b>" + EMAIL + "</b><br/>" + ADDRESS + "</td></tr></table>"
                + "<div class=\"motto\" style=\"margin-top:4px;\">" + MOTTO + "</div></div>";
    }

    /** The Empire solar panel, inverter and battery drawings. */
    static String panel(int w, int hgt, int cols, int rows) {
        StringBuilder t = new StringBuilder("<div style=\"width:" + w + "px;height:" + hgt + "px;background:#1F4E8C;border:3px solid #DCE6F5;border-radius:7px;position:relative;\">"
                + "<table style=\"border-collapse:collapse;width:" + w + "px;height:" + hgt + "px;\">");
        for (int r = 0; r < rows; r++) {
            t.append("<tr>");
            for (int c = 0; c < cols; c++)
                t.append("<td style=\"border-right:").append(c < cols - 1 ? "1px solid #6F93C8" : "0").append(";border-bottom:")
                        .append(r < rows - 1 ? "1px solid #6F93C8" : "0").append(";\"></td>");
            t.append("</tr>");
        }
        t.append("</table><div style=\"position:absolute;left:0;top:").append(hgt / 2 - 12).append("px;width:").append(w)
                .append("px;text-align:center;\"><span style=\"background:#0A1F3C;color:#F5A623;font-size:11px;font-weight:800;letter-spacing:2.5px;padding:5px 12px;border-radius:4px;\">EMPIRE</span></div></div>");
        return t.toString();
    }

    static String inverter(int w, int hgt) {
        return "<div style=\"width:" + w + "px;height:" + hgt + "px;background:#E8EEF7;border:3px solid #A9BEDD;border-radius:10px;text-align:center;\">"
                + "<div style=\"margin:10px 12px 0 12px;height:" + (hgt / 3) + "px;background:#0A1F3C;border-radius:6px;text-align:left;\">"
                + "<div style=\"padding-top:" + (hgt / 9) + "px;padding-left:10px;\"><span style=\"display:inline-block;width:7px;height:7px;border-radius:4px;background:#2ECC71;\"></span>"
                + "<span style=\"display:inline-block;width:" + (w / 3) + "px;height:4px;background:#F5A623;border-radius:2px;margin-left:8px;\"></span></div>"
                + "<div style=\"padding-left:25px;padding-top:3px;\"><span style=\"display:inline-block;width:" + (w / 4) + "px;height:4px;background:#7FA6DD;border-radius:2px;\"></span></div></div>"
                + "<div style=\"font-size:12px;font-weight:800;letter-spacing:2.2px;margin-top:8px;color:#0A1F3C;\">EMPIRE</div>"
                + "<div style=\"font-size:8px;font-weight:600;letter-spacing:2px;color:#4B5566;\">INVERTER</div></div>";
    }

    static String battery(int w, int hgt) {
        return "<div style=\"width:" + w + "px;height:" + hgt + "px;background:#0A1F3C;border:3px solid #7FA6DD;border-radius:10px;text-align:center;\">"
                + "<div style=\"margin:10px 12px 0 12px;height:8px;background:#2ECC71;border-radius:4px;\"></div>"
                + "<div style=\"font-size:12px;font-weight:800;letter-spacing:2.2px;margin-top:" + Math.max(6, hgt / 6) + "px;color:#F5A623;\">EMPIRE</div>"
                + "<div style=\"font-size:7.5px;font-weight:700;letter-spacing:1px;color:#fff;\">LITHIUM BATTERY</div></div>";
    }

    private static String financeRows(Inputs in, Spec s, boolean bold) {
        Map<String, Double> p = in.plan(s.name());
        double maint = in.maint().getOrDefault(s.name(), 0d);
        return "<table class=\"kv\"><tr><td>Minimum deposit</td><td class=\"v\">" + money(p.getOrDefault("deposit", 0d)) + "</td></tr>"
                + "<tr><td>Amount financed" + (in.maintInLoan() ? " *" : "") + "</td><td class=\"v\">" + money(p.getOrDefault("financed", 0d)) + "</td></tr>"
                + "<tr><td>Yearly maintenance</td><td class=\"v\">" + money(maint) + "</td></tr></table>";
    }

    private static String monthlyBand(Inputs in, Spec s, int hgt, int size) {
        Map<String, Double> p = in.plan(s.name());
        return "<div class=\"band\" style=\"height:" + hgt + "px;line-height:" + hgt + "px;font-size:" + (size - 4) + "px;\"><b style=\"font-size:" + size + "px;\">"
                + money(p.getOrDefault("monthly", 0d)) + "</b> / month × " + in.term() + "</div>";
    }

    private static String cashBand(int hgt) {
        return "<div class=\"band\" style=\"height:" + hgt + "px;line-height:" + hgt + "px;font-size:11px;font-weight:700;\">Supplied and <b>installed</b></div>";
    }

    private static String maintRow(Inputs in, Spec s) {
        return "<table class=\"kv\"><tr><td>Maintenance / yr <span style=\"font-size:9px;\">(optional)</span></td><td class=\"v\">"
                + money(in.maint().getOrDefault(s.name(), 0d)) + "</td></tr></table>";
    }

    private static String priceOrCall(Inputs in, Spec s) {
        double p = in.price(s.name());
        return p > 0 ? money(p) : "Call us";
    }

    // ---------- flier

    /** A package card on the flier: 5 on page 1, 3 on page 2. */
    private static String flierCard(boolean fin, Inputs in, Spec s, int hgt) {
        StringBuilder c = new StringBuilder("<div class=\"card\" style=\"height:" + hgt + "px;\"><div style=\"padding:17px 17px 0 17px;\">");
        c.append("<table class=\"row\" style=\"border-collapse:collapse;\"><tr><td class=\"lbl\">").append(esc(s.label())).append("</td>");
        if (!s.solar()) c.append("<td style=\"text-align:right;\"><span class=\"chip\">NO PANELS</span></td>");
        c.append("</tr></table>");
        c.append("<div class=\"name\" style=\"margin-top:3px;\">").append(esc(s.shortName())).append("</div>");
        c.append("<div class=\"est\">Est. use ").append(in.daily(s.name())).append(" kWh/day</div>");
        c.append("<div class=\"desc\" style=\"margin-top:6px;height:66px;\">").append(esc(s.flierText())).append("</div></div>");
        // the price block sits at the bottom of the card
        c.append("<div style=\"position:absolute;left:17px;bottom:15px;width:").append(196).append("px;\">");
        c.append("<div class=\"cap\">").append(fin ? "CASH PRICE" : "PRICE").append("</div><div class=\"price\">").append(priceOrCall(in, s)).append("</div>");
        c.append("<div class=\"dash\" style=\"margin:7px 0 6px 0;\"></div>");
        if (fin && in.price(s.name()) > 0) {
            c.append("<div class=\"cap\" style=\"margin-bottom:3px;\">OR FINANCE IT</div>").append(financeRows(in, s, false))
                    .append("<div style=\"height:9px;\"></div>").append(monthlyBand(in, s, 37, 15));
        } else {
            c.append(maintRow(in, s)).append("<div style=\"height:8px;\"></div>").append(cashBand(31));
        }
        return c.append("</div></div>").toString();
    }

    private static String flierHome(boolean fin, Inputs in) {
        StringBuilder p = new StringBuilder("<div class=\"page\"><div class=\"in\">");
        p.append("<div class=\"hero\" style=\"height:226px;\"><div style=\"position:absolute;left:34px;top:26px;width:360px;\">")
                .append("<div class=\"eyebrow\">EMPIRE INTERNATIONAL LIMITED</div><div class=\"h1\" style=\"margin-top:8px;\">OWN YOUR<br/><span class=\"gold\">POWER.</span></div>")
                .append("<div class=\"sub\" style=\"margin-top:12px;\">Solar panels, inverter and battery systems, supplied and professionally installed. ")
                .append(fin ? "Pay cash, or own it with a " + in.term() + "-month plan." : "One clear price on every package.").append("</div></div>")
                .append("<div style=\"position:absolute;left:432px;top:28px;\">").append(panel(136, 98, 3, 2)).append("</div>")
                .append("<div style=\"position:absolute;left:579px;top:28px;\">").append(inverter(100, 86)).append("</div>")
                .append("<div style=\"position:absolute;left:579px;top:126px;\">").append(battery(100, 66)).append("</div></div>");
        p.append("<table class=\"row\" style=\"margin-top:16px;border-collapse:collapse;\"><tr><td class=\"sectitle\">Home Series · 1 to 5 bedrooms</td>")
                .append("<td class=\"note\">All prices in Naira (₦) · " + in.exVat() + "</td></tr></table>");
        int hgt = fin ? 342 : 318;
        p.append("<table class=\"grid\" style=\"margin-top:10px;\"><tr>");
        for (int i = 0; i < 3; i++) p.append(cell(i)).append(flierCard(fin, in, HOME.get(i), hgt)).append("</td>");
        p.append("</tr><tr><td colspan=\"3\" style=\"height:14px;\"></td></tr><tr>");
        for (int i = 3; i < 5; i++) p.append(cell(i - 3)).append(flierCard(fin, in, HOME.get(i), hgt)).append("</td>");
        p.append(cell(2)).append("<div class=\"goldbox\" style=\"height:").append(hgt).append("px;\"><div style=\"padding:17px;\">")
                .append("<div style=\"font-size:21px;font-weight:900;line-height:22px;\">Custom configurations available</div>")
                .append("<div class=\"desc\" style=\"margin-top:9px;color:#0A1F3C;\">Personalized systems for your home, or commercial applications for shops, offices and businesses. Basic Series (inverter and battery, no solar panels) is on page 2.</div>")
                .append("<div class=\"desc\" style=\"margin-top:9px;font-weight:800;color:#0A1F3C;\">Call or chat ").append(PHONE).append(" to discuss your needs.</div>")
                .append("<div class=\"desc\" style=\"margin-top:9px;font-weight:800;color:#0A1F3C;\">Refer a client and earn a tiered referral payment.</div>")
                .append("<div class=\"desc\" style=\"margin-top:9px;font-weight:800;color:#0A1F3C;\">We also supply parts to other installers.</div>");
        if (fin && in.maintInLoan())
            p.append("<div style=\"margin-top:9px;font-size:8.5px;line-height:12px;\">* Includes first-year yearly maintenance, mandatory with finance and optional for cash.</div>");
        p.append("</div></div></td></tr></table>");
        return p.append("</div>").append(footer()).append("</div>").toString();
    }

    private static String cell(int i) {
        return "<td style=\"width:228px;padding-left:" + (i == 0 ? 0 : 15) + "px;\">";
    }

    private static String steps(boolean fin, Inputs in, boolean booklet) {
        String[][] s = fin ? new String[][]{
                {"Choose", booklet ? "Pick the package that fits your home or business." : "Pick the package that fits your home and appliances."},
                {"Pay deposit", "Pay cash in full, or the minimum deposit if financing."},
                {"We install", booklet ? "We supply, install and set up your system." : "Our team supplies and installs your inverter and battery, with panels on Home Series."},
                {"Pay monthly", "Spread the balance over " + in.term() + " monthly payments."}}
                : new String[][]{
                {"Choose", booklet ? "Pick the package that fits your home or business." : "Pick the package that fits your home and appliances."},
                {"Pay", "Pay the package price in full to confirm your order."},
                {"We install", booklet ? "We supply, install and set up your system." : "Our team supplies and installs your inverter and battery, with panels on Home Series."},
                {"We support", "Optional yearly maintenance and tech support keeps your system running well."}};
        StringBuilder t = new StringBuilder("<table class=\"grid\"><tr>");
        for (int i = 0; i < 4; i++)
            t.append("<td style=\"width:168px;padding-left:").append(i == 0 ? 0 : 13).append("px;\"><div class=\"step\" style=\"height:").append(booklet ? 98 : 112)
                    .append("px;\"><div style=\"padding:12px 13px;\"><div class=\"stepn\">STEP ").append(i + 1).append("</div><div class=\"steph\">").append(s[i][0])
                    .append("</div><div class=\"stept\" style=\"margin-top:3px;\">").append(esc(s[i][1])).append("</div></div></div></td>");
        return t.append("</tr></table>").toString();
    }

    private static String referBand(int hgt) {
        return "<div class=\"navybox\" style=\"height:" + hgt + "px;\"><table class=\"row\" style=\"border-collapse:collapse;height:" + hgt + "px;\"><tr>"
                + "<td style=\"width:118px;padding-left:20px;\" class=\"refer\">REFER<br/>AND EARN<br/>TIERED</td>"
                + "<td style=\"font-size:12px;line-height:18px;padding-right:22px;\">Refer a client to Empire International Limited and earn a tiered referral payment on the package they buy. Call or chat "
                + PHONE + " for details.</td></tr></table></div>";
    }

    private static String flierBasic(boolean fin, Inputs in) {
        StringBuilder p = new StringBuilder("<div class=\"page\"><div class=\"in\">");
        p.append("<div class=\"hero\" style=\"height:176px;\"><div style=\"position:absolute;left:34px;top:24px;width:400px;\">")
                .append("<div class=\"eyebrow\">EMPIRE INTERNATIONAL LIMITED</div><div class=\"h1\" style=\"margin-top:6px;font-size:37px;line-height:37px;\">BASIC SERIES.<br/><span class=\"gold\">Power essentials.</span></div>")
                .append("<div class=\"sub\" style=\"margin-top:9px;\">Compact inverter and battery systems for apartments and smaller loads, professionally installed.</div></div>")
                .append("<div class=\"rc\" style=\"position:absolute;right:34px;top:24px;\">").append(RC).append("</div>")
                .append("<div style=\"position:absolute;left:452px;top:56px;\">").append(inverter(110, 92)).append("</div>")
                .append("<div style=\"position:absolute;left:574px;top:56px;\">").append(battery(110, 72)).append("</div></div>");
        p.append("<table class=\"row\" style=\"margin-top:14px;border-collapse:collapse;\"><tr><td class=\"sectitle\">Basic Series · Lite, Plus and Max</td>")
                .append("<td class=\"note\">Inverter and battery only · prices in Naira (₦) · " + in.exVat() + "</td></tr></table>");
        int hgt = fin ? 350 : 322;
        p.append("<table class=\"grid\" style=\"margin-top:9px;\"><tr>");
        for (int i = 0; i < 3; i++) p.append(cell(i)).append(flierCard(fin, in, BASIC.get(i), hgt)).append("</td>");
        p.append("</tr></table>");
        p.append("<table class=\"row\" style=\"margin-top:14px;border-collapse:collapse;\"><tr><td class=\"sectitle\" style=\"font-size:17px;\">How to own your power</td>")
                .append("<td class=\"note\">Simple, in four steps</td></tr></table><div style=\"height:7px;\"></div>").append(steps(fin, in, false));
        int gb = fin ? 80 : 92;
        p.append("<div class=\"goldbox\" style=\"margin-top:").append(fin ? 9 : 11).append("px;height:").append(gb).append("px;\"><table class=\"row\" style=\"border-collapse:collapse;height:").append(gb).append("px;\"><tr>")
                .append("<td style=\"padding-left:20px;\"><div style=\"font-size:20px;font-weight:900;\">Custom configurations available</div>")
                .append("<div style=\"font-size:11.5px;line-height:16px;margin-top:4px;\">Personalized systems for your home and commercial applications for businesses. Tell us your load and we will design it. We also supply parts to other installers.</div></td>")
                .append("<td style=\"width:150px;font-size:12px;font-weight:800;line-height:17px;padding-right:18px;\">Call or chat ").append(nb(PHONE)).append(" to discuss your needs.</td></tr></table></div>");
        if (fin) p.append("<div style=\"margin-top:9px;\">").append(referBand(72)).append("</div>");
        p.append("<div class=\"small\" style=\"margin-top:7px;\">");
        if (fin)
            p.append(in.maintInLoan() ? "Yearly maintenance and tech support: mandatory with finance (first year included in the amount financed *), optional for cash. "
                            : "Yearly maintenance and tech support: optional. ")
                    .append("Basic Series packages include inverter and battery only. Solar panels are not included. " + (in.vatOff() ? "No VAT on solar equipment (Nigeria Tax Act 2025). " : "Prices exclude VAT, which is payable in full and is not financed. "))
                    .append("Finance is subject to approval: minimum deposit of ").append(in.depPct()).append("% of the cash price, balance over ").append(in.term())
                    .append(" monthly payments on a reducing-balance plan. ");
        else
            p.append("Yearly maintenance and tech support is optional and billed per year. Basic Series packages include inverter and battery only. Solar panels are not included. " + (in.vatOff() ? "No VAT on solar equipment (Nigeria Tax Act 2025). " : "Prices exclude VAT. "));
        p.append("Daily use figures are estimates based on assumed load ratings. On systems with solar panels, output can drop 25% to 40% during the rainy season; electric cookers and heating elements should be used mostly during the day on solar. Prices may change without notice.</div>");
        if (!fin) p.append("<div style=\"margin-top:9px;\">").append(referBand(80)).append("</div>");
        return p.append("</div>").append(footer()).append("</div>").toString();
    }

    @SuppressWarnings("unchecked")
    private static String flierGenerator(Inputs in) {
        Map<String, Object> g = in.gen();
        List<Map<String, Object>> rows = (List<Map<String, Object>>) g.getOrDefault("packages", List.of());
        double petrol = n(g.get("petrol")), diesel = n(g.get("diesel")), hours = n(g.get("hours")), service = n(g.get("service_month"));
        StringBuilder p = new StringBuilder("<div class=\"page\"><div class=\"in\">");
        p.append("<div class=\"hero\" style=\"height:252px;\"><div style=\"position:absolute;left:34px;top:26px;width:420px;\">")
                .append("<div class=\"eyebrow\">EMPIRE INTERNATIONAL LIMITED</div><div class=\"h1\" style=\"margin-top:8px;font-size:38px;line-height:38px;\">GENERATOR OR<br/>SOLAR?</div>")
                .append("<div style=\"color:#F5A623;font-size:26px;font-weight:900;margin-top:4px;letter-spacing:-0.5px;\">See what you really pay.</div>")
                .append("<div class=\"sub\" style=\"margin-top:9px;\">A generator costs you every day in fuel and servicing. A solar package is paid for once, then the sun powers your home. Here is how they compare.</div></div>")
                .append("<div style=\"position:absolute;left:452px;top:84px;width:100px;height:84px;background:#3A1F20;border:2px solid #D86A5F;border-radius:10px;text-align:center;\">")
                .append("<div style=\"margin:16px auto 0 auto;width:20px;height:24px;background:#E0574B;border-radius:4px;\"></div><div style=\"color:#F3B7AE;font-size:10.5px;font-weight:800;letter-spacing:1.8px;margin-top:9px;\">GENERATOR</div></div>")
                .append("<div style=\"position:absolute;left:556px;top:110px;width:36px;text-align:center;color:#F5A623;font-size:19px;font-weight:900;\">vs</div>")
                .append("<div style=\"position:absolute;left:596px;top:84px;width:100px;height:84px;background:#123F2E;border:2px solid #45C88A;border-radius:10px;text-align:center;\">")
                .append("<div style=\"margin:16px auto 0 auto;width:24px;height:24px;background:#F5C542;border-radius:12px;\"></div><div style=\"color:#9BE3BE;font-size:10.5px;font-weight:800;letter-spacing:1.8px;margin-top:9px;\">SOLAR</div></div></div>");
        p.append("<div class=\"sectitle\" style=\"margin-top:20px;\">Your generator against the solar package for your home</div>");
        p.append("<div style=\"margin-top:10px;border:1px solid #E5DFD0;border-radius:14px;overflow:hidden;\"><table class=\"gen\"><tr>")
                .append("<th style=\"background:#0A1F3C;width:84px;\">Home Series package</th><th style=\"background:#0A1F3C;width:116px;\">The generator a home this size usually runs</th>")
                .append("<th style=\"background:#7A2A24;\">Generator: fuel and servicing a month</th><th style=\"background:#7A2A24;\">Generator: over 5 years</th>")
                .append("<th style=\"background:#155A3B;\">The solar package pays for itself in</th><th style=\"background:#155A3B;\">Saved over 5 years with solar</th></tr>");
        Map<String, Object> example = null;
        for (Map<String, Object> r : rows) {
            String name = String.valueOf(r.get("name"));
            Spec s = HOME.stream().filter(x -> x.name().equals(name)).findFirst().orElse(null);
            if (s == null) continue;
            if (name.startsWith("Standard")) example = r;
            String beds = s.label().replace(" BEDROOM", " bed");
            Object pay = r.get("payback_months"), save = r.get("five_year_saving");
            p.append("<tr><td><b>").append(esc(s.shortName())).append("</b><br/><span style=\"font-size:10px;color:#5B6472;\">").append(beds).append("</span></td>")
                    .append("<td>").append(esc(String.valueOf(r.get("generator")))).append("<br/><span style=\"font-size:10px;color:#5B6472;\">about ")
                    .append(fmt1(n(r.get("litres_hour")))).append(" L an hour</span></td>")
                    .append("<td style=\"background:#FDF1EF;color:#B03A2E;font-weight:800;\">").append(money(n(r.get("gen_month")))).append("</td>")
                    .append("<td style=\"background:#FDF1EF;color:#B03A2E;\">").append(money(n(r.get("gen_five_years")))).append("</td>")
                    .append("<td style=\"background:#F1F8F3;color:#1E7A4F;font-weight:800;\">").append(pay == null ? "—" : "about " + Math.round(n(pay)) + " months").append("</td>")
                    .append("<td style=\"background:#F1F8F3;color:#1E7A4F;font-weight:800;\">").append(save == null ? "—" : money(n(save))).append("</td></tr>");
        }
        p.append("</table></div>");
        p.append("<table class=\"grid\" style=\"margin-top:16px;\"><tr><td style=\"width:380px;\"><div class=\"goldbox\" style=\"height:166px;\"><div style=\"padding:20px 22px;\">")
                .append("<div class=\"cap\" style=\"color:#6B4A12;\">FOR EXAMPLE</div>");
        if (example != null)
            p.append("<div style=\"font-size:15px;font-weight:800;line-height:21px;margin-top:6px;\">A 2-bedroom home running a ").append(esc(String.valueOf(example.get("generator"))))
                    .append(" generator ").append(fmt1(hours)).append(" hours a day spends about <span style=\"background:#0A1F3C;color:#fff;padding:0 5px;border-radius:5px;\">")
                    .append(money(n(example.get("gen_month")))).append("</span> a month.")
                    .append(example.get("payback_months") == null ? "" : " The Standard solar package pays for itself in about <span style=\"background:#0A1F3C;color:#fff;padding:0 5px;border-radius:5px;\">"
                            + Math.round(n(example.get("payback_months"))) + " months</span>.")
                    .append("</div>");
        p.append("</div></div></td><td style=\"padding-left:16px;\"><div class=\"card\" style=\"height:166px;\"><div style=\"padding:18px 22px;\">")
                .append("<div style=\"font-size:15px;font-weight:800;\">Why switch to solar</div>");
        for (String w : List.of("No more fuel queues or fuel price shocks", "Quiet power, with no fumes in your home", "Battery power through the night",
                "One clear price, supplied and installed", "Optional yearly maintenance and support"))
            p.append("<div style=\"font-size:11.5px;line-height:16px;margin-top:5px;\"><span style=\"display:inline-block;width:8px;height:8px;border-radius:4px;background:#2ECC71;margin-right:8px;\"></span>")
                    .append(w).append("</div>");
        p.append("</div></div></td></tr></table>");
        p.append("<div class=\"navybox\" style=\"margin-top:16px;height:92px;\"><table class=\"row\" style=\"border-collapse:collapse;height:92px;\"><tr><td style=\"padding-left:24px;\">")
                .append("<div style=\"font-size:16px;font-weight:800;\">Tell us what your generator costs you. <span class=\"gold\">We will show you the saving.</span></div>")
                .append("<div style=\"font-size:11.5px;color:#D5DCE8;margin-top:5px;\">Book a site assessment: we size the system to your home and your appliances.</div></td>")
                .append("<td style=\"width:140px;color:#F5A623;font-size:16px;font-weight:800;text-align:right;padding-right:24px;line-height:21px;\">Call or chat ").append(PHONE).append("</td></tr></table></div>");
        String asOf = String.valueOf(g.getOrDefault("fuel_as_of", ""));
        String when = "";
        try {
            LocalDate d = LocalDate.parse(asOf);
            when = " at " + d.getMonth().getDisplayName(TextStyle.FULL, Locale.ENGLISH) + " " + d.getYear() + " fuel prices";
        } catch (Exception ignored) { }
        p.append("<div class=\"small\" style=\"margin-top:10px;\">Estimates").append(when).append(": ")
                .append(petrol > 0 ? "petrol " + money2(petrol) : "").append(petrol > 0 && diesel > 0 ? " and " : "").append(diesel > 0 ? "diesel " + money2(diesel) : "")
                .append(" a litre. The generator runs ").append(fmt1(hours)).append(" hours a day, using about 0.3 litres an hour for each kVA on petrol and 0.22 on diesel; servicing ")
                .append(money(service)).append(" a month; repairs and replacement are not counted. Payback counts the solar package's optional yearly maintenance. Your actual costs depend on your usage and on fuel prices. " + (in.vatOff() ? "Package prices (pages 1 and 2) carry no VAT (solar equipment, Nigeria Tax Act 2025)." : "Package prices (pages 1 and 2) exclude VAT.") + " On systems with solar panels, output can drop 25% to 40% during the rainy season.</div>");
        return p.append("</div>").append(footer()).append("</div>").toString();
    }

    static double n(Object o) {
        if (o instanceof Number x) return x.doubleValue();
        try { return Double.parseDouble(String.valueOf(o)); } catch (Exception e) { return 0; }
    }

    static String fmt1(double v) { return v == Math.rint(v) ? String.valueOf((long) v) : String.format(Locale.ENGLISH, "%.1f", v); }

    static String money2(double v) {
        return v == Math.rint(v) ? money(v) : "₦" + String.format(Locale.ENGLISH, "%,.2f", v);
    }

    // ---------- booklet

    private static String bookletHead(String right) {
        return "<div class=\"bhead\"><table class=\"row\" style=\"border-collapse:collapse;\"><tr><td style=\"color:#A0561C;\">EMPIRE INTERNATIONAL LIMITED · " + RC
                + "</td><td style=\"text-align:right;\">" + right + "</td></tr></table></div>";
    }

    private static String bookletCover(boolean fin) {
        StringBuilder p = new StringBuilder("<div class=\"page dark\" style=\"background:#0A1F3C url(" + gridPattern() + ");\">");
        p.append("<div style=\"position:absolute;left:47px;top:42px;width:142px;height:130px;background:#fff;border-radius:14px;\"><div style=\"padding:8px 9px;\">")
                .append(logoImg(124, 114)).append("</div></div>");
        p.append("<div style=\"position:absolute;right:47px;top:46px;text-align:right;\"><div class=\"eyebrow\">EMPIRE INTERNATIONAL LIMITED</div><div class=\"rc\" style=\"margin-top:6px;\">")
                .append(RC).append("</div></div>");
        p.append("<div style=\"position:absolute;left:47px;top:236px;color:#fff;font-size:118px;font-weight:900;line-height:106px;letter-spacing:-3px;\">OWN<br/>YOUR<br/><span class=\"gold\">POWER.</span></div>");
        p.append("<div style=\"position:absolute;left:47px;top:572px;width:520px;color:#E6EBF3;font-size:20px;line-height:28px;\">Solar panel, inverter and battery packages for homes and businesses in Abuja.</div>");
        p.append("<div style=\"position:absolute;left:47px;top:652px;\">");
        for (String c : List.of(HOME.size() + BASIC.size() + " PACKAGES", fin ? "CASH OR 12-MONTH PLAN" : "SUPPLIED AND INSTALLED", "CUSTOM BUILDS", "PARTS FOR INSTALLERS"))
            p.append("<span style=\"display:inline-block;background:#F5A623;color:#0A1F3C;font-size:11px;font-weight:800;letter-spacing:0.8px;padding:7px 15px;border-radius:15px;margin-right:9px;\">")
                    .append(c).append("</span>");
        p.append("</div>");
        p.append("<div style=\"position:absolute;left:57px;top:728px;\">").append(panel(250, 206, 3, 3)).append("</div>");
        p.append("<div style=\"position:absolute;left:322px;top:728px;\">").append(panel(250, 206, 3, 3)).append("</div>");
        p.append("<div style=\"position:absolute;left:588px;top:728px;\">").append(inverter(142, 98)).append("</div>");
        p.append("<div style=\"position:absolute;left:588px;top:836px;\">").append(battery(142, 68)).append("</div>");
        p.append("<div style=\"position:absolute;left:47px;top:978px;width:700px;border-top:1px solid #2A4366;\"></div>");
        p.append("<div style=\"position:absolute;left:47px;top:994px;width:700px;color:#E6EBF3;font-size:12.5px;line-height:19px;\"><b class=\"gold\">Call or chat: ").append(PHONE)
                .append("</b> · ").append(EMAIL).append("<br/>").append(ADDRESS).append("<div style=\"text-align:center;color:#F5A623;font-size:10px;font-weight:700;margin-top:4px;\">")
                .append(MOTTO).append("</div></div>");
        return p.append("</div>").toString();
    }

    private static String component(String art, String cap, String brands, String note, String warranty) {
        return "<div class=\"card\" style=\"height:228px;text-align:center;\"><div style=\"margin:14px 14px 0 14px;height:94px;background:#0A1F3C;border-radius:10px;\">"
                + "<div style=\"padding-top:12px;\"><div style=\"display:inline-block;\">" + art + "</div></div></div>"
                + "<div class=\"lbl\" style=\"margin-top:14px;\">" + cap + "</div><div style=\"font-size:13.5px;font-weight:800;margin:3px 12px 0 12px;height:36px;\">" + brands + "</div>"
                + "<div class=\"est\" style=\"font-size:10.5px;\">" + note + "</div><div style=\"margin-top:7px;\"><span style=\"display:inline-block;background:#F5A623;font-size:12px;font-weight:800;padding:5px 16px;border-radius:13px;\">"
                + warranty + "</span></div></div>";
    }

    private static String bookletOverview(boolean fin, Inputs in) {
        StringBuilder p = new StringBuilder("<div class=\"page\">").append(bookletHead("WHAT YOU GET")).append("<div class=\"in\" style=\"top:66px;\">");
        p.append("<div class=\"btitle\">Quality components, real warranties</div><div class=\"bsub\">Every Empire system is built from trusted equipment, supplied, installed and set up by our team.</div>");
        p.append("<table class=\"grid\" style=\"margin-top:12px;\"><tr><td style=\"width:228px;\">")
                .append(component(panel(70, 64, 3, 2), "SOLAR PANELS", "Jinko, Longi, Aiko, Solar Plus", "Grade A 620W bifacial, or equal", "10-year warranty"))
                .append("</td><td style=\"width:228px;padding-left:15px;\">")
                .append(component(inverter(92, 72), "INVERTERS", "SRNE, Mercy View, Itel, C-Worth", "Or equal. 3, 6 and 10 kVA units", "1-year warranty"))
                .append("</td><td style=\"width:228px;padding-left:15px;\">")
                .append(component(battery(100, 64), "BATTERIES", "C-Worth, Itel", "Or equal. 5, 10 and 15 kWh units", "5-year warranty"))
                .append("</td></tr></table>");
        p.append("<div style=\"margin-top:12px;\"><span class=\"sectitle\" style=\"font-size:20px;\">All packages at a glance</span> <span class=\"est\" style=\"font-size:10.5px;\">· Naira (₦), " + in.exVatLong() + "</span></div>");
        p.append("<div style=\"margin-top:7px;border-radius:10px;overflow:hidden;\"><table class=\"glance\"><tr><th>PACKAGE</th><th>PANELS</th><th>ARRAY OUTPUT</th><th>INVERTER</th><th>BATTERY</th><th>")
                .append(fin ? "MAINT. / YEAR" : "MAINT. / YEAR (OPTIONAL)").append("</th><th style=\"text-align:right;\">").append(fin ? "CASH PRICE" : "PRICE").append("</th></tr>");
        List<Spec> all = new ArrayList<>(HOME);
        all.addAll(BASIC);
        for (Spec s : all)
            p.append("<tr><td style=\"font-weight:800;\">").append(esc(s.name())).append("</td><td>").append(s.solar() ? nb(s.panels() + " × " + PANEL_W + "W") : "None")
                    .append("</td><td>").append(s.solar() ? String.format(Locale.ENGLISH, "%,dW", s.panels() * PANEL_W) : "-").append("</td><td>")
                    .append(nb(s.invCount() + " × " + s.invKva() + " kVA")).append("</td><td>").append(nb(s.batCount() + " × " + s.batKwh() + " kWh")).append("</td><td>")
                    .append(money(in.maint().getOrDefault(s.name(), 0d))).append("</td><td style=\"text-align:right;font-weight:800;\">").append(priceOrCall(in, s)).append("</td></tr>");
        p.append("</table></div>");
        p.append("<div class=\"sectitle\" style=\"margin-top:14px;font-size:20px;\">How to own your power</div><div style=\"height:8px;\"></div>").append(steps(fin, in, true));
        p.append("<div class=\"goldbox\" style=\"margin-top:12px;height:86px;\"><div style=\"padding:16px 22px;\"><div style=\"font-size:19px;font-weight:900;\">Custom configurations available</div>")
                .append("<div style=\"font-size:11.5px;line-height:16px;margin-top:4px;\">Need something different? We design personalized systems for your home and commercial applications for shops, offices and other businesses. Call or chat ")
                .append(PHONE).append(". We also supply parts to other installers.</div></div></div>");
        p.append("<div style=\"margin-top:12px;\">").append(referBand(82)).append("</div>");
        return p.append("</div>").append(footer()).append("</div>").toString();
    }

    private static String specBox(String cap, String v, String s, boolean none) {
        return "<div class=\"spec" + (none ? " none" : "") + "\" style=\"height:62px;\"><div style=\"padding:9px 11px;\"><div class=\"speccap\">" + cap
                + "</div><div class=\"specv\" style=\"margin-top:2px;\">" + nb(v) + "</div><div class=\"specs\" style=\"margin-top:2px;\">" + s + "</div></div></div>";
    }

    /** One package row on booklet pages 3 and 4. */
    private static String packageRow(boolean fin, Inputs in, Spec s, int hgt) {
        StringBuilder r = new StringBuilder("<div class=\"card\" style=\"height:" + hgt + "px;margin-top:9px;\">");
        r.append("<div style=\"position:absolute;left:16px;top:12px;width:142px;\"><div class=\"lbl\">").append(esc(s.label())).append("</div><div class=\"name\" style=\"font-size:25px;line-height:29px;\">")
                .append(esc(s.shortName())).append("</div><div class=\"est\" style=\"font-size:10.5px;\">Est. use ").append(in.daily(s.name())).append(" kWh/day</div></div>");
        r.append("<div style=\"position:absolute;left:166px;top:12px;width:350px;\"><table class=\"grid\"><tr><td style=\"width:110px;\">")
                .append(s.solar() ? specBox("SOLAR PANELS", s.panels() + " × " + PANEL_W + "W", String.format(Locale.ENGLISH, "%,d W array output", s.panels() * PANEL_W), false)
                        : specBox("SOLAR PANELS", "None", "Not included", true))
                .append("</td><td style=\"width:110px;padding-left:9px;\">").append(specBox("INVERTER", s.invCount() + " × " + s.invKva() + " kVA", s.invCount() * s.invKva() + " kVA total", false))
                .append("</td><td style=\"width:110px;padding-left:9px;\">").append(specBox("BATTERY", s.batCount() + " × " + s.batKwh() + " kWh", s.batCount() * s.batKwh() + " kWh storage", false))
                .append("</td></tr></table></div>");
        r.append("<div style=\"position:absolute;left:16px;top:").append(hgt - 50).append("px;width:500px;border-top:1px dashed #D7CDB4;padding-top:8px;font-size:10.5px;line-height:14.5px;\">")
                .append(esc(s.bookletText())).append("</div>");
        r.append("<div style=\"position:absolute;left:530px;top:12px;bottom:12px;border-left:1px dashed #D7CDB4;height:").append(hgt - 24).append("px;\"></div>");
        r.append("<div style=\"position:absolute;left:546px;top:12px;width:152px;\"><div class=\"cap\">").append(fin ? "CASH PRICE" : "PRICE").append("</div><div class=\"price\" style=\"font-size:21px;line-height:25px;\">")
                .append(priceOrCall(in, s)).append("</div>");
        if (fin && in.price(s.name()) > 0) {
            Map<String, Double> pl = in.plan(s.name());
            r.append("<table class=\"kv\" style=\"margin-top:2px;\"><tr><td style=\"font-size:10px;\">Minimum deposit</td><td class=\"v\" style=\"font-size:10px;\">").append(money(pl.getOrDefault("deposit", 0d)))
                    .append("</td></tr><tr><td style=\"font-size:10px;\">Amount financed").append(in.maintInLoan() ? " *" : "").append("</td><td class=\"v\" style=\"font-size:10px;\">")
                    .append(money(pl.getOrDefault("financed", 0d))).append("</td></tr><tr><td style=\"font-size:10px;\">Maintenance / year</td><td class=\"v\" style=\"font-size:10px;\">")
                    .append(money(in.maint().getOrDefault(s.name(), 0d))).append("</td></tr></table><div style=\"height:6px;\"></div>").append(monthlyBand(in, s, 34, 15));
        } else {
            r.append("<table class=\"kv\" style=\"margin-top:4px;\"><tr><td style=\"font-size:9.5px;\">Maintenance / yr <span style=\"font-size:8.5px;\">(optional)</span></td><td class=\"v\" style=\"font-size:10px;\">")
                    .append(money(in.maint().getOrDefault(s.name(), 0d))).append("</td></tr></table><div style=\"height:8px;\"></div>").append(cashBand(29));
        }
        return r.append("</div></div>").toString();
    }

    private static String infoChips(String[][] chips) {
        StringBuilder t = new StringBuilder("<table class=\"grid\" style=\"margin-top:10px;\"><tr>");
        for (int i = 0; i < chips.length; i++) {
            boolean gold = chips[i].length > 2;
            t.append("<td style=\"width:228px;padding-left:").append(i == 0 ? 0 : 15).append("px;\"><div style=\"background:").append(gold ? GOLD : NAVY)
                    .append(";border-radius:10px;height:62px;\"><div style=\"padding:9px 13px;\"><div style=\"color:").append(gold ? NAVY : GOLD)
                    .append(";font-size:11.5px;font-weight:800;\">").append(chips[i][0]).append("</div><div style=\"color:").append(gold ? NAVY : "#fff")
                    .append(";font-size:10px;line-height:14px;margin-top:3px;\">").append(chips[i][1]).append("</div></div></div></td>");
        }
        return t.append("</tr></table>").toString();
    }

    private static String bookletHome(boolean fin, Inputs in) {
        StringBuilder p = new StringBuilder("<div class=\"page\">").append(bookletHead("HOME SERIES")).append("<div class=\"in\" style=\"top:66px;\">");
        p.append("<div class=\"btitle\">Home Series · 1 to 5 bedrooms</div><div class=\"bsub\">Solar panels, inverter and battery, installed. Prices in Naira (₦), " + in.exVatLong() + ". ")
                .append(fin && in.maintInLoan() ? "* Amount financed includes the first-year yearly maintenance fee, which is mandatory with finance and optional for cash (see page 5)."
                        : "Yearly maintenance is optional (see page 5).").append("</div>");
        p.append(infoChips(new String[][]{{"Solar panels", "Jinko, Longi, Aiko or Solar Plus Grade A 620W bifacial, or equal · 10-year warranty"},
                {"Inverters", "SRNE, Mercy View, Itel, C-Worth or equal · 1-year warranty"}, {"Batteries", "C-Worth, Itel or equal · 5-year warranty"}}));
        for (Spec s : HOME) p.append(packageRow(fin, in, s, fin ? 144 : 140));
        return p.append("</div>").append(footer()).append("</div>").toString();
    }

    private static String bookletBasic(boolean fin, Inputs in) {
        StringBuilder p = new StringBuilder("<div class=\"page\">").append(bookletHead("BASIC SERIES")).append("<div class=\"in\" style=\"top:66px;\">");
        p.append("<div class=\"btitle\">Basic Series · Lite, Plus and Max</div><div class=\"bsub\">Inverter and battery systems for smaller loads. Solar panels are not included. Prices in Naira (₦), " + in.exVatLong() + ". ")
                .append(fin && in.maintInLoan() ? "* Amount financed includes the first-year yearly maintenance fee (see page 5)." : "Yearly maintenance is optional (see page 5).").append("</div>");
        p.append(infoChips(new String[][]{{"Inverters", "SRNE, Mercy View, Itel, C-Worth or equal · 1-year warranty"}, {"Batteries", "C-Worth, Itel or equal · 5-year warranty"},
                {"No solar panels", "Basic packages do not include panels", "gold"}}));
        for (Spec s : BASIC) p.append(packageRow(fin, in, s, fin ? 144 : 140));
        p.append("<div class=\"goldbox\" style=\"margin-top:10px;height:136px;position:relative;\">")
                .append("<div style=\"position:absolute;left:20px;top:12px;width:216px;height:112px;background:#0A1F3C;border-radius:12px;\">")
                .append("<div style=\"position:absolute;left:12px;top:10px;\">").append(inverter(92, 92)).append("</div>")
                .append("<div style=\"position:absolute;left:112px;top:10px;\">").append(battery(92, 70)).append("</div></div>")
                .append("<div style=\"position:absolute;left:254px;top:12px;width:440px;\"><div style=\"font-size:19px;font-weight:900;\">Custom configurations available</div>")
                .append("<div style=\"font-size:11.5px;line-height:16px;margin-top:4px;\">Personalized systems for your home and commercial applications for shops, offices and businesses. Want solar panels with your system? See the Home Series, or ask us to design a custom build around your load. We also supply parts to other installers.</div>")
                .append("<div style=\"font-size:11.5px;font-weight:800;margin-top:6px;\">Call or chat ").append(PHONE).append(" · ").append(EMAIL).append("</div></div></div>");
        p.append("<div style=\"margin-top:10px;\">").append(referBand(fin ? 70 : 80)).append("</div>");
        p.append("<div class=\"card\" style=\"margin-top:10px;\"><div style=\"padding:8px 14px;\" class=\"small\">");
        if (fin)
            p.append("<b style=\"color:#0A1F3C;\">Finance terms.</b> Minimum deposit of ").append(in.depPct()).append("% of the cash price, balance financed over ").append(in.term())
                    .append(" months with monthly payments on a reducing-balance plan. Subject to approval. ")
                    .append(in.maintInLoan() ? "Yearly maintenance and tech support is mandatory on financed purchases (the first-year fee is included in the amount financed) and optional on cash purchases. "
                            : "Yearly maintenance and tech support is optional. ")
                    .append(in.vatOff() ? "No VAT on solar equipment (Nigeria Tax Act 2025). " : "Prices exclude VAT, which is payable in full and is not financed. ");
        else
            p.append("<b style=\"color:#0A1F3C;\">Good to know.</b> Yearly maintenance and tech support is optional and billed per year. " + (in.vatOff() ? "No VAT on solar equipment (Nigeria Tax Act 2025); maintenance fees carry VAT. " : "Prices exclude VAT. "));
        p.append("Estimated daily use is based on assumed appliance ratings. On systems with solar panels, output can drop 25% to 40% in the rainy season, and electric cookers and heating elements should be used during the day on solar. Prices may change without notice.</div></div>");
        return p.append("</div>").append(footer()).append("</div>").toString();
    }

    static final String[][] LOADS = {
            {"LED lights (10W each)", "Yes", "Yes", "Yes", "Yes", "Yes", "Yes", "Yes", "Yes"},
            {"Fans (70W)", "Yes", "Yes", "Yes", "Yes", "Yes", "Yes", "Yes", "Yes"},
            {"TV (100W)", "Yes", "Yes", "Yes", "Yes", "Yes", "Yes", "Yes", "Yes"},
            {"Fridge (150W)", "Yes", "Yes", "Yes", "Yes", "2", "Yes", "Yes", "Yes"},
            {"WiFi", "Yes", "Yes", "Yes", "Yes", "Yes", "Yes", "Yes", "Yes"},
            {"Laptop and phones", "Yes", "Yes", "Yes", "Yes", "Yes", "Yes", "Yes", "Yes"},
            {"Inverter AC, 0.5–1HP (800W)", "6–8 hrs", "6–8 hrs", "Overnight", "Staggered", "Staggered", "2–3 hrs", "6–8 hrs", "5–6 hrs"},
            {"2nd inverter AC", "No", "6–8 hrs", "Overnight", "Staggered", "Staggered", "No", "No", "5–6 hrs"},
            {"3rd inverter AC", "No", "No", "No", "Staggered", "Staggered", "No", "No", "No"},
            {"4th inverter AC", "No", "No", "No", "Staggered", "Staggered", "No", "No", "No"},
            {"5th inverter AC", "No", "No", "No", "No", "Staggered", "No", "No", "No"},
            {"6th inverter AC", "No", "No", "No", "No", "Staggered", "No", "No", "No"},
            {"Water pump, 0.5–1HP (750W)", "No", "Either", "Daytime", "Limited", "Limited", "No", "No", "No"},
            {"Freezer (200W)", "Yes", "Yes", "Yes", "2", "2", "No", "Yes", "Yes"},
            {"Washing machine (500–1,000W)", "Daytime", "Either", "Daytime", "Daytime", "Limited", "No", "Either", "Either"},
            {"Electric kettle (1–2 kW)", "No", "No", "Either", "Limited", "Limited", "No", "Either", "Either"},
            {"Electric iron (1–2 kW)", "No", "No", "Either", "Limited", "Limited", "No", "Either", "Either"},
            {"Microwave (1–2 kW)", "No", "Limited", "Limited", "Limited", "Limited", "No", "Either", "Either"},
            {"Electric cooker", "No", "Limited", "Limited", "Limited", "Limited", "No", "No", "No"},
            {"Water heater", "No", "&lt;5 kW", "Limited", "Limited", "Limited", "No", "No", "No"}};

    private static String bookletLoads(boolean fin, Inputs in) {
        List<Spec> all = new ArrayList<>(HOME);
        all.addAll(BASIC);
        StringBuilder p = new StringBuilder("<div class=\"page\">").append(bookletHead("LOAD GUIDE")).append("<div class=\"in\" style=\"top:66px;\">");
        p.append("<div class=\"btitle\">What can each package run?</div><div class=\"bsub\">Estimates based on assumed appliance ratings. Actual performance depends on your appliances, usage and weather.</div>");
        p.append("<div style=\"margin-top:10px;border-radius:8px;overflow:hidden;\"><table class=\"load\"><tr><th style=\"text-align:left;padding-left:8px;width:170px;\">APPLIANCE</th>");
        for (Spec s : all) {
            String head = s.solar() ? s.shortName() + "<br/>" + s.label().replace(" BEDROOM", " bed") : s.shortName().replace(" ", "<br/>");
            p.append("<th>").append(head).append("</th>");
        }
        p.append("</tr><tr><td class=\"a\" style=\"background:#F1ECE0;\">Estimated daily power use</td>");
        for (Spec s : all) p.append("<td style=\"background:#F1ECE0;\">").append(in.daily(s.name())).append(" kWh</td>");
        p.append("</tr>");
        for (String[] row : LOADS) {
            p.append("<tr><td class=\"a\">").append(row[0]).append("</td>");
            for (int i = 1; i < row.length; i++) {
                String v = row[i];
                String cls = "Yes".equals(v) ? "yes" : "No".equals(v) ? "no" : "mid";
                p.append("<td class=\"").append(cls).append("\">").append(v).append("</td>");
            }
            p.append("</tr>");
        }
        p.append("</table></div>");
        p.append("<table class=\"grid\" style=\"margin-top:12px;\"><tr><td style=\"width:350px;\"><div class=\"card\" style=\"height:118px;\"><div style=\"padding:11px 14px;font-size:10px;line-height:14.5px;\">")
                .append("<b>How to read this table.</b> <b>Yes</b> runs normally. <b>Hours</b> are the typical run time for that appliance. <b>Daytime</b> means run it while the solar panels are producing. <b>Either</b> means day or night. <b>Staggered</b> means run in turns, not all at once. <b>Limited</b> means occasional use, not alongside other heavy loads. <b>2</b> means two units. <b>No</b> means not supported.")
                .append("</div></div></td><td style=\"padding-left:14px;\"><div class=\"goldbox\" style=\"height:118px;\"><div style=\"padding:11px 14px;font-size:10px;line-height:14.5px;\">")
                .append("<b>Good to know.</b> Solar output can drop 25% to 40% during the rainy season. Use electric cookers and heating elements during the day while the solar panels are active. The Basic Series has no solar panels, so it supplies stored power only. Call or chat ")
                .append(PHONE).append(" and we will size a custom system around your load.</div></div></td></tr></table>");
        p.append("<div class=\"card\" style=\"margin-top:12px;\"><div style=\"padding:12px 16px;\"><div style=\"font-size:15px;font-weight:800;\">Yearly maintenance and tech support</div>");
        if (fin && in.maintInLoan())
            p.append("<div style=\"font-size:10.5px;line-height:15px;margin-top:3px;\"><b>Financed purchases:</b> mandatory. The first-year fee is added to the amount financed and paid through your monthly payments.<br/>")
                    .append("<b>Cash purchases:</b> optional. Choose it when you order and pay the fee each year. Fees are per year and exclude VAT.</div>");
        else
            p.append("<div style=\"font-size:10.5px;line-height:15px;margin-top:3px;\">Optional on every package. Choose it when you order and pay the fee each year to keep your system serviced and supported. Fees are per year and exclude VAT.</div>");
        p.append("<div style=\"margin-top:8px;border-radius:7px;overflow:hidden;\"><table class=\"load\"><tr>");
        for (Spec s : all) p.append("<th>").append(s.solar() ? s.shortName() + " " + s.label().replace(" BEDROOM", " bed") : s.shortName()).append("</th>");
        p.append("</tr><tr>");
        for (Spec s : all) p.append("<td style=\"font-size:11px;font-weight:800;height:28px;color:#0A1F3C;\">").append(money(in.maint().getOrDefault(s.name(), 0d))).append("</td>");
        p.append("</tr></table></div></div></div>");
        return p.append("</div>").append(footer()).append("</div>").toString();
    }

    /** Page count of a made document (for the picture links). */
    public static int pageCount(Made m) { return m.pages().size(); }

    static String sha(String s) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8)), 0, 8);
        } catch (Exception e) {
            return "";
        }
    }
}
