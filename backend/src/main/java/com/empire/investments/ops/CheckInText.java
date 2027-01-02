package com.empire.investments.ops;

import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Check-in wording: the greeting for the time of day, and the wording for a customer whose job had no solar panels (backup only: inverter and batteries). The standard
 * messages in Settings are written for solar; for backup-only customers any sentence about panels is left out and
 * "solar system" becomes "backup power system", so they are never told to clean panels they do not have.
 * The staff screen (frontend CheckInMessage.tsx, forBackup) applies the same rule.
 */
public final class CheckInText {

    private CheckInText() {}

    /**
     * Good morning / Good afternoon / Good evening by the time in Lagos (afternoon from 12 noon, evening from 4 pm), or
     * Good day when the phone number is foreign. The same rule as the frontend's lib/greeting.ts.
     */
    public static String greeting(String phone, ZonedDateTime now) {
        if (isForeignPhone(phone)) return "Good day";
        int hour = now.withZoneSameInstant(ZoneId.of("Africa/Lagos")).getHour();
        return hour < 12 ? "Good morning" : hour < 16 ? "Good afternoon" : "Good evening";
    }

    /** A message that starts with "Hello" starts with the greeting for the time of day instead. */
    public static String withGreeting(String text, String phone, ZonedDateTime now) {
        if (text == null) return null;
        return text.replaceFirst("^\\s*(?i:hello)\\b", greeting(phone, now));
    }

    static boolean isForeignPhone(String phone) {
        String raw = phone == null ? "" : phone.trim();
        if (raw.isEmpty()) return false;
        String digits = raw.replaceAll("\\D", "");
        if (digits.isEmpty()) return false;
        // + or 00 and then a country code (country codes never start with 0)
        String intl = raw.startsWith("+") ? digits : digits.matches("^00[1-9].*") ? digits.substring(2) : null;
        if (intl != null && intl.startsWith("0")) return false;
        if (intl != null) return !intl.startsWith("234");
        // no + or 00: Nigerian numbers are 0 + 10 digits, or 234 + 10 digits; anything else this long is foreign
        if (digits.startsWith("0") || digits.startsWith("234")) return false;
        return digits.length() > 10;
    }

    public static String forBackup(String text) {
        if (text == null || text.isBlank()) return text;
        List<String> kept = new ArrayList<>();
        for (String sentence : text.trim().split("(?<=[.!?])\\s+"))
            if (!sentence.toLowerCase(Locale.ROOT).contains("panel")) kept.add(sentence);
        return String.join(" ", kept)
                .replace("solar systems", "backup power systems").replace("Solar systems", "Backup power systems")
                .replace("solar system", "backup power system").replace("Solar system", "Backup power system");
    }
}
