package com.empire.investments.assistant;

import com.anthropic.core.ObjectMappers;
import com.empire.investments.model.User;
import com.empire.investments.ops.OpsAccess;
import com.empire.investments.ops.OpsRecordRepository;
import com.empire.investments.ops.OpsSchema;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

class StaffAssistantTest {

    static User staff(String username, User.Department d) {
        User u = new User();
        u.setUsername(username);
        u.setRole(User.Role.STAFF);
        u.setDepartment(d);
        return u;
    }

    StaffAssistant assistant() throws Exception {
        OpsSchema schema = new OpsSchema(new ObjectMapper());
        OpsAccess access = new OpsAccess(schema, Mockito.mock(OpsRecordRepository.class), new ObjectMapper());
        return new StaffAssistant(schema, access, null, "", "none");
    }

    @Test
    void draftsKeepOnlyWhatThePersonMayEnter() throws Exception {
        StaffAssistant a = assistant();
        User hr = staff("funke", User.Department.LEGAL_HR);
        StaffAssistant.Draft d = a.draft(hr, Map.of("sheet", "HR_Leave", "summary", "Annual leave",
                "fields", Map.of("leave_type", "Annual", "start_date", "2027-01-05", "made_up", "x", "balance", 3)));
        assertNotNull(d);
        assertEquals("/staff/sheet/", d.app());
        assertEquals("2027-01-05", d.fields().get("start_date"));
        assertFalse(d.fields().containsKey("made_up"));   // not a field
        assertFalse(d.fields().containsKey("balance"));   // worked out by the app, not typed
        // a tab they cannot edit, or one that does not exist: no draft
        assertNull(a.draft(hr, Map.of("sheet", "Sales", "fields", Map.of("customer", "x"), "summary", "")));
        assertNull(a.draft(hr, Map.of("sheet", "Nope", "fields", Map.of(), "summary", "")));
        // a choice that is not one of the options is left out
        StaffAssistant.Draft s = a.draft(staff("bola", User.Department.SAFETY), Map.of("sheet", "Safety_Inspections", "summary", "",
                "fields", Map.of("result", "Fail: stop work", "business", "Mars")));
        assertEquals("Fail: stop work", s.fields().get("result"));
        assertFalse(s.fields().containsKey("business"));
    }

    @Test
    void conversationIsTidied() {
        List<StaffAssistant.Turn> t = StaffAssistant.tidy(List.of(
                new StaffAssistant.Turn("assistant", "Hello"),
                new StaffAssistant.Turn("user", "How do I"),
                new StaffAssistant.Turn("user", "add a lead?"),
                new StaffAssistant.Turn("user", " ")));
        assertEquals(1, t.size());
        assertEquals("user", t.get(0).role());
        assertEquals("How do I\n\nadd a lead?", t.get(0).text());
        assertEquals(StaffAssistant.MAX_CHARS, StaffAssistant.tidy(List.of(new StaffAssistant.Turn("user", "x".repeat(9000)))).get(0).text().length());
    }

    @Test
    void tabsAndRequestForThePerson() throws Exception {
        StaffAssistant a = assistant();
        User safety = staff("bola", User.Department.SAFETY);
        String tabs = a.tabsFor(safety);
        assertTrue(tabs.contains("## Safety_Inspections"));
        assertTrue(tabs.contains("| editable"));
        assertFalse(tabs.contains("## Sales |"));
        assertFalse(tabs.contains("## Payments |"));
        // the request builds and turns into JSON with this app's Jackson
        String json = ObjectMappers.jsonMapper().writeValueAsString(a.params(safety, List.of(new StaffAssistant.Turn("user", "Hi")), true)._body());
        JsonNode b = new ObjectMapper().readTree(json);
        assertEquals("claude-opus-5-5", b.path("model").asText());
        assertEquals("adaptive", b.path("thinking").path("type").asText());
        assertEquals("medium", b.path("output_config").path("effort").asText());
        assertEquals("draft_record", b.path("tools").get(0).path("name").asText());
        assertEquals("default", b.path("fallbacks").asText());
        assertEquals("ephemeral", b.path("system").get(1).path("cache_control").path("type").asText());
        assertFalse(a.configured());
    }

    @Test
    void personalDetailsAreNeverSent() {
        java.util.function.Function<String, String> f = q -> StaffAssistant.personalDetail(List.of(new StaffAssistant.Turn("user", q)));
        assertEquals("phone number", f.apply("Draft a lead for Ada, 08031234567"));
        assertEquals("phone number", f.apply("call +234 803 123 4567"));
        assertEquals("email address", f.apply("her email is ada@example.com"));
        assertEquals("account, BVN, NIN or card number", f.apply("pay into 0123456789 at GTB"));
        assertEquals("account, BVN, NIN or card number", f.apply("NIN 12345678901"));
        assertNull(f.apply("Leave from 2027-01-05 to 2027-01-09"));
        assertNull(f.apply("Quote 2 batteries at 1,250,000 naira, 5 kVA inverter"));
        assertNull(f.apply("How do I record a toolbox talk?"));
        // only what staff typed is checked, not the assistant's answers
        assertNull(StaffAssistant.personalDetail(List.of(new StaffAssistant.Turn("assistant", "Call 09066059936"))));
    }
}
