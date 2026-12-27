package com.empire.investments.assistant;

import org.junit.jupiter.api.Test;

import java.net.InetAddress;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class CompetitorScoutTest {

    @Test
    void priceMustBeWrittenOnThePage() {
        String page = CompetitorScout.pageText("<html><style>.p{}</style><h1>10kVA hybrid + 15kWh</h1>"
                + "<span class=price>&#8358;2,450,000.00</span><p>Was 2.6m</p><script>{\"price\":\"7800000\"}</script></html>");
        assertTrue(page.contains("₦2,450,000.00"));
        assertTrue(CompetitorScout.priceOnPage(page, 2_450_000));
        assertTrue(CompetitorScout.priceOnPage(page, 2_600_000));      // 2.6m
        assertTrue(CompetitorScout.priceOnPage(page, 7_800_000));      // in the page data
        assertFalse(CompetitorScout.priceOnPage(page, 2_500_000));     // not on the page
        assertFalse(CompetitorScout.priceOnPage(page, 245_000));       // part of a bigger number does not count
        assertTrue(CompetitorScout.priceOnPage("N 3 950 000 only", 3_950_000));
        assertTrue(CompetitorScout.priceOnPage("Price: 1.250.000", 1_250_000));
        assertTrue(CompetitorScout.priceOnPage("from 850k", 850_000));
        assertTrue(CompetitorScout.priceOnPage("₦4.5 million", 4_500_000));
        assertFalse(CompetitorScout.priceOnPage(null, 1_000_000));
    }

    @Test
    void robotsTxtIsRespected() {
        String robots = "User-agent: Googlebot\nDisallow:\n\nUser-agent: *\nDisallow: /checkout\nDisallow: /search\nAllow: /search/solar\n";
        assertTrue(CompetitorScout.robotsAllow(robots, "/product/10kva-solar"));
        assertFalse(CompetitorScout.robotsAllow(robots, "/checkout/cart"));
        assertFalse(CompetitorScout.robotsAllow(robots, "/search?q=inverter"));
        assertTrue(CompetitorScout.robotsAllow(robots, "/search/solar-kits"));
        assertFalse(CompetitorScout.robotsAllow("User-agent: *\nDisallow: /", "/anything"));
        assertTrue(CompetitorScout.robotsAllow("", "/x"));
    }

    @Test
    void onlyPublicAddressesAreOpened() throws Exception {
        assertFalse(CompetitorScout.publicAddress(InetAddress.getByName("127.0.0.1")));
        assertFalse(CompetitorScout.publicAddress(InetAddress.getByName("192.168.1.157")));
        assertFalse(CompetitorScout.publicAddress(InetAddress.getByName("10.0.0.5")));
        assertFalse(CompetitorScout.publicAddress(InetAddress.getByName("169.254.169.254")));
        assertFalse(CompetitorScout.publicAddress(InetAddress.getByName("::1")));
        assertFalse(CompetitorScout.publicAddress(InetAddress.getByName("fd00::1")));
        assertTrue(CompetitorScout.publicAddress(InetAddress.getByName("8.8.8.8")));
        assertEquals("", CompetitorScout.link("file:///etc/passwd"));
        assertEquals("", CompetitorScout.link("https://www.empireinvestmentsintl.com/packages"));
        assertEquals("https://shop.example.ng/p/10kva", CompetitorScout.link(" https://shop.example.ng/p/10kva#reviews "));
    }

    @Test
    void listingsAreReadAndTidied() {
        List<CompetitorScout.Listing> l = CompetitorScout.listings(Map.of("listings", List.of(
                Map.of("competitor", "Sunny Solar 0000 000 0000", "what_it_is", "10kVA + 15kWh, email sales@example.com", "price", 7_800_000,
                        "inverter_kva", 10, "battery_kwh", "15", "link", "https://sunny.example/p"),
                "not a listing")));
        assertEquals(1, l.size());
        assertEquals(10, l.get(0).kva());
        assertEquals(15, l.get(0).kwh());
        assertEquals("Sunny Solar", CompetitorScout.tidy(l.get(0).competitor(), 80));
        assertFalse(CompetitorScout.tidy(l.get(0).what(), 200).contains("@"));
        assertEquals("Not stated", CompetitorScout.choice(""));
        assertEquals("Jiji / marketplace", CompetitorScout.source("https://jiji.ng/lagos/solar/x"));
        assertTrue(CompetitorScout.listings(null).isEmpty());
    }

    @Test
    void failureSaysWhyInPlainWords() {
        assertEquals("Claude took too long to answer; please try again",
                CompetitorScout.why(new RuntimeException("wrapped", new java.net.http.HttpTimeoutException("request timed out"))));
        assertEquals("IllegalStateException: boom", CompetitorScout.why(new IllegalStateException("boom")));
        assertTrue(CompetitorScout.why(new RuntimeException("x".repeat(500))).length() < 240);
    }

    @Test
    void searchesEveryFourWeeks() {
        java.time.LocalDate start = java.time.LocalDate.of(2026, 12, 28);
        assertTrue(CompetitorScout.searchDay(start));
        assertFalse(CompetitorScout.searchDay(start.plusWeeks(1)));
        assertFalse(CompetitorScout.searchDay(start.plusWeeks(3)));
        assertTrue(CompetitorScout.searchDay(start.plusWeeks(4)));
        assertTrue(CompetitorScout.searchDay(start.plusWeeks(52)));
        assertFalse(CompetitorScout.searchDay(start.plusDays(28 + 1)));
        assertEquals(start, CompetitorScout.nextSearchDay(java.time.LocalDate.of(2026, 12, 27)));
        assertEquals(start, CompetitorScout.nextSearchDay(start));
        assertEquals(start.plusWeeks(4), CompetitorScout.nextSearchDay(start.plusDays(1)));
    }
}
