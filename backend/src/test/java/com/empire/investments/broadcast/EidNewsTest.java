package com.empire.investments.broadcast;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class EidNewsTest {

    private static EidNews.Item item(String title, String text, String date) {
        return new EidNews.Item(title, text, "https://example.com/x", date == null ? null : LocalDate.parse(date), "Test");
    }

    @Test
    void recognisesWhichHolidayAStoryIsAbout() {
        assertTrue(EidNews.about("fitr", "FG declares Monday, Tuesday public holidays for Eid-el-Fitr"));
        assertTrue(EidNews.about("fitr", "Sultan declares Sunday as Eid day after moon sighting, Ramadan ends"));
        assertTrue(EidNews.about("kabir", "FG declares June 6, 9 public holidays for Eid-el-Kabir celebration"));
        assertTrue(EidNews.about("maulud", "FG declares Friday public holiday to mark Eid-el-Maulud"));
        assertFalse(EidNews.about("fitr", "FG declares Friday public holiday to mark Eid-el-Maulud"));
        assertFalse(EidNews.about("kabir", "Eid-el-Fitr: FG declares Monday, Tuesday holidays"));
        assertFalse(EidNews.about("fitr", "Ramadan: prices of food items rise in Kano markets"));
    }

    @Test
    void readsTheFirstAnnouncedDay() {
        LocalDate estimate = LocalDate.parse("2027-03-10");
        // weekday: the next Monday on or after the day the story came out (Thu 4 March 2027 -> Mon 8 March)
        assertEquals(LocalDate.parse("2027-03-08"), EidNews.announcedDate(item("FG declares Monday, Tuesday public holidays for Eid-el-Fitr", "", "2027-03-04"), estimate));
        // a written date
        assertEquals(LocalDate.parse("2027-03-09"), EidNews.announcedDate(item("FG declares March 9, 10 public holidays for Eid-el-Fitr", "", "2027-03-01"), estimate));
        assertEquals(LocalDate.parse("2027-03-09"), EidNews.announcedDate(item("Eid: FG declares 9th and 10th of March holidays", "", null), estimate));
        // a date far from the estimate is ignored
        assertNull(EidNews.announcedDate(item("FG declares June 6 public holiday for Eid", "", "2027-03-01"), estimate));
    }

    @Test
    void parsesAFeedSafely() throws Exception {
        String xml = "<?xml version=\"1.0\"?><rss><channel><item><title>FG declares Monday, Tuesday public holidays for Eid-el-Fitr</title>"
                + "<link>https://example.com/eid</link><description>&lt;p&gt;The Federal Government has declared...&lt;/p&gt;</description>"
                + "<pubDate>Thu, 04 Mar 2027 10:00:00 +0100</pubDate></item></channel></rss>";
        List<EidNews.Item> items = EidNews.parse(xml, "Test");
        assertEquals(1, items.size());
        assertEquals(LocalDate.parse("2027-03-04"), items.get(0).date());
        assertTrue(items.get(0).text().startsWith("The Federal Government"));
        assertThrows(Exception.class, () -> EidNews.parse("<?xml version=\"1.0\"?><!DOCTYPE x [<!ENTITY e SYSTEM \"file:///etc/passwd\">]><rss><item><title>&e;</title></item></rss>", "Bad"));
    }

    @Test
    void watchesOnlyIslamicHolidaysStillToCome() {
        LocalDate today = LocalDate.parse("2027-03-01");
        Holiday eid = new Holiday();
        eid.setName("Eid-el-Fitr");
        eid.setDate(LocalDate.parse("2027-03-10"));
        eid.setExpected(true);
        assertTrue(BroadcastService.watching(eid, today));
        eid.setExpected(false);
        eid.setSource("Date set by an admin");
        assertFalse(BroadcastService.watching(eid, today));
        Holiday xmas = new Holiday();
        xmas.setName("Christmas");
        xmas.setDate(LocalDate.parse("2027-03-10"));
        xmas.setExpected(true);
        assertFalse(BroadcastService.watching(xmas, today));
    }
}
