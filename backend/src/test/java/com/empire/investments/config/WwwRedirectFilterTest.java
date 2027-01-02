package com.empire.investments.config;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class WwwRedirectFilterTest {

    @Test
    void pagesOnTheBareAddressMoveToWww() {
        assertEquals("https://www.empireinvestmentsintl.com/", WwwRedirectFilter.target("empireinvestmentsintl.com", "GET", "/", null));
        assertEquals("https://www.empireinvestmentsintl.com/solar-energy/?x=1",
                WwwRedirectFilter.target("EmpireInvestmentsIntl.com:443", "HEAD", "/solar-energy/", "x=1"));
    }

    @Test
    void everythingElseStaysWhereItIs() {
        assertNull(WwwRedirectFilter.target("www.empireinvestmentsintl.com", "GET", "/", null));
        assertNull(WwwRedirectFilter.target("empireinvestmentsintl.com", "GET", "/api/content/footer", null));
        assertNull(WwwRedirectFilter.target("empireinvestmentsintl.com", "POST", "/contact/", null));
        assertNull(WwwRedirectFilter.target("192.168.1.157:8080", "GET", "/", null));
        assertNull(WwwRedirectFilter.target("localhost:8080", "GET", "/", null));
        assertNull(WwwRedirectFilter.target(null, "GET", "/", null));
    }

    @Test
    void onlyThePublicWebsiteMovesNotTheApp() {
        String bare = "empireinvestmentsintl.com";
        // public pages, the area pages and the files search engines read
        assertNotNull(WwwRedirectFilter.target(bare, "GET", "/solar-installation/gwarinpa/", null));
        assertNotNull(WwwRedirectFilter.target(bare, "GET", "/contact/", null));
        assertNotNull(WwwRedirectFilter.target(bare, "GET", "/sitemap.xml", null));
        assertNotNull(WwwRedirectFilter.target(bare, "GET", "/robots.txt", null));
        // the app added to a home screen from the bare address keeps working there (its notifications and sign-in live there)
        for (String app : new String[]{"/open/", "/staff/", "/staff/tabs/", "/portal/", "/admin/", "/auto/", "/login/",
                "/sw.js", "/manifest.webmanifest", "/_next/static/chunks/main.js", "/icons/icon-192.png", "/images/empire-logo.png"})
            assertNull(WwwRedirectFilter.target(bare, "GET", app, null), app);
    }
}
