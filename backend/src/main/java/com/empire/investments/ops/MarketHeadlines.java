package com.empire.investments.ops;

import java.time.LocalDate;
import java.time.Month;
import java.time.YearMonth;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Market figures read from news headlines (the morning feeds), so Market figures fill in by themselves:
 * <ul>
 *   <li>NBS releases: "Petrol price rises to N1,288, diesel hits N1,648 in March — NBS", "Inflation eases to 14.45% in
 *       November": the national averages / headline inflation for the month named;</li>
 *   <li>NNPC pump price changes in Abuja: "NNPC raises petrol price to N1,100 per litre in Abuja": this month's petrol.</li>
 * </ul>
 * Only clear headlines are used (a month, a figure in a sensible range); anything else is left for a person to type.
 */
final class MarketHeadlines {

    private MarketHeadlines() {}

    /** One figure found: the month it is for, the Market figures column, its value, and the headline it came from. */
    record Figure(YearMonth month, String field, double value, String source) { }

    private static final Pattern NUM = Pattern.compile("(?:₦|N|NGN)\\s?([0-9]{1,3}(?:,[0-9]{3})+|[0-9]{3,4})(?:\\.[0-9]+)?", Pattern.CASE_INSENSITIVE);
    private static final Pattern PCT = Pattern.compile("([0-9]{1,2}(?:\\.[0-9]{1,2})?)\\s?(?:%|per\\s?cent)", Pattern.CASE_INSENSITIVE);
    private static final Pattern PETROL = Pattern.compile("petrol|\\bpms\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern DIESEL = Pattern.compile("diesel|\\bago\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern NBS = Pattern.compile("\\bnbs\\b|national bureau of statistics|average (retail )?price|price watch", Pattern.CASE_INSENSITIVE);
    private static final Pattern NNPC_ABUJA = Pattern.compile("nnpc.*abuja|abuja.*nnpc", Pattern.CASE_INSENSITIVE);
    private static final Pattern INFLATION = Pattern.compile("\\binflation\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern NOT_HEADLINE_INFLATION = Pattern.compile("food inflation|core inflation|food prices|\\bus\\b|u\\.s\\.|uk\\b|ghana|kenya|egypt|south africa|euro", Pattern.CASE_INSENSITIVE);
    private static final Pattern MONTH = Pattern.compile("\\b(january|february|march|april|may|june|july|august|september|october|november|december)\\b(?:\\s+(20[0-9]{2}))?", Pattern.CASE_INSENSITIVE);

    static List<Figure> read(String headline, LocalDate published) {
        List<Figure> out = new ArrayList<>();
        if (headline == null || headline.isBlank()) return out;
        String t = headline.replace(' ', ' ');
        LocalDate when = published == null ? LocalDate.now() : published;
        YearMonth named = month(t, when);

        // NBS fuel prices: the national average for the month named
        if (NBS.matcher(t).find() && named != null) {
            fuel(t, PETROL, DIESEL, "petrol_price", named, headline, out);
            fuel(t, DIESEL, PETROL, "diesel_price", named, headline, out);
        } else if (NNPC_ABUJA.matcher(t).find() && PETROL.matcher(t).find()) {
            // a pump price change at NNPC stations in Abuja: this month's petrol price
            fuel(t, PETROL, DIESEL, "petrol_price", YearMonth.from(when), headline, out);
        }
        // headline inflation for the month named
        if (INFLATION.matcher(t).find() && !NOT_HEADLINE_INFLATION.matcher(t).find() && named != null) {
            Matcher m = PCT.matcher(t.substring(indexOf(t, INFLATION)));
            if (m.find()) {
                double v = Double.parseDouble(m.group(1));
                if (v >= 1 && v <= 60) out.add(new Figure(named, "inflation_pct", Math.round(v * 100) / 10000.0, headline));
            }
        }
        return out;
    }

    /** The first naira figure after the fuel's name (and before the other fuel's name). */
    private static void fuel(String t, Pattern fuel, Pattern other, String field, YearMonth m, String headline, List<Figure> out) {
        Matcher f = fuel.matcher(t);
        if (!f.find()) return;
        String rest = t.substring(f.end());
        Matcher o = other.matcher(rest);
        if (o.find()) rest = rest.substring(0, o.start());
        Matcher n = NUM.matcher(rest);
        if (!n.find()) return;
        double v = Double.parseDouble(n.group(1).replace(",", ""));
        if (v >= 300 && v <= 5000) out.add(new Figure(m, field, v, headline));
    }

    private static int indexOf(String t, Pattern p) {
        Matcher m = p.matcher(t);
        return m.find() ? m.start() : 0;
    }

    /** The month named in the headline; with no year, the latest such month not after the day it was published. */
    static YearMonth month(String t, LocalDate published) {
        Matcher m = MONTH.matcher(t);
        boolean found = false;
        while (m.find()) {
            // "may" is often the verb ("prices may rise"): only "in May", "for May", "May 2026" count
            if (!m.group(1).equalsIgnoreCase("may") || m.group(2) != null
                    || t.substring(0, m.start()).toLowerCase(Locale.ROOT).matches(".*\\b(in|for|of|since)\\s+$")) { found = true; break; }
        }
        if (!found) return null;
        Month mo = Month.valueOf(m.group(1).toUpperCase(Locale.ROOT));
        if (m.group(2) != null) return YearMonth.of(Integer.parseInt(m.group(2)), mo);
        YearMonth ym = YearMonth.of(published.getYear(), mo);
        return ym.isAfter(YearMonth.from(published)) ? ym.minusYears(1) : ym;
    }
}
