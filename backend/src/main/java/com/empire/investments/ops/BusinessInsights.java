package com.empire.investments.ops;

import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.*;

import static com.empire.investments.ops.OpsCalculator.*;
import static com.empire.investments.ops.OpsReports.*;

/**
 * Business insights (Company performance, below the accounts): what is selling, what earns the most, where money is
 * late, which costs have moved, and plain advice from fixed rules. Switches in Settings:
 * insightsOn (the dashboard), insightsSolar / insightsAuto (which business is included),
 * insightsMarketOn (the monthly market figures: inflation, naira to dollar, petrol and diesel) and
 * insightsProjectionsOn (the next three months, once there is enough history).
 */
final class BusinessInsights {

    private BusinessInsights() {}

    static boolean on(OpsReports.Ctx c, String key) {
        String v = c.settings.path(key).asText("Yes").trim();
        return !"no".equalsIgnoreCase(v);
    }

    /** A month's figures, for the trend. */
    private static final class Month {
        int leads, quotes, accepted, sales, carSales;
        double value, profit, carValue, carProfit;
    }

    private record Advice(int rank, String priority, String area, String text) {}

    static Map<String, Object> build(OpsReports.Ctx c, List<Map<String, Object>> receivables, List<Map<String, Object>> profitBySale) {
        boolean solar = on(c, "insightsSolar"), auto = on(c, "insightsAuto");
        Map<String, Object> r = report("Business insights",
                "Worked out from the app's own records: leads, quotations, sales, purchase orders, stock and payments"
                        + (solar && auto ? ", for solar and automobile" : solar ? ", for solar only" : auto ? ", for automobile only" : "")
                        + ". Amounts are excl. VAT. Advice follows fixed rules, so check it against what you know. Switch parts on or off under Settings.");
        if (!on(c, "insightsOn")) {
            blocks(r).add(kv("Switched off", "Business insights are switched off in Settings", "Off", "text"));
            return r;
        }
        if (!solar && !auto) {
            blocks(r).add(kv("Nothing to show", "Both businesses are switched off in Settings", "Off", "text"));
            return r;
        }
        double markup = c.set("markup", 0.2);
        YearMonth now = YearMonth.from(c.today);
        List<YearMonth> months = new ArrayList<>();
        for (int i = 11; i >= 0; i--) months.add(now.minusMonths(i));
        Map<YearMonth, Month> byMonth = new LinkedHashMap<>();
        months.forEach(m -> byMonth.put(m, new Month()));
        List<Advice> advice = new ArrayList<>();

        // ---- profit per sale: from stock issued; estimated from the markup while no stock has been issued yet
        Map<String, Double> gpBySale = new HashMap<>();
        Set<String> estimated = new HashSet<>();
        for (Map<String, Object> p : profitBySale) {
            String id = str(p, "sale_id").toLowerCase(Locale.ROOT);
            double sales = num(p, "sales");
            if (num(p, "equipment") + num(p, "accessories") == 0) {
                gpBySale.put(id, sales - sales / (1 + markup) - num(p, "referral"));
                estimated.add(id);
            } else gpBySale.put(id, num(p, "gross_profit"));
        }

        // ---- solar: leads, quotes, sales
        Map<String, double[]> byPackage = new LinkedHashMap<>(); // n, value, profit
        Map<String, int[]> bySource = new LinkedHashMap<>();     // leads, converted
        LocalDate firstSale = null;
        if (solar) {
            for (Map<String, Object> l : c.rows("Leads")) {
                LocalDate d = date(l, "date_received");
                Month m = d == null ? null : byMonth.get(YearMonth.from(d));
                if (m == null) continue;
                m.leads++;
                String src = has(l, "source") ? str(l, "source") : "Not recorded";
                int[] s = bySource.computeIfAbsent(src, k -> new int[2]);
                s[0]++;
                if ("Converted".equalsIgnoreCase(str(l, "status")) || has(l, "converted_sale_id")) s[1]++;
            }
            for (Map<String, Object> q : c.rows("Quotations")) {
                LocalDate d = date(q, "quote_date");
                Month m = d == null ? null : byMonth.get(YearMonth.from(d));
                if (m == null) continue;
                m.quotes++;
                if ("Accepted".equalsIgnoreCase(str(q, "status")) || has(q, "sale_id_when_accepted")) m.accepted++;
            }
            for (Map<String, Object> s : c.rows("Sales")) {
                if (!has(s, "sale_id") || "Cancelled".equalsIgnoreCase(str(s, "status"))) continue;
                LocalDate d = date(s, "sale_date");
                if (d == null) continue;
                if (firstSale == null || d.isBefore(firstSale)) firstSale = d;
                Month m = byMonth.get(YearMonth.from(d));
                if (m == null) continue;
                double v = num(s, "net_price_excl_vat"), gp = gpBySale.getOrDefault(str(s, "sale_id").toLowerCase(Locale.ROOT), 0d);
                m.sales++; m.value += v; m.profit += gp;
                String pkg = has(s, "package") ? str(s, "package") : "Custom";
                double[] p = byPackage.computeIfAbsent(pkg, k -> new double[3]);
                p[0]++; p[1] += v; p[2] += gp;
            }
        }
        // ---- automobile: car sales
        if (auto) {
            for (Map<String, Object> s : c.rows("Auto_Sales")) {
                if (!has(s, "car_id")) continue;
                LocalDate d = date(s, "sale_date");
                if (d == null) continue;
                if (firstSale == null || d.isBefore(firstSale)) firstSale = d;
                Month m = byMonth.get(YearMonth.from(d));
                if (m == null || !AutoCalculator.profitFinal(s)) continue;
                m.carSales++;
                m.carValue += has(s, "net_sale_excl_vat") ? num(s, "net_sale_excl_vat") : num(s, "sale_price");
                m.carProfit += num(s, "gross_profit");
            }
        }

        // ---- last 3 months against the 3 before
        Month cur = sum(byMonth, months.subList(9, 12)), prev = sum(byMonth, months.subList(6, 9));
        double curValue = cur.value + cur.carValue, prevValue = prev.value + prev.carValue;
        double growth = prevValue > 0 ? curValue / prevValue - 1 : Double.NaN;
        List<Object> kvs = new ArrayList<>();
        if (solar) {
            Collections.addAll(kvs,
                    "Solar sales (last 3 months)", cur.sales + " (" + change(cur.sales, prev.sales) + ")", "text",
                    "Solar sales value", cur.value, "money",
                    "Change against the 3 months before", prev.value > 0 ? cur.value / prev.value - 1 : "", "percent",
                    "Average solar sale", cur.sales == 0 ? "" : cur.value / cur.sales, "money",
                    "Leads received", cur.leads + " (" + change(cur.leads, prev.leads) + ")", "text",
                    "Quotations accepted", cur.quotes == 0 ? "" : (double) cur.accepted / cur.quotes, "percent");
        }
        if (auto) {
            Collections.addAll(kvs,
                    "Cars sold (last 3 months)", cur.carSales + " (" + change(cur.carSales, prev.carSales) + ")", "text",
                    "Car sales value", cur.carValue, "money");
        }
        blocks(r).add(kv("Last 3 months against the 3 before", kvs.toArray()));

        // ---- monthly trend
        List<Map<String, Object>> trend = new ArrayList<>();
        for (YearMonth ym : months) {
            Month m = byMonth.get(ym);
            Map<String, Object> row = row("month", ym.getMonth().getDisplayName(java.time.format.TextStyle.SHORT, Locale.ENGLISH) + " " + ym.getYear());
            if (solar) {
                row.put("leads", m.leads); row.put("quotes", m.quotes); row.put("sales", m.sales);
                row.put("value", m.value); row.put("profit", m.profit);
            }
            if (auto) { row.put("car_sales", m.carSales); row.put("car_value", m.carValue); row.put("car_profit", m.carProfit); }
            trend.add(row);
        }
        List<Map<String, Object>> trendCols = new ArrayList<>(List.of(col("month", "Month", "text")));
        if (solar) trendCols.addAll(List.of(col("leads", "Leads", "number"), col("quotes", "Quotations", "number"),
                col("sales", "Solar sales", "number"), col("value", "Solar sales value", "money"), col("profit", "Solar gross profit", "money")));
        if (auto) trendCols.addAll(List.of(col("car_sales", "Cars sold", "number"), col("car_value", "Car sales value", "money"),
                col("car_profit", "Car gross profit", "money")));
        blocks(r).add(table("Monthly trend (last 12 months)", trendCols, trend, null));

        if (solar) {
            // ---- packages ranked by profit
            double allProfit = byPackage.values().stream().mapToDouble(p -> p[2]).sum();
            List<Map.Entry<String, double[]>> pk = new ArrayList<>(byPackage.entrySet());
            pk.sort((a, b) -> Double.compare(b.getValue()[2], a.getValue()[2]));
            List<Map<String, Object>> pkRows = new ArrayList<>();
            for (Map.Entry<String, double[]> e : pk) {
                double[] p = e.getValue();
                pkRows.add(row("package", e.getKey(), "sales", (int) p[0], "value", p[1], "profit", p[2],
                        "margin", p[1] == 0 ? "" : p[2] / p[1], "share", allProfit == 0 ? "" : p[2] / allProfit));
            }
            blocks(r).add(table("Solar packages ranked by profit (last 12 months)", List.of(col("package", "Package", "text"),
                    col("sales", "Sales", "number"), col("value", "Sales value", "money"), col("profit", "Gross profit", "money"),
                    col("margin", "Margin", "percent"), col("share", "Share of profit", "percent")), pkRows, null));
            if (!estimated.isEmpty())
                blocks(r).add(kv("", estimated.size() + " sale(s) have no stock issued yet: their profit is estimated from the markup", "", "note"));
            if (!pk.isEmpty() && allProfit > 0) {
                Map.Entry<String, double[]> top = pk.get(0);
                advice.add(new Advice(2, "Focus", "Sales", "Focus marketing on " + top.getKey() + ": it brought "
                        + pct(top.getValue()[2] / allProfit) + " of solar profit in the last 12 months."));
            }
            // sales below the minimum markup (the margin every package earns), from the day the rule started
            double minMargin = markup / (1 + markup);
            LocalDate ruleFrom = null;
            try { ruleFrom = LocalDate.parse(c.settings.path("minMarkupFrom").asText("")); } catch (Exception ignored) { }
            for (Map<String, Object> p : profitBySale) {
                LocalDate sd = date(p, "sale_date");
                double sales = num(p, "sales");
                if (ruleFrom == null || sd == null || sd.isBefore(ruleFrom) || sales <= 0 || "Cancelled".equalsIgnoreCase(str(p, "status"))) continue;
                double gp = gpBySale.getOrDefault(str(p, "sale_id").toLowerCase(Locale.ROOT), 0d);
                if (gp / sales < minMargin - 0.005)
                    advice.add(new Advice(1, "Act", "Pricing", str(p, "sale_id") + " (" + str(p, "package") + ") earns " + pct(gp / sales)
                            + ", below the " + pct(minMargin) + " every package earns at the " + Math.round(markup * 100) + "% markup: check it was approved."));
            }

            // ---- lead sources
            List<Map<String, Object>> srcRows = new ArrayList<>();
            String bestSrc = null;
            double bestRate = -1;
            for (Map.Entry<String, int[]> e : bySource.entrySet()) {
                int[] s = e.getValue();
                double rate = s[0] == 0 ? 0 : (double) s[1] / s[0];
                srcRows.add(row("source", e.getKey(), "leads", s[0], "converted", s[1], "rate", s[0] == 0 ? "" : rate));
                if (s[0] >= 3 && rate > bestRate) { bestRate = rate; bestSrc = e.getKey(); }
            }
            srcRows.sort((a, b) -> Integer.compare((int) num(b, "leads"), (int) num(a, "leads")));
            if (!srcRows.isEmpty())
                blocks(r).add(table("Where leads come from (last 12 months)", List.of(col("source", "Source", "text"),
                        col("leads", "Leads", "number"), col("converted", "Became sales", "number"), col("rate", "Conversion", "percent")), srcRows, null));
            if (bestSrc != null && bestRate > 0)
                advice.add(new Advice(3, "Focus", "Marketing", bestSrc + " leads turn into sales most often (" + pct(bestRate)
                        + "): put more effort there."));
            long staleQuotes = c.rows("Quotations").stream().filter(q -> {
                LocalDate d = date(q, "quote_date");
                return d != null && "Sent".equalsIgnoreCase(str(q, "status")) && ChronoUnit.DAYS.between(d, c.today) > 14;
            }).count();
            if (staleQuotes > 0)
                advice.add(new Advice(2, "Act", "Sales", staleQuotes + " quotation" + (staleQuotes == 1 ? " was" : "s were")
                        + " sent more than 14 days ago with no answer: follow them up."));

            // ---- cost watch: latest purchase cost against the standard cost quotes are priced from
            Map<String, Map<String, Object>> items = new HashMap<>();
            for (Map<String, Object> it : c.rows("Items")) items.put(str(it, "item_code").toLowerCase(Locale.ROOT), it);
            Map<String, LocalDate> poDate = new HashMap<>();
            for (Map<String, Object> po : c.rows("Purchase_Orders")) poDate.put(str(po, "po_no").toLowerCase(Locale.ROOT), date(po, "po_date"));
            Map<String, Object[]> latest = new HashMap<>(); // code -> {date, cost}
            for (Map<String, Object> l : c.rows("PO_Lines")) {
                String code = str(l, "item_code").toLowerCase(Locale.ROOT);
                double cost = num(l, "unit_cost_used");
                LocalDate d = poDate.get(str(l, "po_no").toLowerCase(Locale.ROOT));
                if (code.isEmpty() || cost <= 0 || d == null) continue;
                Object[] was = latest.get(code);
                if (was == null || d.isAfter((LocalDate) was[0])) latest.put(code, new Object[]{d, cost});
            }
            List<Map<String, Object>> costRows = new ArrayList<>();
            for (Map.Entry<String, Object[]> e : latest.entrySet()) {
                Map<String, Object> it = items.get(e.getKey());
                if (it == null) continue;
                double std = num(it, "standard_unit_cost"), last = (double) e.getValue()[1];
                if (std <= 0) continue;
                double ch = last / std - 1;
                if (Math.abs(ch) < 0.05) continue;
                costRows.add(row("item", str(it, "item_code"), "description", str(it, "description"), "standard", std,
                        "latest", last, "po_date", e.getValue()[0].toString(), "change", ch));
                if (ch > 0)
                    advice.add(new Advice(1, "Act", "Pricing", str(it, "item_code") + " now costs " + pct(ch) + " more than the standard cost "
                            + "quotes are priced from (" + money(last) + " against " + money(std) + "): update it in Items."));
            }
            costRows.sort((a, b) -> Double.compare(Math.abs(num(b, "change")), Math.abs(num(a, "change"))));
            blocks(r).add(table("Cost watch: latest purchase cost against the standard cost (5% or more apart)",
                    List.of(col("item", "Item", "text"), col("description", "Description", "text"), col("standard", "Standard cost", "money"),
                            col("latest", "Latest purchase cost", "money"), col("po_date", "Purchase order date", "date"),
                            col("change", "Difference", "percent")), costRows, null));

            // ---- stock: slow units and items below their reorder level (serialised units)
            int slowDays = (int) c.set("insightsSlowStockDays", 90);
            Map<String, double[]> slow = new LinkedHashMap<>(); // units, value, oldest days
            Map<String, Integer> inStock = new HashMap<>();
            for (Map<String, Object> u : c.rows("Inventory")) {
                if (!"In stock".equalsIgnoreCase(str(u, "status"))) continue;
                String code = str(u, "item_code");
                inStock.merge(code.toLowerCase(Locale.ROOT), 1, Integer::sum);
                LocalDate d = date(u, "date_received");
                if (d == null) continue;
                long age = ChronoUnit.DAYS.between(d, c.today);
                if (age < slowDays) continue;
                double[] s = slow.computeIfAbsent(code, k -> new double[3]);
                s[0]++; s[1] += num(u, "unit_cost"); s[2] = Math.max(s[2], age);
            }
            List<Map<String, Object>> stockRows = new ArrayList<>();
            double slowValue = 0;
            for (Map.Entry<String, double[]> e : slow.entrySet()) {
                Map<String, Object> it = items.get(e.getKey().toLowerCase(Locale.ROOT));
                stockRows.add(row("item", e.getKey(), "description", it == null ? "" : str(it, "description"), "state", "Slow: " + (long) e.getValue()[2] + " days",
                        "units", (int) e.getValue()[0], "value", e.getValue()[1]));
                slowValue += e.getValue()[1];
            }
            int shortCount = 0;
            for (Map<String, Object> it : c.rows("Items")) {
                double level = num(it, "reorder_level_set_yours");
                if (level <= 0 || !"Yes".equalsIgnoreCase(str(it, "serialised")) || "No".equalsIgnoreCase(str(it, "active"))) continue;
                int have = inStock.getOrDefault(str(it, "item_code").toLowerCase(Locale.ROOT), 0);
                if (have >= level) continue;
                shortCount++;
                stockRows.add(row("item", str(it, "item_code"), "description", str(it, "description"),
                        "state", "Below reorder level (" + (int) level + ")", "units", have, "value", ""));
            }
            blocks(r).add(table("Stock to act on (serialised units in stock)", List.of(col("item", "Item", "text"),
                    col("description", "Description", "text"), col("state", "Why", "text"), col("units", "Units in stock", "number"),
                    col("value", "Value at cost", "money")), stockRows, null));
            if (!slow.isEmpty())
                advice.add(new Advice(2, "Act", "Stock", slow.values().stream().mapToInt(s -> (int) s[0]).sum() + " unit(s) worth " + money(slowValue)
                        + " have been in stock for " + slowDays + " days or more: bundle them into quotes or run an offer."));
            if (shortCount > 0)
                advice.add(new Advice(2, "Act", "Stock", shortCount + " item(s) are below their reorder level: raise a purchase order."));
        }

        // ---- money that is late
        List<Map<String, Object>> riskRows = new ArrayList<>();
        if (solar) {
            Map<String, double[]> riskByPkg = new LinkedHashMap<>(); // active, late, arrears
            int active = 0, late = 0;
            double arrears = 0;
            for (Map<String, Object> x : receivables) {
                String st = str(x, "status");
                if (!"Current".equals(st) && !"OVERDUE".equals(st)) continue;
                String pkg = has(x, "package") ? str(x, "package") : "Custom";
                double[] p = riskByPkg.computeIfAbsent(pkg, k -> new double[3]);
                p[0]++; active++;
                if ("OVERDUE".equals(st)) { p[1]++; p[2] += num(x, "arrears"); late++; arrears += num(x, "arrears"); }
            }
            for (Map.Entry<String, double[]> e : riskByPkg.entrySet()) {
                double[] p = e.getValue();
                riskRows.add(row("area", "Solar financed: " + e.getKey(), "accounts", (int) p[0], "late", (int) p[1],
                        "rate", p[0] == 0 ? "" : p[1] / p[0], "amount", p[2]));
            }
            int overdueInv = 0;
            double overdueAmt = 0;
            for (Map<String, Object> inv : c.rows("Invoices")) {
                LocalDate due = date(inv, "due_date");
                if (due != null && due.isBefore(c.today) && num(inv, "balance") > 0) { overdueInv++; overdueAmt += num(inv, "balance"); }
            }
            riskRows.add(row("area", "Solar invoices past their due date", "accounts", overdueInv, "late", overdueInv, "rate", "", "amount", overdueAmt));
            if (active > 0 && (double) late / active > 0.10)
                advice.add(new Advice(1, "Act", "Payments", late + " of " + active + " financed customers are behind (" + money(arrears)
                        + "): chase them this week, and check guarantors and deposits before approving new financed sales."));
            if (overdueInv > 0)
                advice.add(new Advice(2, "Act", "Payments", overdueInv + " invoice(s) are past due (" + money(overdueAmt) + "): send reminders."));
        }
        if (auto) {
            int fleetLate = 0, fleet = 0, loansLate = 0, loans = 0;
            double fleetAmt = 0, loanAmt = 0;
            for (Map<String, Object> f : c.rows("Auto_Fleet_Cars")) {
                if (!has(f, "fleet_car_id") || (has(f, "status") && !"Active".equalsIgnoreCase(str(f, "status")))) continue;
                fleet++;
                if (num(f, "overdue_amount") > 0) { fleetLate++; fleetAmt += num(f, "overdue_amount"); }
            }
            for (Map<String, Object> l : c.rows("Auto_Client_Loans")) {
                if (!has(l, "loan_no") || "Recovered".equalsIgnoreCase(str(l, "status"))) continue;
                loans++;
                if (num(l, "arrears") > 0) { loansLate++; loanAmt += num(l, "arrears"); }
            }
            riskRows.add(row("area", "Fleet operators (monthly payments)", "accounts", fleet, "late", fleetLate,
                    "rate", fleet == 0 ? "" : (double) fleetLate / fleet, "amount", fleetAmt));
            riskRows.add(row("area", "Payments made for fleet clients", "accounts", loans, "late", loansLate,
                    "rate", loans == 0 ? "" : (double) loansLate / loans, "amount", loanAmt));
        }
        blocks(r).add(table("Money that is late", List.of(col("area", "Where", "text"), col("accounts", "Accounts", "number"),
                col("late", "Behind", "number"), col("rate", "Share behind", "percent"), col("amount", "Amount behind", "money")), riskRows, null));

        // ---- automobile: fleet payback, kilometres, depreciation, what waiting costs, what to buy, operators
        if (auto) for (AutoInsights.Advice a : AutoInsights.build(c, blocks(r))) advice.add(new Advice(a.rank(), a.priority(), a.area(), a.text()));

        // ---- stage 2: the market
        if (on(c, "insightsMarketOn")) market(c, r, advice, growth, receivables, solar, auto);
        if (on(c, "powerWatchOn")) powerWatch(c, r, advice);
        if (solar && on(c, "competitivenessOn"))
            for (PricingAdvisor.Tip t : PricingAdvisor.build(c, r, growth)) advice.add(new Advice(t.rank(), t.priority(), t.area(), t.text()));
        // ---- stage 3: the next three months
        if (on(c, "insightsProjectionsOn")) projections(c, r, byMonth, months, firstSale, receivables, solar, auto);

        // ---- advice, most urgent first
        advice.sort(Comparator.comparingInt(Advice::rank));
        List<Map<String, Object>> adv = new ArrayList<>();
        for (Advice a : advice) adv.add(row("priority", a.priority(), "area", a.area(), "advice", a.text()));
        if (adv.isEmpty()) adv.add(row("priority", "Info", "area", "", "advice", "Nothing needs attention from these rules right now."));
        blocks(r).add(0, table("Advice", List.of(col("priority", "Priority", "status"), col("area", "Area", "text"),
                col("advice", "What to do", "longtext")), adv, null));
        return r;
    }

