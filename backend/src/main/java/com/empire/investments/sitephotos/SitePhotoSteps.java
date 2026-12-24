package com.empire.investments.sitephotos;

import java.util.List;

/** The guided steps: what to photograph before the job starts and after it is finished, in order. */
public final class SitePhotoSteps {

    private SitePhotoSteps() {}

    public record Step(String phase, String key, String title, String hint, boolean required) {}

    public static final List<Step> ALL = List.of(
            new Step("BEFORE", "front", "Front of the property", "Stand back so the house number, gate or a landmark shows.", true),
            new Step("BEFORE", "roof", "Roof where the panels will go", "The whole area, with any cracks, rust, leaks or shade (trees, tanks, walls).", true),
            new Step("BEFORE", "db", "Distribution board, cover open", "Breakers and wiring clearly visible, with any burnt or loose parts.", true),
            new Step("BEFORE", "meter", "Electricity meter", "The meter and its number.", true),
            new Step("BEFORE", "inverter_spot", "Where the inverter and batteries will go", "The wall and floor space, showing ventilation and how close it is to water.", true),
            new Step("BEFORE", "existing", "Existing equipment (if any)", "Old inverter, batteries, generator or panels, as they are now.", false),
            new Step("BEFORE", "cable_route", "Cable route, roof to inverter", "Where the cables will run.", false),
            new Step("AFTER", "panels", "Panels on the roof", "The whole array from a safe spot; every panel in the picture.", true),
            new Step("AFTER", "mounting", "Mounting and roof fixings", "A close-up of the rails, clamps and sealed roof fixings.", true),
            new Step("AFTER", "earthing", "Earthing", "The earth rod and its connection.", true),
            new Step("AFTER", "inverter_batteries", "Inverter and batteries installed", "Front view, both clearly visible and fixed in place.", true),
            new Step("AFTER", "protection", "Isolators, breakers and surge protection", "DC isolator, AC breakers and the surge protector, with their labels.", true),
            new Step("AFTER", "db_after", "Distribution board after the work", "Cover open, new wiring tidy and labelled.", true),
            new Step("AFTER", "screen", "Inverter screen working", "The screen showing solar coming in and the battery charging.", true),
            new Step("AFTER", "cabling", "Cable runs", "Cables in trunking or conduit, neatly clipped.", false),
            new Step("AFTER", "cleanup", "Site left clean", "The work area after clean-up.", false),
            new Step("AFTER", "handover", "Handover with the customer", "Only if the customer agrees to be in the picture.", false));

    public static Step find(String phase, String key) {
        for (Step s : ALL) if (s.phase().equalsIgnoreCase(phase) && s.key().equalsIgnoreCase(key)) return s;
        return null;
    }
}
