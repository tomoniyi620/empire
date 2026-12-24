package com.empire.investments.sitephotos;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class SitePhotoStepsTest {

    @Test
    void stepsAreUniqueAndBothPhasesHaveRequiredOnes() {
        Set<String> seen = new HashSet<>();
        for (SitePhotoSteps.Step s : SitePhotoSteps.ALL) assertTrue(seen.add(s.phase() + "/" + s.key()), s.key());
        assertTrue(SitePhotoSteps.ALL.stream().anyMatch(s -> s.phase().equals("BEFORE") && s.required()));
        assertTrue(SitePhotoSteps.ALL.stream().anyMatch(s -> s.phase().equals("AFTER") && s.required()));
        assertEquals("Roof where the panels will go", SitePhotoSteps.find("before", "ROOF").title());
        assertNull(SitePhotoSteps.find("AFTER", "roof"));
    }

    @Test
    void onlyNewWorkOrdersAreHeldUp() {
        assertTrue(SitePhotoService.needsPhotos(Map.of("date_issued", "2026-12-24")));
        assertTrue(SitePhotoService.needsPhotos(Map.of("date_issued", "2027-01-05")));
        assertFalse(SitePhotoService.needsPhotos(Map.of("date_issued", "2026-12-01")), "started before the photos existed");
        assertFalse(SitePhotoService.needsPhotos(Map.of()));
    }
}
