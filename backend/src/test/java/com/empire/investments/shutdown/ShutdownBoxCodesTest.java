package com.empire.investments.shutdown;

import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class ShutdownBoxCodesTest {

    @Test
    void g203CommandsAndReplies() {
        assertEquals("1234#ACTIVE#", G203.admin());
        assertEquals("1234#FBR#", G203.replies("1234"));
        assertEquals("1234#PWD5821#PWD5821#", G203.password("5821"));
        assertEquals("8022#PWD1234#PWD1234#", G203.backToFactory("8022"));
        assertEquals("5821#KPON#", G203.homeOn("5821"));
        assertEquals("5821#OFF#", G203.homeOff("5821"));
        // NO wiring: relay ON powers the home
        assertEquals(G203.HOME_ON, G203.meaning("Relay ON (Keep)"));
        assertEquals(G203.HOME_OFF, G203.meaning("Relay OFF"));
        assertNull(G203.meaning("Password changed"));
        assertEquals("1234#RELAY?", G203.status("1234"));
        assertEquals(G203.HOME_ON, G203.meaning("Relay current state: ON"));
        assertEquals(G203.HOME_OFF, G203.meaning("Relay current state: OFF"));
        assertEquals(G203.HOME_OFF, G203.meaning("relay current state:off"));
        // the box's real replies to KPON and OFF
        assertEquals(G203.HOME_ON, G203.meaning("relay keep on, until you off it"));
        assertEquals(G203.HOME_ON, G203.meaning("Relay keep ON, until you OFF it"));
        assertEquals(G203.HOME_OFF, G203.meaning("the relay is off"));
        assertEquals(G203.HOME_OFF, G203.meaning("The Relay is OFF"));
        assertNull(G203.meaning("Feedback ON"));
        for (int i = 0; i < 200; i++) {
            String p = G203.newPassword();
            assertTrue(p.matches("\\d{4}") && !p.equals("1234"));
        }
        assertEquals(G203.HOME_OFF, G203.wanted("Off: instalment overdue since 2026-12-01"));
        assertEquals(G203.HOME_ON, G203.wanted("On: payment reported, waiting for confirmation"));
        assertEquals(G203.HOME_ON, G203.wanted("Unlocked for good (paid off)"));
        assertNull(G203.wanted("Not in use"));
        assertEquals(1, G203.nextStep(""));
        assertEquals(2, G203.nextStep("Step 1 sent 2026-12-19 10:00"));
        assertEquals(0, G203.nextStep("Step 2 sent 2026-12-19 10:05")); // two steps now: past step 2 is done
        assertEquals(0, G203.nextStep("Done"));
    }

    static Map<String, Object> box() {
        Map<String, Object> b = new HashMap<>();
        b.put("status", "Installed"); b.put("check", "OK"); b.put("setup_stage", "Done"); b.put("box_password", "5821");
        b.put("sim_iccid", "8988300000000000001"); b.put("power", "Off: instalment overdue since 2026-12-01");
        return b;
    }

    @Test
    void jobSendsResendsAndGivesUp() {
        LocalDateTime now = LocalDateTime.of(2026, 12, 19, 12, 0);
        Map<String, Object> b = box();
        assertEquals("send", ShutdownService.decide(b, now));
        b.put("last_state_sent", G203.HOME_OFF); b.put("last_code_at", "2026-12-19 11:00"); b.put("send_tries", 1);
        assertEquals("", ShutdownService.decide(b, now)); // waiting under 2 hours
        assertEquals("resend", ShutdownService.decide(b, now.plusHours(1)));
        b.put("send_tries", 3);
        assertEquals("give up", ShutdownService.decide(b, now.plusHours(1)));
        b.put("no_answer_noted", "2026-12-19 13:00");
        assertEquals("", ShutdownService.decide(b, now.plusHours(1)));
        // the box confirmed
        b.put("last_box_reply", "Relay OFF (Home power OFF)"); b.put("last_reply_at", "2026-12-19 11:01");
        assertTrue(ShutdownService.confirmed(b));
        assertEquals("", ShutdownService.decide(b, now.plusHours(5)));
        assertTrue(G203.state(b).contains("confirmed"));
        // paid: the box must be switched back on
        b.put("power", "On");
        assertEquals("send", ShutdownService.decide(b, now));
        // setup not finished, or a problem on the row: nothing is sent
        Map<String, Object> c = box(); c.put("setup_stage", "Step 1 sent 2026-12-19 10:05");
        assertEquals("", ShutdownService.decide(c, now));
        assertTrue(G203.state(c).startsWith("Setup: step 2 of 2"));
        // a box with no password of its own uses the factory one
        assertEquals("1234", G203.passwordOf(new HashMap<>()));
        Map<String, Object> d = box(); d.put("check", "This SIM is on another box");
        assertEquals("", ShutdownService.decide(d, now));
        assertEquals("2026-12-19 11:01:30", ShutdownService.lagos("2026-12-19T10:01:30.000Z"));
    }

    @Test
    void dailyStateCheck() {
        LocalDateTime morning = LocalDateTime.of(2026, 12, 20, 9, 15), early = LocalDateTime.of(2026, 12, 20, 8, 45);
        Map<String, Object> b = box(); b.put("power", "On: paid up");
        assertFalse(ShutdownService.checkDue(b, morning)); // never told a state yet
        b.put("last_state_sent", G203.HOME_ON);
        assertTrue(ShutdownService.checkDue(b, morning));
        assertFalse(ShutdownService.checkDue(b, early));
        b.put("last_check_at", "2026-12-20 09:00:10");
        assertFalse(ShutdownService.checkDue(b, morning)); // once a day
        assertTrue(ShutdownService.awaitingCheck(b));
        b.put("last_reply_at", "2026-12-20 09:01:00"); b.put("last_box_reply", "Relay current state: OFF (Home power OFF)");
        assertFalse(ShutdownService.awaitingCheck(b));
        // the box forgot its state: unconfirmed, so with automatic sending on it is told again
        b.put("last_code_at", "2026-12-10 10:00:00");
        assertFalse(ShutdownService.confirmed(b));
        assertEquals("resend", ShutdownService.decide(b, morning));
        b.put("last_box_reply", "Relay current state: ON (Home power ON)");
        assertTrue(ShutdownService.confirmed(b));
        assertEquals("", ShutdownService.decide(b, morning));
        // told ON a few minutes ago and the box already says OFF: resend at once, without the 2-hour wait
        b.put("last_code_at", "2026-12-20 09:00:00"); b.put("last_box_reply", "Relay current state: OFF (Home power OFF)");
        assertEquals("resend", ShutdownService.decide(b, morning));
        b.remove("last_reply_at"); // no reply yet: wait
        assertEquals("", ShutdownService.decide(b, morning));
    }

    @Test
    void techniciansInTheField() {
        java.time.LocalDate today = java.time.LocalDate.of(2026, 12, 20);
        Map<String, Object> b = box(); b.put("_key", "SDB-0009"); b.put("wo_no", "WO-0009"); b.put("power", "On");
        Map<String, Object> wo = new HashMap<>(); wo.put("wo_no", "WO-0009"); wo.put("technician", "Ade Tech"); wo.put("status", "In progress");
        Map<String, java.util.List<Map<String, Object>>> d = new HashMap<>();
        d.put("Shutdown_Boxes", java.util.List.of(b)); d.put("Work_Orders", java.util.List.of(wo));
        // their open job: yes; another technician: no
        assertEquals("WO-0009", ShutdownService.access(d, b, "Ade Tech", today));
        assertNull(ShutdownService.access(d, b, "Someone Else", today));
        // the job is completed: their control ends
        wo.put("status", "Completed");
        assertNull(ShutdownService.access(d, b, "Ade Tech", today));
        // unless an admin allows it, until a date
        b.put("tech_access_for", "Ade Tech"); b.put("tech_access_until", "2026-12-21");
        assertEquals(ShutdownService.GRANT, ShutdownService.access(d, b, "Ade Tech", today));
        assertNull(ShutdownService.access(d, b, "Ade Tech", today.plusDays(2)));
        assertNull(ShutdownService.access(d, b, "Someone Else", today));
        // the box found by sale when the work order is not on it
        Map<String, Object> b2 = box(); b2.put("_key", "SDB-0010"); b2.put("sale_id", "SL-0010");
        Map<String, Object> wo2 = new HashMap<>(); wo2.put("wo_no", "WO-0010"); wo2.put("sale_id", "SL-0010"); wo2.put("technician", "Ade Tech"); wo2.put("status", "Planned");
        d.put("Shutdown_Boxes", java.util.List.of(b, b2)); d.put("Work_Orders", java.util.List.of(wo, wo2));
        assertEquals("WO-0010", ShutdownService.access(d, b2, "Ade Tech", today));
        // a second box on the same sale: the technician gets both
        Map<String, Object> b3 = box(); b3.put("_key", "SDB-0011"); b3.put("sale_id", "SL-0010");
        d.put("Shutdown_Boxes", java.util.List.of(b, b2, b3));
        assertEquals("WO-0010", ShutdownService.access(d, b3, "Ade Tech", today));
        // a field test holds the box: no automatic codes until it ends
        LocalDateTime now = LocalDateTime.of(2026, 12, 20, 10, 0);
        b.put("last_state_sent", G203.HOME_OFF);
        assertEquals("send", ShutdownService.decide(b, now));
        b.put("field_hold_until", "2026-12-20 14:00:00"); b.put("field_hold_by", "Ade Tech");
        assertTrue(ShutdownService.onHold(b, now));
        assertEquals("", ShutdownService.decide(b, now));
        assertFalse(ShutdownService.checkDue(b, now));
        assertTrue(G203.state(b).startsWith("Field test by Ade Tech"));
        assertFalse(ShutdownService.onHold(b, now.plusHours(5)));
        // switched OFF by hand in the office: held, and said so
        b.put("field_hold_wo", ShutdownService.MANUAL); b.put("field_hold_by", "finance1"); b.put("field_hold_until", "2026-12-21 10:00:00");
        b.put("last_code_sent", "Turned OFF by finance1: OFF (home OFF)");
        assertEquals("", ShutdownService.decide(b, now));
        assertTrue(G203.state(b).startsWith("Held by hand (finance1) until 2026-12-21 10:00:00: OFF (home OFF)"), G203.state(b));
    }

    @Test
    void lockedOffStaysOffAndIsEnforced() {
        LocalDateTime now = LocalDateTime.of(2026, 12, 20, 10, 0);
        Map<String, Object> b = box(); b.put("power", "On: paid up");
        // locked OFF by the office: the payments say ON, but the box must stay OFF, with no end time
        b.put("field_hold_wo", ShutdownService.LOCK); b.put("field_hold_by", "finance1"); b.put("field_hold_until", ShutdownService.LOCK_UNTIL);
        b.put("last_state_sent", G203.HOME_OFF); b.put("last_code_at", "2026-12-20 09:00:00"); b.put("send_tries", 1);
        assertTrue(ShutdownService.locked(b));
        assertTrue(ShutdownService.onHold(b, now.plusYears(5)));
        assertEquals(G203.HOME_OFF, ShutdownService.target(b, now));
        assertTrue(G203.state(b).startsWith("Locked OFF by finance1 until someone turns it on"), G203.state(b));
        assertEquals("", ShutdownService.decide(b, now)); // no "send ON" although the payments say ON
        assertTrue(ShutdownService.checkDue(b, now)); // still asked its state every day
        // the box reports ON (bypassed or tampered with): told OFF again at once, up to 3 times
        b.put("last_box_reply", "Relay current state: ON (Home power ON)"); b.put("last_reply_at", "2026-12-20 09:05:00");
        assertEquals("resend", ShutdownService.decide(b, now));
        b.put("send_tries", 3);
        assertEquals("give up", ShutdownService.decide(b, now)); // staff told: tampering suspected
        b.put("no_answer_noted", "2026-12-20 10:00:00");
        assertEquals("", ShutdownService.decide(b, now));
        // next day's check: still ON, so it is told OFF again (every day while it stays wrong)
        b.put("last_check_at", "2026-12-21 09:00:00"); b.put("last_reply_at", "2026-12-21 09:01:00");
        assertEquals("enforce", ShutdownService.decide(b, now.plusDays(1)));
        // it obeys: nothing more
        b.put("last_box_reply", "Relay current state: OFF (Home power OFF)");
        assertEquals("", ShutdownService.decide(b, now.plusDays(1)));
        // the same after giving up on a box that is not locked: the daily check that finds it wrong tells it again
        Map<String, Object> c = box(); c.put("power", "Off: instalment overdue");
        c.put("last_state_sent", G203.HOME_OFF); c.put("last_code_at", "2026-12-20 09:00:00"); c.put("send_tries", 3);
        c.put("no_answer_noted", "2026-12-20 12:00:00"); c.put("last_check_at", "2026-12-21 09:00:00");
        c.put("last_reply_at", "2026-12-21 09:01:00"); c.put("last_box_reply", "Relay current state: ON (Home power ON)");
        assertEquals("enforce", ShutdownService.decide(c, now.plusDays(1)));
        // a technician's field test still pauses everything; the office's hold does not stop the target
        Map<String, Object> t = box(); t.put("field_hold_until", "2026-12-20 14:00:00"); t.put("field_hold_wo", "WO-0001"); t.put("last_state_sent", G203.HOME_OFF);
        assertNull(ShutdownService.target(t, now));
        assertTrue(ShutdownService.techHold(t, now));
        assertFalse(ShutdownService.techHold(b, now));
    }

    @Test
    void managersApprove() {
        com.empire.investments.model.User u = new com.empire.investments.model.User();
        u.setRole(com.empire.investments.model.User.Role.STAFF);
        assertFalse(u.manages());
        u.setManager(true);
        assertTrue(u.manages());
        u.setRole(com.empire.investments.model.User.Role.CUSTOMER);
        assertFalse(u.manages());
    }

    @Test
    void keyFileIsCleaned() {
        assertEquals("abcDEF123_-.", SimbaseClient.clean("\uFEFFabcDEF123_-.\n"));
        assertEquals("abcdef", SimbaseClient.clean("Bearer abc\r\ndef "));
        assertEquals("abcdef", SimbaseClient.clean("abc\u200Bdef"));
        assertEquals("", SimbaseClient.clean("  \n"));
    }
}
