package com.empire.investments.ops;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;
import java.util.TreeMap;

import static org.junit.jupiter.api.Assertions.*;

class PowerSectorWatchTest {

    private static String topic(String headline) {
        PowerSectorWatch.Verdict v = PowerSectorWatch.classify(headline);
        return v == null ? null : v.topic() + "/" + v.impact();
    }

    @Test
    void headlinesAreSortedForASolarBusiness() {
        assertEquals("Grid failures/Opportunity", topic("Nigeria's National Grid Collapses, Triggering Nationwide Blackout"));
        assertEquals("Grid failures/Opportunity", topic("NISO confirms national grid collapse, begins restoration"));
        assertEquals("Solar policy and tax/Opportunity", topic("FG suspends import duty and VAT on solar panels and inverters"));
        assertEquals("Solar policy and tax/Risk", topic("Senate bill proposes levy on imported solar panels"));
        assertEquals("Programmes and funding/Opportunity", topic("World Bank approves $750m DARES fund for solar mini-grids"));
        assertEquals("Local manufacturing/Opportunity", topic("Nigeria exports N504bn solar modules, urea to US, Brazil"));
        assertEquals("Electricity tariff/Opportunity", topic("NERC approves increase in Band A electricity tariff"));
        assertEquals("Mini-grids and off-grid/Opportunity", topic("Lagos estates turn to off-grid power as DisCos struggle"));
        assertNull(topic("Egypt increases petrol and diesel prices for second time in 2026"));
        assertEquals("Fuel and gas/Opportunity", topic("NNPC increases petrol pump price to N1,100 in Lagos"));
        assertNull(topic("Dangote Refinery to supply fuel under Afreximbank's $10 billion African Financing deal"));
        assertNull(topic("BOI, Kano Govt deepen industrialisation drive with N25 billion financing agreements"));
    }

    @Test
    void readsAnRssFeed() throws Exception {
        String xml = "<?xml version=\"1.0\"?><rss version=\"2.0\"><channel><title>x</title>"
                + "<item><title>Nigeria&#8217;s national grid collapses</title><link>https://example.com/a</link>"
                + "<pubDate>Wed, 16 Dec 2026 17:17:04 +0000</pubDate></item>"
                + "<item><title>No link</title></item></channel></rss>";
        List<PowerSectorWatch.Item> items = PowerSectorWatch.parse(xml, "Test");
        assertEquals(1, items.size());
        assertEquals("Nigeria's national grid collapses", items.get(0).title());
        assertEquals(LocalDate.of(2026, 12, 16), items.get(0).date());
    }

    @Test
    void refusesFeedsWithEntities() {
        String xml = "<?xml version=\"1.0\"?><!DOCTYPE r [<!ENTITY x SYSTEM \"file:///etc/passwd\">]><rss><channel><item><title>&x;</title>"
                + "<link>https://example.com</link></item></channel></rss>";
        assertThrows(Exception.class, () -> PowerSectorWatch.parse(xml, "Test"));
    }

    @Test
    void readsTheCbnRates() throws Exception {
        MarketFeedJob job = new MarketFeedJob(null, null, null);
        String body = "[{\"id\":1,\"currency\":\"US DOLLAR\",\"ratedate\":\"2026-12-16\",\"buyingrate\":\"1398.3812\",\"centralrate\":\"1398.8812\",\"sellingrate\":\"1399.3812\"},"
                + "{\"id\":2,\"currency\":\"POUNDS STERLING\",\"ratedate\":\"2026-12-16\",\"centralrate\":\"1800.0\"},"
                + "{\"id\":3,\"currency\":\"US DOLLAR\",\"ratedate\":\"2026-12-15\",\"centralrate\":\"1398.1756\"}]";
        TreeMap<LocalDate, Double> r = job.parseCbn(body).byDay();
        assertEquals(2, r.size());
        assertEquals(1398.8812, r.lastEntry().getValue(), 1e-6);
        assertEquals(LocalDate.of(2026, 12, 16), r.lastKey());
    }
}
