package com.empire.investments.broadcast;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Nigerian holidays Empire sends greetings for, and a suggested greeting for each. Islamic holidays follow the moon:
 * their dates are marked expected and should be checked when the Federal Government announces them.
 */
final class HolidayCalendar {

    private HolidayCalendar() {
    }

    static List<Holiday> defaults() {
        List<Holiday> out = new ArrayList<>();
        add(out, "Christmas", "2026-12-25", false, true);
        add(out, "New Year", "2027-01-01", false, true);
        add(out, "Eid-el-Fitr", "2027-03-10", true, false);
        add(out, "Easter", "2027-03-28", false, false);
        add(out, "Workers' Day", "2027-05-01", false, true);
        add(out, "Eid-el-Kabir", "2027-05-16", true, false);
        add(out, "Democracy Day", "2027-06-12", false, true);
        add(out, "Eid-el-Maulud", "2027-08-15", true, false);
        add(out, "Independence Day", "2027-10-01", false, true);
        return out;
    }

    private static void add(List<Holiday> out, String name, String date, boolean expected, boolean yearly) {
        Holiday h = new Holiday();
        h.setName(name);
        h.setDate(LocalDate.parse(date));
        h.setExpected(expected);
        h.setYearly(yearly);
        h.setGreeting(greetingFor(name));
        out.add(h);
    }

    static String titleFor(String name) {
        String n = name.toLowerCase(Locale.ROOT);
        if (n.contains("christmas")) return "Merry Christmas from Empire!";
        if (n.contains("new year")) return "Happy New Year from Empire!";
        if (n.contains("fitr")) return "Eid Mubarak from Empire!";
        if (n.contains("kabir") || n.contains("adha")) return "Eid Mubarak from Empire!";
        if (n.contains("maulud") || n.contains("mawlid")) return "Happy Eid-el-Maulud from Empire!";
        if (n.contains("easter")) return "Happy Easter from Empire!";
        if (n.contains("worker")) return "Happy Workers' Day from Empire!";
        if (n.contains("democracy")) return "Happy Democracy Day from Empire!";
        if (n.contains("independence")) return "Happy Independence Day from Empire!";
        return "Happy " + name + " from Empire!";
    }

    static String greetingFor(String name) {
        String n = name.toLowerCase(Locale.ROOT);
        String sign = "\n\nWith warm wishes,\nThe Empire International family";
        if (n.contains("christmas"))
            return "Dear {first_name},\n\nMerry Christmas! Thank you for being part of the Empire family this year. "
                    + "May this season fill your home with joy, peace and light, and may you and your loved ones enjoy every moment together." + sign;
        if (n.contains("new year"))
            return "Dear {first_name},\n\nHappy New Year! Thank you for walking with us through the past year. "
                    + "We wish you good health, steady power and great success in the year ahead. Here's to building more together." + sign;
        if (n.contains("fitr"))
            return "Dear {first_name},\n\nEid Mubarak! As Ramadan ends, we pray that Allah accepts your fasting and prayers, "
                    + "and that this Eid brings joy, peace and blessings to you and your family." + sign;
        if (n.contains("kabir") || n.contains("adha"))
            return "Dear {first_name},\n\nEid Mubarak! May this Eid-el-Kabir bring you and your family peace, happiness and abundant blessings, "
                    + "and may your sacrifices be accepted." + sign;
        if (n.contains("maulud") || n.contains("mawlid"))
            return "Dear {first_name},\n\nHappy Eid-el-Maulud! As we remember the birth of the Holy Prophet, we wish you and your family "
                    + "peace, love and blessings." + sign;
        if (n.contains("easter"))
            return "Dear {first_name},\n\nHappy Easter! May the hope and renewal of this season bring you and your family joy, peace and new beginnings." + sign;
        if (n.contains("worker"))
            return "Dear {first_name},\n\nHappy Workers' Day! Today we celebrate the hard work that keeps our homes, businesses and nation moving. "
                    + "Thank you for all you do." + sign;
        if (n.contains("democracy"))
            return "Dear {first_name},\n\nHappy Democracy Day! We celebrate the freedom and resilience of our great nation, "
                    + "and we remain committed to powering progress for every Nigerian home and business." + sign;
        if (n.contains("independence"))
            return "Dear {first_name},\n\nHappy Independence Day! Proudly Nigerian, we celebrate our nation's journey and look forward to a brighter, "
                    + "better-powered future together." + sign;
        return "Dear {first_name},\n\nHappy " + name + "! We wish you and your loved ones a wonderful celebration." + sign;
    }
}