    // ------------------------------------------------------------------ market (stage 2)

    /** Package_BOM columns: quantity of each item in each standard package. */
    private static final Map<String, String> PACKAGES = new LinkedHashMap<>();
    static {
        PACKAGES.put("basic_lite", "Basic Lite"); PACKAGES.put("basic_plus", "Basic Plus"); PACKAGES.put("basic_max", "Basic Max");
        PACKAGES.put("starter_1_bed", "Starter (1 bed)"); PACKAGES.put("standard_2_bed", "Standard (2 bed)"); PACKAGES.put("premium_3_bed", "Premium (3 bed)");
        PACKAGES.put("heavy_4_bed", "Heavy (4 bed)"); PACKAGES.put("heavy_5_bed", "Heavy (5 bed)");
    }
    /** Item categories bought abroad, priced in dollars (the shut-off control switch is made by Empire). */
    private static final Set<String> IMPORTED = Set.of("panel", "inverter", "battery", "monitoring");

    /** The newest row with a value for k, and the newest one at least 3 months older (for the change). */
    private static Map<String, Object>[] latestAnd3m(List<Map<String, Object>> rows, String k) {
        Map<String, Object> last = null;
        for (Map<String, Object> x : rows) if (has(x, k)) last = x;
        Map<String, Object> before = null;
        if (last != null) {
            YearMonth lm = YearMonth.from(date(last, "month"));
            for (Map<String, Object> x : rows) if (has(x, k) && !YearMonth.from(date(x, "month")).isAfter(lm.minusMonths(3))) before = x;
        }
        @SuppressWarnings("unchecked") Map<String, Object>[] out = new Map[] {last, before};
        return out;
    }

