package com.empire.investments.ops;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/** The flier and booklet the app makes: every page there, and today's figures printed, never older ones. */
class MarketingDocsTest {

    private static final ObjectMapper M = new ObjectMapper();

    private static JsonNode res(String path) throws Exception {
        try (InputStream in = MarketingDocsTest.class.getClassLoader().getResourceAsStream(path)) { return M.readTree(in); }
    }

    private static MarketingDocs.Inputs inputs(double factor, String apr) throws Exception {
        JsonNode schema = res("ops/ops-schema.json"), seed = res("ops/ops-seed.json");
        Map<String, List<Map<String, Object>>> d = new LinkedHashMap<>();
        for (JsonNode s : schema.get("sheets")) d.put(s.get("name").asText(), new ArrayList<>());
        seed.fields().forEachRemaining(e -> {
            if (!d.containsKey(e.getKey())) return;
            for (JsonNode r : e.getValue()) d.get(e.getKey()).add(M.convertValue(r, new TypeReference<LinkedHashMap<String, Object>>() {}));
        });
        // fuel figures for page 3
        d.computeIfAbsent("Market_Indicators", k -> new ArrayList<>()).add(new LinkedHashMap<>(Map.of("month", "2026-12-01", "petrol_price", 1200, "diesel_price", 1555.5)));
        if (factor != 1) d.computeIfAbsent(PriceChanges.SHEET, k -> new ArrayList<>()).add(new LinkedHashMap<>(Map.of(
                "effective_from", "2026-12-01", "change_pct", factor - 1, "status", "Approved", "change_no", "PC-T1")));
        ObjectNode settings = schema.get("settings").deepCopy();
        if (apr != null) settings.put("apr", apr);
        OpsCalculator c = new OpsCalculator(d, settings, schema.get("packages"), LocalDate.of(2026, 12, 27));
        c.run();
        Map<String, Double> maint = new LinkedHashMap<>();
        Map<String, String> daily = new LinkedHashMap<>();
        for (JsonNode p : schema.get("packages")) { maint.put(p.path("name").asText(), p.path("maintFee").asDouble()); daily.put(p.path("name").asText(), p.path("dailyUse").asText()); }
        return MarketingDocs.build(new TreeMap<>(c.packagePrices()), c.packageFinance(), maint, daily, settings.path("minDeposit").asDouble(),
                settings.path("termMonths").asInt(), "yes".equalsIgnoreCase(settings.path("maintInLoan").asText()),
                RunningCosts.forPackages(d, settings, schema.get("packages"), c.packagePrices()));
    }

    private static String text(byte[] pdf) throws Exception {
        try (PDDocument d = PDDocument.load(pdf)) { return new PDFTextStripper().getText(d); }
    }

    private static int pages(byte[] pdf) throws Exception {
        try (PDDocument d = PDDocument.load(pdf)) { return d.getNumberOfPages(); }
    }

    @Test
    void todaysFiguresOnEveryVersion() throws Exception {
        MarketingDocs.Inputs in = inputs(1, null);
        Path out = Path.of("target", "marketing-docs");
        Files.createDirectories(out);
        for (MarketingDocs.Doc doc : MarketingDocs.Doc.values())
            for (boolean fin : new boolean[]{false, true}) {
                byte[] pdf = MarketingDocs.render(MarketingDocs.html(doc, fin, in));
                String name = doc.name().toLowerCase() + (fin ? "-finance" : "-cash");
                Files.write(out.resolve(name + ".pdf"), pdf);
                List<byte[]> pics = MarketingDocs.pictures(pdf);
                for (int i = 0; i < pics.size(); i++) Files.write(out.resolve(name + "-p" + (i + 1) + ".jpg"), pics.get(i));
                assertEquals(doc == MarketingDocs.Doc.FLIER ? 3 : 5, pages(pdf), name + " pages");
                String t = text(pdf).replace('\u00a0', ' ');
                assertTrue(t.contains("5,904,000"), name + ": Starter price");
                assertTrue(t.contains("4,464,000"), name + ": Basic Max price");
                assertEquals(fin, t.contains("244,416"), name + ": Starter monthly only on the finance version");
                assertEquals(fin, t.contains("3,542,400"), name + ": Starter deposit only on the finance version");
                if (doc == MarketingDocs.Doc.FLIER) assertTrue(t.contains("671,600"), name + ": generator cost for a 2-bedroom home");
            }
    }

    @Test
    void approvedPriceChangeReachesTheDocuments() throws Exception {
        MarketingDocs.Inputs before = inputs(1, null), after = inputs(1.05, null), rate = inputs(1, "0.3");
        assertNotEquals(before.signature(), after.signature(), "a price change makes them again");
        assertNotEquals(before.signature(), rate.signature(), "a finance rate change makes them again");
        assertEquals(before.signature(), inputs(1, null).signature(), "the same figures, the same documents");
        String t = text(MarketingDocs.render(MarketingDocs.html(MarketingDocs.Doc.FLIER, true, after)));
        double starter = after.price("Starter (1 bed)");
        assertNotEquals(5_904_000, starter, 1);
        assertTrue(t.replace('\u00a0', ' ').contains(String.format(Locale.ENGLISH, "%,.0f", starter)), "the new Starter price is printed");
        assertFalse(t.contains("5,904,000"), "the old Starter price is gone");
    }
}
