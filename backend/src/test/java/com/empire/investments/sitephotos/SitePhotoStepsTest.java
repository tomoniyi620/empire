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
    void aBackupOnlySystemIsNotAskedForRoofOrPanelPhotos() {
        var backup = new SitePhotoService.Kit(false, true, true, "Backup only", "Basic Lite package list");
        var keys = SitePhotoService.stepsFor(backup).stream().map(SitePhotoSteps.Step::key).toList();
        for (String k : java.util.List.of("roof", "cable_route", "panels", "mounting")) assertFalse(keys.contains(k), k);
        for (String k : java.util.List.of("front", "db", "meter", "inverter_spot", "earthing", "inverter_batteries", "protection", "screen")) assertTrue(keys.contains(k), k);
        assertTrue(SitePhotoSteps.find("AFTER", "screen").hintFor(false).contains("grid or generator"));
        assertTrue(SitePhotoSteps.find("AFTER", "screen").hintFor(true).contains("solar"));

        var full = SitePhotoService.stepsFor(new SitePhotoService.Kit(true, true, true, "Solar", "x"));
        assertEquals(SitePhotoSteps.ALL.size(), full.size(), "panels with storage: every step");
        assertEquals(SitePhotoSteps.ALL.size(), SitePhotoService.stepsFor(SitePhotoService.Kit.UNKNOWN).size(), "could not tell: every step");

        var panelsOnly = SitePhotoService.stepsFor(new SitePhotoService.Kit(true, false, true, "Panels only", "x")).stream().map(SitePhotoSteps.Step::key).toList();
        assertTrue(panelsOnly.contains("panels") && !panelsOnly.contains("inverter_batteries"));
    }

    @Test
    void anUploadedPhotoKeepsWhenItWasTakenUnlessThatMakesNoSense() {
        var now = java.time.LocalDateTime.of(2026, 12, 24, 12, 0);
        assertEquals(java.time.LocalDateTime.of(2026, 12, 20, 9, 30, 5), SitePhotoService.takenAt("2026-12-20T09:30:05", now));
        assertNull(SitePhotoService.takenAt("2027-01-01T00:00:00", now), "in the future");
        assertNull(SitePhotoService.takenAt("1999-05-01T00:00:00", now), "camera clock never set");
        assertNull(SitePhotoService.takenAt("rubbish", now));
        assertNull(SitePhotoService.takenAt(null, now));
    }

    @Test
    void onlyNewWorkOrdersAreHeldUp() {
        assertTrue(SitePhotoService.needsPhotos(Map.of("date_issued", "2026-12-24")));
        assertTrue(SitePhotoService.needsPhotos(Map.of("date_issued", "2027-01-05")));
        assertFalse(SitePhotoService.needsPhotos(Map.of("date_issued", "2026-12-01")), "started before the photos existed");
        assertFalse(SitePhotoService.needsPhotos(Map.of()));
    }
}
