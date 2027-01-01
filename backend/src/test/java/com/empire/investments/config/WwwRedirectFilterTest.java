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
}