    private static String monthName(Map<String, Object> x) {
        YearMonth m = YearMonth.from(date(x, "month"));
        return m.getMonth().getDisplayName(java.time.format.TextStyle.FULL, Locale.ENGLISH) + " " + m.getYear();
    }

    private static void market(OpsReports.Ctx c, Map<String, Object> r, List<Advice> advice, double salesGrowth,
                               List<Map<String, Object>> receivables, boolean solar, boolean auto) {
        List<Map<String, Object>> rows = new ArrayList<>(c.rows("Market_Indicators"));
        rows.removeIf(x -> date(x, "month") == null);
        rows.sort(Comparator.comparing(x -> date(x, "month")));
        if (rows.isEmpty()) {
            blocks(r).add(kv("Market", "No market figures yet: the naira rate is filled in each morning from the CBN; add inflation "
                    + "and petrol and diesel prices each month in the Market figures tab", "", "note"));
            return;
        }
        Map<String, Object>[] usd = latestAnd3m(rows, "usd_rate"), inf = latestAnd3m(rows, "inflation_pct"),
                pet = latestAnd3m(rows, "petrol_price"), die = latestAnd3m(rows, "diesel_price");
        double usdCh = ch(usd[1], usd[0], "usd_rate"), petrolCh = ch(pet[1], pet[0], "petrol_price"), dieselCh = ch(die[1], die[0], "diesel_price");
        double rate = usd[0] == null ? 0 : num(usd[0], "usd_rate");
        double infl = inf[0] == null ? 0 : num(inf[0], "inflation_pct");
        double petrol = pet[0] == null ? 0 : num(pet[0], "petrol_price"), diesel = die[0] == null ? 0 : num(die[0], "diesel_price");
        double quarterInfl = infl > 0 ? Math.pow(1 + infl, 0.25) - 1 : Double.NaN;
        String rateWhen = usd[0] == null ? "" : has(usd[0], "rate_date") ? " on " + str(usd[0], "rate_date") : " (" + monthName(usd[0]) + ")";
        blocks(r).add(kv("Market today",
                "Naira to $1" + rateWhen, rate > 0 ? rate : "", "number",
                "Rate source", usd[0] == null ? "" : has(usd[0], "rate_source") ? str(usd[0], "rate_source") : "Typed in", "text",
                "Naira against the dollar, 3 months", Double.isNaN(usdCh) ? "" : -usdCh, "percent",
                "Inflation (year on year" + (inf[0] == null ? "" : ", " + monthName(inf[0])) + ")", inf[0] == null ? "" : infl, "percent",
                "Petrol (₦/litre" + (pet[0] == null ? "" : ", " + monthName(pet[0])) + ")", pet[0] == null ? "" : petrol, "money",
                "Petrol price change, 3 months", Double.isNaN(petrolCh) ? "" : petrolCh, "percent",
                "Diesel (₦/litre" + (die[0] == null ? "" : ", " + monthName(die[0])) + ")", die[0] == null ? "" : diesel, "money",
                "Diesel price change, 3 months", Double.isNaN(dieselCh) ? "" : dieselCh, "percent",
                "Sales growth after inflation, last 3 months", Double.isNaN(salesGrowth) || Double.isNaN(quarterInfl) ? "" : (1 + salesGrowth) / (1 + quarterInfl) - 1, "percent"));

        // ---- what it means for us, in naira
        List<Map<String, Object>> impact = new ArrayList<>();
        double markup = c.set("markup", 0.2);
        double costsAt = c.set("costsAtUsdRate", 0);
        double fxMove = costsAt > 0 && rate > 0 ? rate / costsAt - 1 : usdCh;   // since costs were priced, else over 3 months
        String fxSince = costsAt > 0 && rate > 0 ? "since standard costs were priced at ₦" + String.format(Locale.ENGLISH, "%,.0f", costsAt) + "/$" : "over 3 months";
        double hours = c.set("genHoursPerDay", 8), petrolLph = c.set("genPetrolLitresPerHour", 1.0), dieselLph = c.set("genDieselLitresPerHour", 2.5);
        double petrolMonth = petrol * petrolLph * hours * 30.4, dieselMonth = diesel * dieselLph * hours * 30.4;

        if (solar) {
            Map<String, String> cat = new HashMap<>();
            for (Map<String, Object> it : c.rows("Items")) cat.put(str(it, "item_code").toLowerCase(Locale.ROOT), str(it, "category").toLowerCase(Locale.ROOT));
            List<Map<String, Object>> pk = new ArrayList<>();
            double stdImported = 0, stdPrice = 0;
            for (Map.Entry<String, String> p : PACKAGES.entrySet()) {
                double cost = 0, imported = 0;
                for (Map<String, Object> b : c.rows("Package_BOM")) {
                    double q = num(b, p.getKey());
                    if (q <= 0) continue;
                    double line = q * num(b, "unit_cost");
                    cost += line;
                    String k = cat.getOrDefault(str(b, "item_code").toLowerCase(Locale.ROOT), str(b, "category").toLowerCase(Locale.ROOT));
                    if (IMPORTED.contains(k)) imported += line;
                }
                if (cost <= 0) continue;
                double price = cost * (1 + markup);
                double extra = Double.isNaN(fxMove) ? Double.NaN : imported * fxMove;
                pk.add(row("package", p.getValue(), "price", Math.round(price), "imported", Math.round(imported),
                        "extra", Double.isNaN(extra) ? "" : Math.round(extra), "new_price", Double.isNaN(extra) ? "" : Math.round((cost + extra) * (1 + markup)),
                        "pb_petrol", petrolMonth > 0 ? Math.round(price / petrolMonth * 10) / 10.0 : "",
                        "pb_diesel", dieselMonth > 0 ? Math.round(price / dieselMonth * 10) / 10.0 : ""));
                if (p.getKey().equals("standard_2_bed")) { stdImported = imported; stdPrice = price; }
            }
            if (!pk.isEmpty()) blocks(r).add(noted(table("Packages against the market", List.of(col("package", "Package", "text"),
                    col("price", "Price (cost + " + Math.round(markup * 100) + "%)", "money"), col("imported", "Imported parts (cost)", "money"),
                    col("extra", "Extra cost at today's rate (" + fxSince + ")", "money"), col("new_price", "Price to keep the margin", "money"),
                    col("pb_petrol", "Pays back vs a petrol generator (months)", "number"),
                    col("pb_diesel", "Pays back vs a diesel generator (months)", "number")), pk, null),
                    "A generator running " + fmt(hours) + " hours a day: petrol " + fmt(petrolLph) + " litre/hour, diesel " + fmt(dieselLph)
                            + " litres/hour (Settings). Imported parts: panels, inverters, batteries and monitoring."));

            if (!Double.isNaN(fxMove) && Math.abs(fxMove) >= 0.02) {
                boolean weaker = fxMove > 0;
                impact.add(row("area", "Equipment costs", "change", "Naira " + (weaker ? "down " : "up ") + pct(Math.abs(fxMove)) + " " + fxSince,
                        "impact", (stdImported > 0 ? "Standard (2 bed) has " + money(stdImported) + " of imported parts: " + (weaker ? "about " + money(stdImported * fxMove) + " more"
                                : "about " + money(-stdImported * fxMove) + " less") + " to restock it. "
                                : "Imported panels, inverters and batteries cost " + (weaker ? "more" : "less") + " to restock. ") + "Stock already on the shelf is worth "
                                + (weaker ? "more" : "less") + " to replace.",
                        "action", weaker ? "Ask suppliers for new prices, update standard costs in Items and re-price quotes older than 2 weeks before customers accept them."
                                : "Ask suppliers for lower prices before the next purchase order; competitors may cut prices, so check yours."));
                if (weaker && fxMove >= 0.05)
                    advice.add(new Advice(1, "Act", "Market", "The naira fell " + pct(fxMove) + " against the dollar " + fxSince
                            + (stdImported > 0 ? ": Standard (2 bed) costs about " + money(stdImported * fxMove) + " more to restock"
                            : ": imported panels, inverters and batteries will cost more") + ". Update standard costs and prices before quoting."));
            }
            if (petrolMonth > 0 && stdPrice > 0) {
                double months = stdPrice / petrolMonth;
                impact.add(row("area", "Customers' generator costs", "change", "Petrol " + money(petrol) + "/litre" + (Double.isNaN(petrolCh) ? "" : " (" + (petrolCh >= 0 ? "+" : "") + pct(petrolCh) + " in 3 months)"),
                        "impact", "A household running a petrol generator " + fmt(hours) + " hours a day spends about " + money(petrolMonth) + " a month ("
                                + money(petrolMonth * 12) + " a year). Standard (2 bed) pays for itself in about " + fmt(Math.round(months * 10) / 10.0) + " months"
                                + (dieselMonth > 0 ? "; a business on diesel spends " + money(dieselMonth) + " a month" : "") + ".",
                        "action", "Put these figures in sales conversations, fliers and quotes" + (!Double.isNaN(petrolCh) && petrolCh >= 0.10 ? ", and follow up open quotes and old leads now while fuel is up" : "") + "."));
            }
            double fuel = Double.isNaN(petrolCh) ? dieselCh : Double.isNaN(dieselCh) ? petrolCh : Math.max(petrolCh, dieselCh);
            if (!Double.isNaN(fuel) && fuel >= 0.10)
                advice.add(new Advice(2, "Focus", "Market", "Fuel is up " + pct(fuel) + " in 3 months"
                        + (petrolMonth > 0 ? ": a petrol generator now costs a household about " + money(petrolMonth) + " a month" : "")
                        + ". Push solar: increase marketing and follow up old leads and open quotes."));

            double toCome = 0;
            for (Map<String, Object> x : receivables) {
                String st = str(x, "status");
                if (!"Current".equals(st) && !"OVERDUE".equals(st)) continue;
                toCome += Math.max(0, num(x, "term") - num(x, "instalments_paid")) * num(x, "monthly_instalment");
            }
            if (infl > 0 && toCome > 0) {
                impact.add(row("area", "Financed sales", "change", "Inflation " + pct(infl) + " a year",
                        "impact", money(toCome) + " of instalments is still to come in at fixed amounts: at this inflation it buys about "
                                + money(toCome * infl) + " less in a year's time.",
                        "action", "Keep financed terms short, collect on time, and price new finance agreements to cover inflation."));
                if (infl >= 0.15 && toCome >= 1_000_000)
                    advice.add(new Advice(3, "Watch", "Market", "Inflation is " + pct(infl) + ": the " + money(toCome) + " still due on financed sales loses about "
                            + money(toCome * infl) + " of value in a year. Price new finance to cover it."));
            }
        }
        if (auto && rate > 0) {
            double more = 0;
            int cars = 0;
            for (Map<String, Object> v : c.rows("Auto_Vehicles")) {
                String st = str(v, "status");
                if ("Sold".equalsIgnoreCase(st) || "Fleet".equalsIgnoreCase(st) || !has(v, "rate_usd") || !has(v, "total_overseas_usd")) continue;
                more += num(v, "total_overseas_usd") * (rate - num(v, "rate_usd"));
                cars++;
            }
            if (cars > 0 && Math.abs(more) >= 100_000)
                impact.add(row("area", "Cars in stock", "change", "Naira to $1 now " + String.format(Locale.ENGLISH, "%,.0f", rate),
                        "impact", cars + " car" + (cars > 1 ? "s" : "") + " in stock would cost " + money(Math.abs(more)) + (more > 0 ? " more" : " less")
                                + " to bring in at today's rate than when bought.",
                        "action", more > 0 ? "Price stock cars at what they would cost to replace, not what they cost." : "Sell older stock before cheaper imports arrive; watch the margin."));
            double fuel = Double.isNaN(petrolCh) ? dieselCh : petrolCh;
            int fleet = 0;
            for (Map<String, Object> f : c.rows("Auto_Fleet_Cars")) if (has(f, "fleet_car_id") && (!has(f, "status") || "Active".equalsIgnoreCase(str(f, "status")))) fleet++;
            if (!Double.isNaN(fuel) && fuel >= 0.10 && fleet > 0)
                impact.add(row("area", "Fleet operators", "change", "Fuel up " + pct(fuel) + " in 3 months",
                        "impact", "Drivers of the " + fleet + " fleet car" + (fleet > 1 ? "s" : "") + " earn less after fuel: payments may come late.",
                        "action", "Check in with operators and follow up late payments early."));
        }
        if (!Double.isNaN(salesGrowth) && !Double.isNaN(quarterInfl) && (1 + salesGrowth) / (1 + quarterInfl) - 1 < 0) {
            impact.add(row("area", "Sales", "change", "Sales after inflation down on the 3 months before",
                    "impact", "Customers are buying less in real terms.", "action", "Check prices, margins and the lead pipeline; push financed packages."));
            advice.add(new Advice(2, "Watch", "Market", "After inflation, sales are down on the 3 months before: check prices, margins and the lead pipeline."));
        }
        if (!impact.isEmpty()) blocks(r).add(table("What the market means for us", List.of(col("area", "Area", "text"), col("change", "What changed", "text"),
                col("impact", "What it means for us", "longtext"), col("action", "What to do", "longtext")), impact, null));

        List<Map<String, Object>> tbl = new ArrayList<>();
        for (Map<String, Object> x : rows.subList(Math.max(0, rows.size() - 12), rows.size())) {
            YearMonth m = YearMonth.from(date(x, "month"));
            tbl.add(row("month", m.getMonth().getDisplayName(java.time.format.TextStyle.SHORT, Locale.ENGLISH) + " " + m.getYear(),
                    "inflation", has(x, "inflation_pct") ? num(x, "inflation_pct") : "", "usd", has(x, "usd_rate") ? num(x, "usd_rate") : "",
                    "petrol", has(x, "petrol_price") ? num(x, "petrol_price") : "", "diesel", has(x, "diesel_price") ? num(x, "diesel_price") : ""));
        }
        blocks(r).add(table("Market figures by month", List.of(col("month", "Month", "text"), col("inflation", "Inflation", "percent"),
                col("usd", "Naira to $1", "number"), col("petrol", "Petrol (₦/litre)", "money"), col("diesel", "Diesel (₦/litre)", "money")), tbl, null));
    }

