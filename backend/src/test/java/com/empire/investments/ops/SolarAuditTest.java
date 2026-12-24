package com.empire.investments.ops;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SolarAuditTest {

    static final String AUDIT = """
            {"inverter":{"make":"Felicity","kva":3.5,"status":"Working"},
             "batteries":{"type":"Tubular","count":4,"volts":12,"ah":220,"age_years":4,"health":"Weak"},
             "panels":{"count":6,"watts":400,"condition":"Dirty"},
             "readings":{"battery_v":43,"pv_w":200},
             "safety":{"dc_isolator":"None","surge":"Fault","earth":"OK"}}""";

    @Test
    void sizesFromTheAudit() {
        JsonNode a = SolarAudit.parse(AUDIT);
        SolarAudit.Sizes z = SolarAudit.sizes(a);
        assertEquals(3.5, z.inverterKva());
        assertEquals(10.56, z.batteryKwh());
        assertEquals(6, z.panels());
    }

    @Test
    void findingsSayWhatIsWrong() {
        String f = SolarAudit.findings(SolarAudit.parse(AUDIT), 3500, 12);
        assertTrue(f.contains("Inverter too small"), f);
        assertTrue(f.contains("Battery bank 10.56 kWh (Tubular), about 3.17 kWh usable"), f);
        assertTrue(f.contains("near the end of their life"), f);
        assertTrue(f.contains("Batteries weak"), f);
        assertTrue(f.contains("Panels 2.4 kWp, making about 10.8 kWh"), f);
        assertTrue(f.contains("Panels giving only 200 W"), f);
        assertTrue(f.contains("Panels: dirty"), f);
        assertTrue(f.contains("Unsafe: no dc isolator"), f);
        assertTrue(f.contains("Unsafe: Surge protection faulty"), f);
        assertFalse(f.contains("Earthing"), f);
    }

    @Test
    void goodSystemAndBadInput() {
        String f = SolarAudit.findings(SolarAudit.parse("{\"inverter\":{\"kva\":5},\"batteries\":{\"type\":\"Lithium\",\"count\":1,\"volts\":51.2,\"ah\":100}}"), 2000, 0);
        assertTrue(f.contains("Inverter OK for the load"), f);
        assertTrue(f.contains("about 4.61 kWh usable"), f);
        assertTrue(SolarAudit.findings(SolarAudit.parse("{\"inverter\":{\"kva\":5000}}"), 0, 0).contains("looks like watts"));
        assertNull(SolarAudit.parse("not json"));
        assertEquals("", SolarAudit.findings(null, 0, 0));
    }
}
