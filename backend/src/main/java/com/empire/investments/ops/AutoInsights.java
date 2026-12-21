package com.empire.investments.ops;

import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.*;

import static com.empire.investments.ops.OpsCalculator.*;
import static com.empire.investments.ops.OpsReports.*;

/**
 * The automobile part of Business insights, built around cars:
 * - Fleet cars: kilometres driven each month (Odometer log), payback (the car's value against what it earns, after the
 *   management fee and its own running costs), depreciation (reducing balance a year, plus wear for kilometres above
 *   normal use), book value today, and whether the car pays for itself before its contract ends.
 * - Cars for sale: days in stock, what each day in stock costs (value lost plus money tied up), and which makes,
 *   models and years sell fastest at the best margin.
 * - Fleet operators: how reliably each one pays.
 * Settings: autoDepreciationPct (a year), autoNormalKmPerMonth, autoExtraKmCost (₦ a km above normal),
 * autoSlowCarDays, autoMoneyCostPct (a year: what money tied up in a car costs).
 */
final class AutoInsights {

    private AutoInsights() {}

    record Advice(int rank, String priority, String area, String text) {}

    static List<Advice> build(OpsReports.Ctx c, List<Map<String, Object>> blocks) {
        List<Advice> advice = new ArrayList<>();
        double dep = c.set("autoDepreciationPct", 0.20), normalKm = c.set("autoNormalKmPerMonth", 3000),
                extraKm = c.set("autoExtraKmCost", 30), moneyCost = c.set("autoMoneyCostPct", 0.20);
        int slowDays = (int) c.set("autoSlowCarDays", 60);
        Map<String, Map<String, Object>> cars = new HashMap<>();
        for (Map<String, Object> v : c.rows("Auto_Vehicles")) cars.put(k(v, "car_id"), v);

        // ---- running costs per car (Expenses tab, linked to the car)
        Map<String, Double> carCosts = new HashMap<>();
        for (Map<String, Object> e : c.rows("Auto_Expenses"))
            if (has(e, "car_id_optional")) carCosts.merge(k(e, "car_id_optional"), num(e, "amount_excl_vat"), Double::sum);

        // ---- odometer: readings per fleet car, oldest first
        Map<String, List<Map<String, Object>>> odo = new HashMap<>();
        for (Map<String, Object> o : c.rows("Auto_Odometer"))
            if (has(o, "fleet_car_id") && date(o, "date") != null && has(o, "odometer_km")) odo.computeIfAbsent(k(o, "fleet_car_id"), x -> new ArrayList<>()).add(o);
        odo.values().forEach(l -> l.sort(Comparator.comparing(o -> date(o, "date"))));
        // tracker mileage (imported from the GPS tracker's monthly report): km driven per car per month
        Map<String, TreeMap<YearMonth, Double>> gps = new HashMap<>();
        for (Map<String, Object> o : c.rows("Auto_Odometer"))
            if (has(o, "fleet_car_id") && date(o, "date") != null && has(o, "km_driven_month"))
                gps.computeIfAbsent(k(o, "fleet_car_id"), x -> new TreeMap<>()).merge(YearMonth.from(date(o, "date")), num(o, "km_driven_month"), Double::sum);

        // ---- fleet cars: kilometres, depreciation, payback
        List<Map<String, Object>> fleetRows = new ArrayList<>(), kmRows = new ArrayList<>();
        int noValue = 0;
        for (Map<String, Object> f : c.rows("Auto_Fleet_Cars")) {
            if (!has(f, "fleet_car_id") || "Ended".equalsIgnoreCase(str(f, "status"))) continue;
            String id = str(f, "fleet_car_id");
            LocalDate start = date(f, "start_date"), end = date(f, "end_date");
            Map<String, Object> car = has(f, "car_id_optional") ? cars.get(k(f, "car_id_optional")) : null;
            double value = has(f, "car_value_optional") ? num(f, "car_value_optional") : car != null ? num(car, "total_landed_cost") : 0;
            LocalDate since = car != null && date(car, "arrival_date") != null ? date(car, "arrival_date") : start;
            boolean ours = AutoCalculator.companyCar(f);
            double rate = num(f, "monthly_rate_from_vendor"), fee = num(f, "mgmt_fee");
            double running = car == null ? 0 : carCosts.getOrDefault(k(car, "car_id"), 0d);
            long monthsRun = start == null ? 0 : Math.max(1, ChronoUnit.MONTHS.between(YearMonth.from(start), YearMonth.from(c.today)) + 1);
            double runningPerMonth = monthsRun == 0 ? 0 : running / monthsRun;
            // the owner's money each month: the operator's rate less Empire's fee (none when Empire owns the car) and running costs
            double netMonth = rate * (1 - fee) - runningPerMonth;
            double earned = num(f, "client_share_due") - running;

            // kilometres
            List<Map<String, Object>> rd = odo.getOrDefault(id.toLowerCase(Locale.ROOT), List.of());
            double startKm = has(f, "odometer_at_start") ? num(f, "odometer_at_start") : rd.isEmpty() ? Double.NaN : num(rd.get(0), "odometer_km");
            LocalDate startKmDate = has(f, "odometer_at_start") ? start : rd.isEmpty() ? null : date(rd.get(0), "date");
            double lastKm = rd.isEmpty() ? Double.NaN : num(rd.get(rd.size() - 1), "odometer_km");
            LocalDate lastKmDate = rd.isEmpty() ? null : date(rd.get(rd.size() - 1), "date");
            double kmMonth = Double.NaN, kmDriven = Double.NaN;
            if (!Double.isNaN(startKm) && !Double.isNaN(lastKm) && startKmDate != null && lastKmDate != null) {
                long days = ChronoUnit.DAYS.between(startKmDate, lastKmDate);
                kmDriven = Math.max(0, lastKm - startKm);
                if (days >= 20) kmMonth = kmDriven / days * 30.4;
            }
            // last month's kilometres, from the two latest readings
            double kmLast = Double.NaN;
            if (rd.size() >= 2) {
                Map<String, Object> a = rd.get(rd.size() - 2), b = rd.get(rd.size() - 1);
                long days = ChronoUnit.DAYS.between(date(a, "date"), date(b, "date"));
                if (days >= 20) kmLast = (num(b, "odometer_km") - num(a, "odometer_km")) / days * 30.4;
            }
            // the tracker's monthly mileage is exact: it wins over odometer readings for last month, and fills in the rest
            TreeMap<YearMonth, Double> tk = gps.getOrDefault(id.toLowerCase(Locale.ROOT), new TreeMap<>());
            double allowanceMonths = startKmDate == null || lastKmDate == null ? 0 : ChronoUnit.DAYS.between(startKmDate, lastKmDate) / 30.4;
            LocalDate gpsLast = null;
            if (!tk.isEmpty()) {
                YearMonth lastM = tk.lastKey();
                gpsLast = lastM.atEndOfMonth();
                kmLast = tk.get(lastM) / lastM.lengthOfMonth() * 30.4;
                if (Double.isNaN(kmDriven)) {
                    YearMonth from = start == null ? tk.firstKey() : YearMonth.from(start);
                    double sum = 0; int n = 0;
                    for (Map.Entry<YearMonth, Double> e : tk.tailMap(from, true).entrySet()) { sum += e.getValue(); n++; }
                    if (n > 0) { kmDriven = sum; kmMonth = sum / n; allowanceMonths = n; }
                }
            }
            // no dashboard reading yet: estimate the odometer from the start reading plus the tracker's km since then
            boolean estimated = false;
            if (Double.isNaN(lastKm) && has(f, "odometer_at_start")) {
                YearMonth from = start == null ? null : YearMonth.from(start);
                double kmSince = 0;
                for (Map.Entry<YearMonth, Double> e : tk.entrySet()) if (from == null || !e.getKey().isBefore(from)) kmSince += e.getValue();
                lastKm = num(f, "odometer_at_start") + kmSince;
                lastKmDate = gpsLast != null && (start == null || !gpsLast.isBefore(start)) ? gpsLast : start;
                estimated = true;
            }

            // depreciation: reducing balance for the time owned, and wear for kilometres above normal use
            double years = since == null ? 0 : ChronoUnit.DAYS.between(since, c.today) / 365.25;
            double timeLoss = value * (1 - Math.pow(1 - dep, Math.max(0, years)));
            double extra = Double.isNaN(kmDriven) || allowanceMonths <= 0 ? 0 : Math.max(0, kmDriven - normalKm * allowanceMonths) * extraKm;
            double book = Math.max(0, value - timeLoss - extra);
            // payback: months until what the car has earned for its owner reaches its value
            Object paybackMonths = "", paybackDate = "", byEnd = "";
            if (value <= 0) noValue++;
            else if (netMonth > 0) {
                double left = Math.max(0, value - earned);
                double months = left / netMonth;
                paybackMonths = Math.round(months * 10) / 10.0;
                LocalDate pd = c.today.plusDays(Math.round(months * 30.4));
                paybackDate = pd.toString();
                if (end != null) {
                    byEnd = pd.isAfter(end) ? "No: " + Math.round(ChronoUnit.DAYS.between(end, pd) / 30.4) + " months short" : "Yes";
                    if (pd.isAfter(end))
                        advice.add(new Advice(1, "Act", "Fleet", id + " (" + str(f, "vehicle_year_make_model") + ") pays back only by " + pd
                                + ", after its contract ends on " + end + ": raise the monthly rate or extend the contract."));
                }
            }
            double yield = value > 0 ? netMonth * 12 / value : Double.NaN;
            fleetRows.add(row("car", id, "vehicle", str(f, "vehicle_year_make_model") + (has(f, "plate_number") ? " (" + str(f, "plate_number") + ")" : ""),
                    "owner", ours ? "Empire" : str(f, "client_car_owner"), "value", value > 0 ? value : "",
                    "net_month", netMonth, "yield", Double.isNaN(yield) ? "" : yield, "earned", earned,
                    "payback", value > 0 ? Math.min(1, Math.max(0, earned / value)) : "", "months_left", paybackMonths, "payback_date", paybackDate,
                    "by_end", byEnd, "depreciation", value > 0 ? timeLoss + extra : "", "book", value > 0 ? book : ""));
            kmRows.add(row("car", id, "vehicle", str(f, "vehicle_year_make_model"), "operator", str(f, "vendor_fleet_operator"),
                    "last_reading", Double.isNaN(lastKm) ? "" : Math.round(lastKm), "reading_date", lastKmDate == null ? "" : lastKmDate.toString(),
                    "how", estimated ? "Start reading + tracker km" : Double.isNaN(lastKm) ? "" : "Dashboard reading",
                    "driven", Double.isNaN(kmDriven) ? "" : kmDriven, "per_month", Double.isNaN(kmMonth) ? "" : Math.round(kmMonth),
                    "last_month", Double.isNaN(kmLast) ? "" : Math.round(kmLast),
                    "wear", extra > 0 ? extra : "", "per_km", !Double.isNaN(kmDriven) && kmDriven > 0 ? num(f, "collected_from_vendor") / kmDriven : ""));
            if (!Double.isNaN(kmLast) && kmLast > normalKm * 1.5)
                advice.add(new Advice(1, "Act", "Fleet", id + " was driven about " + String.format(Locale.ENGLISH, "%,d", Math.round(kmLast))
                        + " km last month, well above the normal " + String.format(Locale.ENGLISH, "%,d", Math.round(normalKm))
                        + ": book a service and consider a higher rate for heavy use."));
            LocalDate readOn = estimated ? null : lastKmDate;
            LocalDate seen = readOn == null ? gpsLast : gpsLast == null ? readOn : (gpsLast.isAfter(readOn) ? gpsLast : readOn);
            if (seen == null || ChronoUnit.DAYS.between(seen, c.today) > 35)
                advice.add(new Advice(3, "Watch", "Fleet", "No odometer reading or tracker mileage for " + id + " in the last 35 days: import the tracker's "
                        + "monthly mileage on the Odometer tab, or remind " + (has(f, "vendor_fleet_operator") ? str(f, "vendor_fleet_operator") : "the operator")
                        + " to enter the reading in their portal."));
        }
        blocks.add(table("Fleet cars: payback and depreciation", List.of(col("car", "Fleet car", "text"), col("vehicle", "Vehicle", "text"),
                col("owner", "Owner", "text"), col("value", "Car value", "money"), col("net_month", "Owner's net a month", "money"),
                col("yield", "Return a year", "percent"), col("earned", "Earned so far", "money"), col("payback", "Paid back", "percent"),
                col("months_left", "Months to payback", "number"), col("payback_date", "Payback date", "date"),
                col("by_end", "Before contract ends", "text"), col("depreciation", "Depreciation so far", "money"),
                col("book", "Book value today", "money")), fleetRows, null));
        blocks.add(kv("", "How these are worked out: owner's net = monthly rate less Empire's fee and the car's own running costs (Expenses tab). "
                + "Depreciation = " + Math.round(dep * 100) + "% a year (reducing balance) plus ₦" + Math.round(extraKm) + " a km above "
                + String.format(Locale.ENGLISH, "%,d", Math.round(normalKm)) + " km a month. Change these in Automobile Settings.", "", "note"));
        if (noValue > 0)
            advice.add(new Advice(3, "Watch", "Fleet", noValue + " fleet car(s) have no value: pick the car (Car ID) or type its value on the fleet car, "
                    + "so payback and depreciation can be worked out."));
        blocks.add(table("Fleet cars: kilometres driven", List.of(col("car", "Fleet car", "text"), col("vehicle", "Vehicle", "text"),
                col("operator", "Operator", "text"), col("last_reading", "Latest odometer (km)", "number"), col("reading_date", "Read on", "date"), col("how", "From", "text"),
                col("driven", "Km since start", "number"), col("per_month", "Km a month (average)", "number"),
                col("last_month", "Km last month", "number"), col("wear", "Extra wear (above normal km)", "money"),
                col("per_km", "Income per km", "money")), kmRows, null));

        // ---- cars for sale: days in stock and what waiting costs
        double fx = c.set("autoFxRate", 1395);
        List<Map<String, Object>> stockRows = new ArrayList<>();
        for (Map<String, Object> v : c.rows("Auto_Vehicles")) {
            String st = str(v, "status");
            if (!has(v, "car_id") || !(st.equalsIgnoreCase("In Stock") || st.equalsIgnoreCase("In Transit") || st.equalsIgnoreCase("Available"))) continue;
            LocalDate from = date(v, "purchase_date");
            long days = from == null ? 0 : ChronoUnit.DAYS.between(from, c.today);
            double cost = num(v, "total_landed_cost");
            double perDay = cost * (moneyCost + dep) / 365.25;
            double fxNow = num(v, "rate_usd") > 0 ? fx / num(v, "rate_usd") - 1 : Double.NaN;
            stockRows.add(row("car", str(v, "car_id"), "vehicle", AutoCalculator.carDescription(v), "status", st, "days", days,
                    "cost", cost, "per_day", perDay, "so_far", perDay * days, "fx", Double.isNaN(fxNow) ? "" : fxNow));
            if (days > slowDays && !"In Transit".equalsIgnoreCase(st))
                advice.add(new Advice(1, "Act", "Car sales", str(v, "car_id") + " has been in stock " + days + " days, costing about ₦"
                        + String.format(Locale.ENGLISH, "%,.0f", perDay) + " a day in value lost and money tied up: price it to sell or put it on the fleet."));
            if (!Double.isNaN(fxNow) && fxNow >= 0.05)
                advice.add(new Advice(2, "Focus", "Car sales", "The naira is " + Math.round(fxNow * 100) + "% weaker than when " + str(v, "car_id")
                        + " was bought: the next car like it will cost more, so price " + str(v, "car_id") + " on replacement cost, not on what it cost."));
        }
        blocks.add(table("Cars in stock or on the way: what waiting costs", List.of(col("car", "Car", "text"), col("vehicle", "Vehicle", "text"),
                col("status", "Status", "status"), col("days", "Days since bought", "number"), col("cost", "Landed cost", "money"),
                col("per_day", "Cost of waiting a day", "money"), col("so_far", "Waiting cost so far", "money"),
                col("fx", "Naira weaker since bought", "percent")), stockRows, null));

        // ---- what sells: make, model and year, by margin and days to sell
        Map<String, double[]> byModel = new LinkedHashMap<>(); // sold, value, profit, days
        List<String> pendingCars = new ArrayList<>(); // sold, but price or cost not final yet: left out until it is
        for (Map<String, Object> s : c.rows("Auto_Sales")) {
            Map<String, Object> v = cars.get(k(s, "car_id"));
            if (v == null) continue;
            if (!AutoCalculator.profitFinal(s)) { pendingCars.add(str(s, "car_id")); continue; }
            String key = str(v, "make") + " " + str(v, "model") + " " + ageBand(str(v, "year"));
            double[] m = byModel.computeIfAbsent(key.trim(), x -> new double[4]);
            m[0]++; m[1] += has(s, "net_sale_excl_vat") ? num(s, "net_sale_excl_vat") : num(s, "sale_price"); m[2] += num(s, "gross_profit");
            LocalDate b = date(v, "purchase_date"), sd = date(s, "sale_date");
            // money is tied up for at least a month, however fast a car sells (and dates the wrong way round count as that)
            m[3] += b == null || sd == null ? 30 : Math.max(30, ChronoUnit.DAYS.between(b, sd));
        }
        List<Map<String, Object>> modelRows = new ArrayList<>();
        String best = null;
        double bestScore = -1;
        for (Map.Entry<String, double[]> e : byModel.entrySet()) {
            double[] m = e.getValue();
            double margin = m[1] == 0 ? 0 : m[2] / m[1], days = m[0] == 0 ? 0 : m[3] / m[0];
            double perDay = m[0] == 0 ? 0 : m[2] / m[0] / Math.max(30, days);
            modelRows.add(row("model", e.getKey(), "sold", (int) m[0], "value", m[1], "profit", m[2], "margin", m[1] == 0 ? "" : margin,
                    "days", m[0] == 0 ? "" : Math.round(days), "per_day", perDay));
            if (perDay > bestScore) { bestScore = perDay; best = e.getKey(); }
        }
        modelRows.sort((a, b) -> Double.compare(num(b, "per_day"), num(a, "per_day")));
        blocks.add(table("Which cars to buy: profit for each day a car is held", List.of(col("model", "Make, model and age", "text"),
                col("sold", "Sold", "number"), col("value", "Sales", "money"), col("profit", "Gross profit", "money"),
                col("margin", "Margin", "percent"), col("days", "Days held (average, at least 30)", "number"),
                col("per_day", "Profit a day held", "money")), modelRows, null));
        if (!pendingCars.isEmpty())
            advice.add(new Advice(4, "Info", "Car sales", "Not counted in profit yet (sale price or final cost still to be entered): "
                    + String.join(", ", pendingCars) + ". They are added once the final figures are in."));
        if (best != null && bestScore > 0)
            advice.add(new Advice(2, "Focus", "Car sales", "Buy more " + best + ": it makes the most profit for each day the money is tied up (₦"
                    + String.format(Locale.ENGLISH, "%,.0f", bestScore) + " a day)."));

        // ---- fleet operators: how reliably they pay
        Map<String, double[]> ops = new LinkedHashMap<>(); // cars, expected, collected, overdue
        for (Map<String, Object> f : c.rows("Auto_Fleet_Cars")) {
            if (!has(f, "vendor_fleet_operator")) continue;
            double[] o = ops.computeIfAbsent(str(f, "vendor_fleet_operator"), x -> new double[4]);
            o[0]++; o[1] += num(f, "expected_from_vendor"); o[2] += num(f, "collected_from_vendor"); o[3] += num(f, "overdue_amount");
        }
        List<Map<String, Object>> opRows = new ArrayList<>();
        for (Map.Entry<String, double[]> e : ops.entrySet()) {
            double[] o = e.getValue();
            double paid = o[1] == 0 ? 1 : Math.min(1, o[2] / o[1]);
            opRows.add(row("operator", e.getKey(), "cars", (int) o[0], "expected", o[1], "collected", o[2], "paid", o[1] == 0 ? "" : paid, "overdue", o[3]));
            if (o[1] > 0 && paid < 0.9)
                advice.add(new Advice(1, "Act", "Fleet", e.getKey() + " has paid only " + Math.round(paid * 100) + "% of what is due: hold back new cars "
                        + "from them until they catch up."));
        }
        blocks.add(table("Fleet operators: how reliably they pay", List.of(col("operator", "Operator", "text"), col("cars", "Cars", "number"),
                col("expected", "Due so far", "money"), col("collected", "Paid", "money"), col("paid", "Paid on time", "percent"),
                col("overdue", "Overdue now", "money")), opRows, null));
        return advice;
    }

    /** "2007-2010" style bands, so cars of similar age are compared together. */
    static String ageBand(String year) {
        try {
            int y = Integer.parseInt(year.trim().substring(0, 4));
            int from = y - (y % 3);
            return from + "-" + (from + 2);
        } catch (Exception e) {
            return year;
        }
    }

    private static String k(Map<String, Object> m, String key) { return str(m, key).trim().toLowerCase(Locale.ROOT); }
}
