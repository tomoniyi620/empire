package com.empire.investments.ops;

import org.junit.jupiter.api.Test;

import java.time.YearMonth;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** The tracker's Monthly Mileage PDF, as OpenPDF reads its pages. */
class MileageImportTest {

    @Test
    void readsCarsPlatesAndMonthlyTotals() {
        List<String> pages = List.of(
                "Index Name Device IDAll Parents\n 1 CAMRY(BWR157EY) 6038163817 Owner1\n 2 CAMRY(BWR830EY) 6038163110 Owner1\n 3 []\n 4 []\n 1",
                "User Group NameUsage daysUsage Rate\n Owner1 Default 30 100%\n Owner1 Default 23 76.67%\n Total\n 1",
                "Total Mileage(km)2026/11/1(km)2026/11/2(km)\n 2184.14 0.01 0.01\n 369.73 0.02 0.01\n 2553.87 0.03 0.02\n 1",
                "2026/11/3(km) 2026/11/4(km) 2026/11/5(km)\n 0.01 107.54 277.23\n 0.01 0.09 0.04\n 0.02 107.63 277.27\n 1");
        MileageImport.Report r = MileageImport.parse(pages);
        assertEquals(YearMonth.of(2026, 11), r.month());
        assertEquals(2, r.cars().size());
        assertEquals("BWR157EY", r.cars().get(0).plate());
        assertEquals("6038163817", r.cars().get(0).deviceId());
        assertEquals(2184.14, r.cars().get(0).km(), 0.001);
        assertEquals("BWR830EY", r.cars().get(1).plate());
        assertEquals(369.73, r.cars().get(1).km(), 0.001);
        // the fleet tab writes plates with dashes
        assertEquals(MileageImport.plateKey("BWR-157-EY"), MileageImport.plateKey(r.cars().get(0).plate()));
    }

    @Test
    void refusesOtherFiles() {
        assertThrows(org.springframework.web.server.ResponseStatusException.class, () -> MileageImport.parse(List.of("Invoice INV-0001\nTotal 5,000")));
    }
}
