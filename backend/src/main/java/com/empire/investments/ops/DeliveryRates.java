package com.empire.investments.ops;

import java.time.LocalDate;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static com.empire.investments.ops.OpsCalculator.*;

/**
 * Delivery prices from the carriers' rate cards (Delivery_Rates): per kg with a minimum charge (parcel or shared
 * load), or per truck load up to a weight. For a purchase order's route (supplier's state to where it is delivered)
 * and its total weight, every rate in use is priced and the cheapest comes first.
 */
final class DeliveryRates {
    private DeliveryRates() {}

    static final String FCT = "FCT (Abuja)";
    static final List<String> STATES = List.of("Abia", "Adamawa", "Akwa Ibom", "Anambra", "Bauchi", "Bayelsa", "Benue",
            "Borno", "Cross River", "Delta", "Ebonyi", "Edo", "Ekiti", "Enugu", FCT, "Gombe", "Imo", "Jigawa", "Kaduna",
            "Kano", "Katsina", "Kebbi", "Kogi", "Kwara", "Lagos", "Nasarawa", "Niger", "Ogun", "Ondo", "Osun", "Oyo",
            "Plateau", "Rivers", "Sokoto", "Taraba", "Yobe", "Zamfara");

    /** The state named last in an address ("..., Ojo, Lagos State" is Lagos; Abuja or FCT is FCT), else "". */
    static String stateOf(String address) {
        if (address == null || address.isBlank()) return "";
        String best = "";
        int at = -1;
        for (String s : STATES) {
            List<String> names = s.equals(FCT) ? List.of("FCT", "Abuja", "Federal Capital Territory") : List.of(s);
            for (String n : names) {
                Matcher m = Pattern.compile("\\b" + Pattern.quote(n) + "\\b", Pattern.CASE_INSENSITIVE).matcher(address);
                while (m.find()) if (m.start() > at) { at = m.start(); best = s; }
            }
        }
        return best;
    }

    /** "Lagos" and "lagos state" are the same state; FCT, Abuja and "FCT (Abuja)" too. */
    static boolean sameState(String a, String b) {
        String x = norm(a), y = norm(b);
        return !x.isEmpty() && x.equals(y);
    }

    private static String norm(String s) {
        if (s == null) return "";
        String t = s.trim().toLowerCase(Locale.ROOT).replace(" state", "");
        if (t.startsWith("fct") || t.contains("abuja")) return "fct";
        return t;
    }

    /** The rate's status: whether it is used today, and what is missing. */
    static String status(Map<String, Object> r, LocalDate today) {
        boolean perLoad = str(r, "pricing").startsWith("Per load");
        LocalDate from = date(r, "valid_from"), until = date(r, "valid_until");
        if ("No".equalsIgnoreCase(str(r, "active"))) return "Not in use";
        if (!has(r, "from_state") || !has(r, "to_state")) return "Choose the from and to states";
        if (!has(r, "pricing")) return "Choose how they charge";
        if (perLoad ? num(r, "price_per_load") <= 0 : num(r, "rate_per_kg") <= 0) return perLoad ? "Enter the price per load" : "Enter the price per kg";
        if (until != null && until.isBefore(today)) return "Expired: enter the new rate";
        if (from != null && from.isAfter(today)) return "Starts " + from;
        return "In use";
    }

    record Option(String carrier, double price, String how, String rateNo) {}

    /** Every rate in use on this route, priced for this weight, cheapest first. */
    static List<Option> quote(List<Map<String, Object>> rates, String from, String to, double kg, LocalDate today) {
        List<Option> out = new ArrayList<>();
        if (from.isEmpty() || to.isEmpty()) return out;
        for (Map<String, Object> r : rates) {
            if (!"In use".equals(status(r, today))) continue;
            if (!sameState(str(r, "from_state"), from) || !sameState(str(r, "to_state"), to)) continue;
            String carrier = str(r, "carrier").isEmpty() ? "Carrier" : str(r, "carrier");
            if (str(r, "pricing").startsWith("Per load")) {
                double cap = num(r, "max_load_kg");
                long loads = cap > 0 && kg > cap ? (long) Math.ceil(kg / cap) : 1;
                double p = loads * num(r, "price_per_load");
                out.add(new Option(carrier, p, String.format(Locale.ROOT, "%d load%s x ₦%,.0f%s", loads, loads == 1 ? "" : "s",
                        num(r, "price_per_load"), cap > 0 ? String.format(Locale.ROOT, " (up to %,.0f kg each)", cap) : ""), str(r, "rate_no")));
            } else {
                if (kg <= 0) continue; // per kg needs the weight
                double byKg = kg * num(r, "rate_per_kg"), min = num(r, "minimum_charge");
                double p = Math.max(byKg, min);
                out.add(new Option(carrier, p, byKg >= min
                        ? String.format(Locale.ROOT, "%,.1f kg x ₦%,.0f/kg", kg, num(r, "rate_per_kg"))
                        : String.format(Locale.ROOT, "minimum charge (%,.1f kg x ₦%,.0f/kg = ₦%,.0f)", kg, num(r, "rate_per_kg"), byKg), str(r, "rate_no")));
            }
        }
        out.sort(Comparator.comparingDouble(Option::price));
        return out;
    }

    static String describe(List<Option> options) {
        StringBuilder b = new StringBuilder();
        for (Option o : options) {
            if (b.length() > 0) b.append(" · ");
            b.append(String.format(Locale.ROOT, "%s ₦%,.0f (%s)", o.carrier(), o.price(), o.how()));
        }
        return b.toString();
    }
}