    /** The solar and power sector watch: the last 30 days' headlines and what they mean for us. */
    private static void powerWatch(OpsReports.Ctx c, Map<String, Object> r, List<Advice> advice) {
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Map<String, Object> x : c.rows("Power_Sector_Watch")) {
            LocalDate d = date(x, "date");
            if (d == null || d.isBefore(c.today.minusDays(30)) || "Not relevant".equalsIgnoreCase(str(x, "status"))) continue;
            rows.add(x);
        }
        rows.sort(Comparator.comparing((Map<String, Object> x) -> date(x, "date")).reversed());
        List<Map<String, Object>> tbl = new ArrayList<>();
        Set<String> gridDays = new HashSet<>();
        int told = 0;
        for (Map<String, Object> x : rows) {
            String topic = str(x, "topic"), impact = str(x, "impact");
            if ("Grid failures".equals(topic)) gridDays.add(str(x, "date"));
            if (tbl.size() < 25) tbl.add(row("date", str(x, "date"), "topic", topic, "impact", impact, "headline", str(x, "headline"),
                    "advice", str(x, "advice"), "status", has(x, "status") ? str(x, "status") : "New"));
            boolean fresh = !has(x, "status") || "New".equalsIgnoreCase(str(x, "status"));
            if (fresh && told < 3 && !"Watch".equals(impact) && !"Grid failures".equals(topic)) {
                advice.add(new Advice("Risk".equals(impact) ? 1 : 2, "Risk".equals(impact) ? "Act" : "Focus", "Solar sector",
                        str(x, "headline") + " (" + str(x, "source") + "): " + str(x, "advice")));
                told++;
            }
        }
        int grid = gridDays.size();
        if (grid > 0)
            advice.add(new Advice(2, "Focus", "Solar sector", "Grid failures were in the news on " + (grid == 1 ? "1 day" : grid + " days") + " in the last 30 days: "
                    + "people are thinking about backup power. Post a 'stay powered with solar' message and follow up open quotes."));
        blocks(r).add(noted(table("Solar and power sector watch (last 30 days)", List.of(col("date", "Date", "date"), col("topic", "Topic", "text"),
                col("impact", "For us", "status"), col("headline", "Headline", "longtext"), col("advice", "What to do", "longtext"),
                col("status", "Status", "text")), tbl, null),
                "Headlines from news feeds each morning, kept when they touch solar, renewable energy, tariffs or the grid. Mark them in "
                        + "Business insights → Solar and power sector (Reviewed, Acting on it, Not relevant)."));
    }

    private static Map<String, Object> noted(Map<String, Object> table, String note) {
        table.put("note", note);
        return table;
    }

    private static String fmt(double v) { return v == Math.rint(v) ? String.valueOf((long) v) : String.valueOf(v); }

    // ------------------------------------------------------------------ projections (stage 3)

    private static void projections(OpsReports.Ctx c, Map<String, Object> r, Map<YearMonth, Month> byMonth, List<YearMonth> months,
                                    LocalDate firstSale, List<Map<String, Object>> receivables, boolean solar, boolean auto) {
        int need = (int) c.set("insightsMinMonths", 6);
        YearMonth now = YearMonth.from(c.today);
        int have = firstSale == null ? 0 : (int) ChronoUnit.MONTHS.between(YearMonth.from(firstSale), now);
        List<Map<String, Object>> rows = new ArrayList<>();
        if (have < need) {
            blocks(r).add(kv("Projections", "Sales projections start once there are " + need + " full months of sales (now " + have + ")", "", "note"));
        } else {
            // a straight-line trend through the full months (up to 12), with a range of one typical miss either side
            List<YearMonth> full = months.subList(0, months.size() - 1);
            int from = Math.max(0, full.size() - Math.min(have, 12));
            List<YearMonth> use = full.subList(from, full.size());
            double[] y = new double[use.size()];
            for (int i = 0; i < y.length; i++) { Month m = byMonth.get(use.get(i)); y[i] = (solar ? m.value : 0) + (auto ? m.carValue : 0); }
            double[] fit = line(y);
            double sd = 0;
            for (int i = 0; i < y.length; i++) sd += Math.pow(y[i] - (fit[0] + fit[1] * i), 2);
            sd = y.length > 2 ? Math.sqrt(sd / (y.length - 2)) : 0;
            for (int k = 0; k < 3; k++) {
                int x = y.length + k;
                double likely = Math.max(0, fit[0] + fit[1] * x);
                YearMonth m = now.plusMonths(k);
                rows.add(row("month", m.getMonth().getDisplayName(java.time.format.TextStyle.SHORT, Locale.ENGLISH) + " " + m.getYear(),
                        "low", Math.max(0, likely - sd), "likely", likely, "high", likely + sd));
            }
            blocks(r).add(table("Sales value, next 3 months (projection)", List.of(col("month", "Month", "text"),
                    col("low", "Low", "money"), col("likely", "Likely", "money"), col("high", "High", "money")), rows,
                    null));
            blocks(r).add(kv("", "Based on", use.size() + " full months of sales, as a straight-line trend. The range is one typical month's miss either side.", "note"));
        }
        // money due in, which does not need a sales history
        List<Map<String, Object>> due = new ArrayList<>();
        int active = 0, late = 0;
        for (Map<String, Object> x : receivables) {
            String st = str(x, "status");
            if ("Current".equals(st) || "OVERDUE".equals(st)) { active++; if ("OVERDUE".equals(st)) late++; }
        }
        double onTime = active == 0 ? 1 : 1 - (double) late / active;
        for (int k = 0; k < 3; k++) {
            YearMonth m = now.plusMonths(k);
            double sched = 0, fleet = 0;
            if (solar) for (Map<String, Object> x : receivables) {
                String st = str(x, "status");
                LocalDate first = date(x, "first_instalment_date");
                if ((!"Current".equals(st) && !"OVERDUE".equals(st)) || first == null) continue;
                int n = (int) ChronoUnit.MONTHS.between(YearMonth.from(first), m) + 1;
                if (n >= 1 && n <= (int) num(x, "term")) sched += num(x, "monthly_instalment");
            }
            if (auto) for (Map<String, Object> f : c.rows("Auto_Fleet_Cars"))
                if (has(f, "fleet_car_id") && (!has(f, "status") || "Active".equalsIgnoreCase(str(f, "status")))) fleet += num(f, "monthly_rate_from_vendor");
            due.add(row("month", m.getMonth().getDisplayName(java.time.format.TextStyle.SHORT, Locale.ENGLISH) + " " + m.getYear(),
                    "instalments", solar ? sched : "", "expected", solar ? sched * onTime : "", "fleet", auto ? fleet : ""));
        }
        List<Map<String, Object>> cols = new ArrayList<>(List.of(col("month", "Month", "text")));
        if (solar) cols.addAll(List.of(col("instalments", "Solar instalments due", "money"),
                col("expected", "Likely to be paid (at today's on-time rate " + Math.round(onTime * 100) + "%)", "money")));
        if (auto) cols.add(col("fleet", "Fleet operators' monthly payments", "money"));
        blocks(r).add(table("Money due in, next 3 months", cols, due, null));
    }

    /** Least-squares straight line through y at x = 0, 1, 2 ...: {intercept, slope}. */
    static double[] line(double[] y) {
        int n = y.length;
        if (n == 0) return new double[]{0, 0};
        if (n == 1) return new double[]{y[0], 0};
        double sx = 0, sy = 0, sxy = 0, sxx = 0;
        for (int i = 0; i < n; i++) { sx += i; sy += y[i]; sxy += i * y[i]; sxx += (double) i * i; }
        double slope = (n * sxy - sx * sy) / (n * sxx - sx * sx);
        return new double[]{(sy - slope * sx) / n, slope};
    }

    // ------------------------------------------------------------------ small helpers

    private static Month sum(Map<YearMonth, Month> byMonth, List<YearMonth> ms) {
        Month t = new Month();
        for (YearMonth ym : ms) {
            Month m = byMonth.get(ym);
            t.leads += m.leads; t.quotes += m.quotes; t.accepted += m.accepted; t.sales += m.sales; t.carSales += m.carSales;
            t.value += m.value; t.profit += m.profit; t.carValue += m.carValue; t.carProfit += m.carProfit;
        }
        return t;
    }

    private static String change(int now, int before) {
        if (before == 0) return now == 0 ? "no change" : "up from 0";
        long p = Math.round((now / (double) before - 1) * 100);
        return p == 0 ? "no change" : (p > 0 ? "up " : "down ") + Math.abs(p) + "%";
    }

    private static double ch(Map<String, Object> before, Map<String, Object> after, String k) {
        if (before == null || before == after || !has(before, k) || !has(after, k) || num(before, k) == 0) return Double.NaN;
        return num(after, k) / num(before, k) - 1;
    }

    private static String pct(double v) { return Math.round(v * 100) + "%"; }

    private static String money(double v) { return "₦" + String.format(Locale.ENGLISH, "%,.0f", v); }
}
