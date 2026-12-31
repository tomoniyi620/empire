package com.empire.investments.ops;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ContactHoursTest {
    @Test
    void estIsTakenOutAndTheHoursKept() {
        assertEquals("8:00 AM - 6:00 PM", OpsStartupRunner.withoutEst("8:00 AM - 6:00 PM EST"));
        assertEquals("Mon - Fri: 8:00 AM - 6:00 PM", OpsStartupRunner.withoutEst("Mon - Fri: 8:00 AM - 6:00 PM (EST)"));
        assertEquals("8am - 6pm, Mon - Sat", OpsStartupRunner.withoutEst("8am - 6pm EST, Mon - Sat"));
        assertEquals("8am - 6pm", OpsStartupRunner.withoutEst("8am - 6pm Eastern Standard Time"));
        assertEquals("Mon - Fri: 8:00 AM - 6:00 PM", OpsStartupRunner.withoutEst("Mon - Fri: 8:00 AM - 6:00 PM"));
        assertEquals("Visit our estate office", OpsStartupRunner.withoutEst("Visit our estate office"));
    }
}
