package com.empire.investments.ops;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.time.ZoneId;
import java.time.ZonedDateTime;

import static org.junit.jupiter.api.Assertions.*;

class CheckInTextTest {

    @Test
    void backupOnlyCustomersAreNotToldAboutPanels() throws Exception {
        JsonNode set;
        try (InputStream in = getClass().getResourceAsStream("/ops/ops-schema.json")) {
            set = new ObjectMapper().readTree(in).path("settings");
        }
        int checked = 0;
        for (JsonNode m : set.path("checkInMessages")) {
            String out = CheckInText.forBackup(m.path("text").asText());
            assertFalse(out.toLowerCase().contains("panel"), m.path("key").asText() + ": " + out);
            assertFalse(out.contains("solar system"), m.path("key").asText() + ": " + out);
            assertTrue(out.startsWith("Hello {name}"), out);
            checked++;
        }
        assertTrue(checked >= 5, "the standard messages were read");
        assertEquals("Hello {name}, this is Empire International. Your backup power system has been running for one month. "
                        + "How are the batteries holding up at night? Reply here or call 09066059936 if you need us.",
                CheckInText.forBackup("Hello {name}, this is Empire International. Your solar system has been running for one month. "
                        + "How are the batteries holding up at night? Please keep the panels clear of dust and shade. Reply here or call 09066059936 if you need us."));
    }

    @Test
    void helloBecomesTheGreetingForTheTimeInLagos() {
        ZoneId lagos = ZoneId.of("Africa/Lagos");
        String t = "Hello Ada, this is Empire International.";
        assertEquals("Good morning Ada, this is Empire International.", CheckInText.withGreeting(t, "08030000000", ZonedDateTime.of(2027, 1, 4, 8, 30, 0, 0, lagos)));
        assertEquals("Good afternoon Ada, this is Empire International.", CheckInText.withGreeting(t, "08030000000", ZonedDateTime.of(2027, 1, 4, 12, 0, 0, 0, lagos)));
        assertEquals("Good evening Ada, this is Empire International.", CheckInText.withGreeting(t, "+2348030000000", ZonedDateTime.of(2027, 1, 4, 16, 0, 0, 0, lagos)));
        // a server clock in another zone still greets by Lagos time (07:30 UTC is 08:30 in Lagos)
        assertEquals("Good morning Ada, this is Empire International.", CheckInText.withGreeting(t, "", ZonedDateTime.of(2027, 1, 4, 7, 30, 0, 0, ZoneId.of("UTC"))));
        // a foreign number: Good day
        assertEquals("Good day Ada, this is Empire International.", CheckInText.withGreeting(t, "+447700900000", ZonedDateTime.of(2027, 1, 4, 8, 30, 0, 0, lagos)));
        // only a leading Hello changes
        assertEquals("Thank you, hello again.", CheckInText.withGreeting("Thank you, hello again.", "", ZonedDateTime.now(lagos)));
    }

    @Test
    void textWithoutPanelsIsLeftAsItIs() {
        String t = "Hello Ada, is everything working well? Call 09066059936.";
        assertEquals(t, CheckInText.forBackup(t));
        assertNull(CheckInText.forBackup(null));
    }
}
