package com.empire.investments.ops;

import java.time.LocalDate;
import java.time.format.TextStyle;
import java.util.*;

import static com.empire.investments.ops.OpsCalculator.*;
import static com.empire.investments.ops.OpsReports.*;

/**
 * The Automobile business's calculated tabs (Dashboard, Profitability, VAT of the Empire Auto
 * workbook), worked out from the Auto_* tabs. Months run January to December of the reporting year.
 */
final class AutoReports {

    private AutoReports() {}

    static String mon(int year, int m) {
        return LocalDate.of(year, m, 1).getMonth().getDisplayName(TextStyle.SHORT, Locale.ENGLISH);
    }

    private static int monthIn(Map<String, Object> r, String key, int year) {
        LocalDate d = date(r, key);
        return d != null && d.getYear() == year ? d.getMonthValue() : 0;
    }

    // Profitability monthly columns (workbook Profitability B..M)
    static final int SOLD = 0, SALES = 1, COST = 2, GP = 3, FEES = 4, OVERHEADS = 5, INTEREST = 6, NET = 7,
            CASH_IN = 8, CASH_OUT = 9, FROM_VENDORS = 10, TO_CLIENTS = 11;

    /** [month 1..12][column]; index 0 holds the year total. */
    static double[][] monthly(Ctx c, int year) {
        double[][] m = new double[13][12];
        for (Map<String, Object> s : c.rows("Auto_Sales")) {
            if (!has(s, "car_id")) continue;
            int i = monthIn(s, "sale_date", year);
            if (i == 0 || !AutoCalculator.profitFinal(s)) continue;
            m[i][SOLD]++; m[i][SALES] += num(s, "net_sale_excl_vat"); m[i][COST] += num(s, "landed_cost");
        }
        for (Map<String, Object> p : c.rows("Auto_Vendor_Payments")) {
            int i = monthIn(p, "date_received", year);
            if (i > 0) { m[i][FEES] += num(p, "mgmt_fee"); m[i][FROM_VENDORS] += num(p, "amount_received"); }
        }
        for (Map<String, Object> e : c.rows("Auto_Expenses")) {
            int i = monthIn(e, "date", year);
            if (i > 0 && !has(e, "car_id_optional")) m[i][OVERHEADS] += num(e, "amount_excl_vat");
        }
        // overheads also carry the Automobile payroll (gross pay, by pay month) and payments to marketers
        for (Map<String, Object> p : c.rows("Auto_Payroll")) {
            int i = monthIn(p, "pay_month_any_date_in_month", year);
            if (i > 0) m[i][OVERHEADS] += num(p, "gross_pay");
        }
        for (Map<String, Object> p : c.rows("Auto_Marketer_Payments")) {
            int i = monthIn(p, "date_paid", year);
            if (i > 0) m[i][OVERHEADS] += num(p, "amount");
        }
        for (Map<String, Object> p : c.rows("Auto_Repayments")) {
            int i = monthIn(p, "payment_date", year);
            if (i > 0) m[i][INTEREST] += num(p, "interest_portion");
        }
        for (Map<String, Object> p : c.rows("Auto_Buyer_Payments")) {
            int i = monthIn(p, "payment_date", year);
            if (i > 0) m[i][CASH_IN] += num(p, "amount_received");
        }
        for (Map<String, Object> p : c.rows("Auto_Supplier_Payments")) {
            int i = monthIn(p, "payment_date", year);
            if (i > 0) m[i][CASH_OUT] += num(p, "amount");
        }
        for (Map<String, Object> p : c.rows("Auto_Client_Payments")) {
            int i = monthIn(p, "date_paid", year);
            if (i > 0) m[i][TO_CLIENTS] += num(p, "amount_paid_to_client");
        }
        for (int i = 1; i <= 12; i++) {
            m[i][GP] = m[i][SALES] - m[i][COST];
            m[i][NET] = m[i][GP] + m[i][FEES] - m[i][OVERHEADS] - m[i][INTEREST];
            for (int k = 0; k < 12; k++) m[0][k] += m[i][k];
        }
        return m;
    }

    // VAT monthly columns (workbook VAT B..H)
    static final int OUT_SALES = 0, OUT_FEES = 1, OUT = 2, IN_EXP = 3, IN_CARS = 4, IN = 5, VAT_NET = 6;

    static double[][] vat(Ctx c, int year) {
        double[][] m = new double[13][7];
        for (Map<String, Object> s : c.rows("Auto_Sales")) { int i = monthIn(s, "sale_date", year); if (i > 0) m[i][OUT_SALES] += num(s, "output_vat"); }
        for (Map<String, Object> p : c.rows("Auto_Vendor_Payments")) { int i = monthIn(p, "date_received", year); if (i > 0) m[i][OUT_FEES] += num(p, "vat_on_fee"); }
        for (Map<String, Object> e : c.rows("Auto_Expenses")) { int i = monthIn(e, "date", year); if (i > 0) m[i][IN_EXP] += num(e, "input_vat"); }
        for (Map<String, Object> v : c.rows("Auto_Vehicles")) { int i = monthIn(v, "arrival_date", year); if (i > 0) m[i][IN_CARS] += num(v, "recoverable_vat_in_costs_above"); }
        for (int i = 1; i <= 12; i++) {
            m[i][OUT] = m[i][OUT_SALES] + m[i][OUT_FEES];
            m[i][IN] = m[i][IN_EXP] + m[i][IN_CARS];
            m[i][VAT_NET] = m[i][OUT] - m[i][IN];
            for (int k = 0; k < 7; k++) m[0][k] += m[i][k];
        }
        return m;
    }

    private static double sum(Ctx c, String sheet, String key) {
        double t = 0;
        for (Map<String, Object> r : c.rows(sheet)) t += num(r, key);
        return t;
    }

    private static long count(Ctx c, String sheet, String key, String value) {
        return c.rows(sheet).stream().filter(r -> value == null ? has(r, key) : value.equalsIgnoreCase(str(r, key))).count();
    }

    private static long count(Ctx c, String sheet, java.util.function.Predicate<Map<String, Object>> test) {
        return c.rows(sheet).stream().filter(test).count();
    }

    /**
     * Payments due to clients (car owners). A client's share for a month is due on their payment due day (Clients tab;
     * blank = the car's vendor due day) in the following month, whether or not the vendor has paid: the monthly rate less
     * our management fee and any VAT on it. This month's instalments for payments made on their behalf (deducted from the
     * monthly share) are taken off, unless a payment for that month was already recorded (it carries its own deductions);
     * what was already paid, deducted or recovered for the month is taken off too. The last 12 months are looked at
     * (months are matched by name, as on Payments to clients). Each row opens a new payment, filled in.
     */
    static Map<String, Object> clientPaymentsDue(Ctx c) {
        AutoCalculator calc = new AutoCalculator(Map.of(), c.settings, c.today);
        double vat = calc.vat();
        Map<String, Map<String, Object>> clients = new HashMap<>();
        for (Map<String, Object> cl : c.rows("Auto_Clients")) if (has(cl, "client_name")) clients.put(str(cl, "client_name").toLowerCase(Locale.ROOT), cl);
        Map<String, Double> settled = new HashMap<>();
        Set<String> recorded = new HashSet<>();
        for (Map<String, Object> p : c.rows("Auto_Client_Payments")) {
            if (!has(p, "fleet_car_id") || !has(p, "for_month")) continue;
            String k = str(p, "fleet_car_id").toLowerCase(Locale.ROOT) + "|" + AutoCalculator.monthKey(str(p, "for_month"));
            settled.merge(k, num(p, "deductions") + num(p, "loan_repayment") + num(p, "amount_paid_to_client"), Double::sum);
            recorded.add(k);
        }
        // payments made on a client's behalf, recovered from the monthly share: what is left to recover on each
        Map<String, List<Map<String, Object>>> loansByCar = new HashMap<>();
        Map<String, Double> left = new HashMap<>();
        for (Map<String, Object> l : c.rows("Auto_Client_Loans")) {
            if (!has(l, "loan_no") || !has(l, "fleet_car_id") || !"Deducted from monthly share".equalsIgnoreCase(str(l, "repayment_method"))) continue;
            if (num(l, "balance") <= 0.5) continue;
            loansByCar.computeIfAbsent(str(l, "fleet_car_id").toLowerCase(Locale.ROOT), x -> new ArrayList<>()).add(l);
            left.put(str(l, "loan_no"), num(l, "balance"));
        }
        java.time.format.DateTimeFormatter label = java.time.format.DateTimeFormatter.ofPattern("MMM yyyy", Locale.ENGLISH);
        List<Map<String, Object>> rows = new ArrayList<>();
        double total = 0;
        for (Map<String, Object> f : c.rows("Auto_Fleet_Cars")) {
            if (!has(f, "fleet_car_id") || AutoCalculator.companyCar(f) || num(f, "monthly_rate_from_vendor") <= 0) continue;
            LocalDate start = date(f, "start_date"), end = date(f, "end_date");
            if (start == null) continue;
            Map<String, Object> client = clients.getOrDefault(str(f, "client_car_owner").toLowerCase(Locale.ROOT), Map.of());
            int day = (int) num(client, "payment_due_day");
            if (day < 1 || day > 31) day = (int) num(f, "payment_due_day");
            if (day < 1 || day > 31) day = 1;
            String car = str(f, "fleet_car_id"), carKey = car.toLowerCase(Locale.ROOT);
            java.time.YearMonth first = java.time.YearMonth.from(start), earliest = java.time.YearMonth.from(c.today).minusMonths(12);
            if (first.isBefore(earliest)) first = earliest;
            for (java.time.YearMonth m = first; !m.isAfter(java.time.YearMonth.from(c.today)); m = m.plusMonths(1)) {
                if (end != null && m.isAfter(java.time.YearMonth.from(end))) break;
                java.time.YearMonth next = m.plusMonths(1);
                LocalDate due = next.atDay(Math.min(day, next.lengthOfMonth()));
                if (due.isAfter(c.today)) break;
                double rate = num(f, "monthly_rate_from_vendor"), fee = rate * num(f, "mgmt_fee");
                double feeVat = "yes".equalsIgnoreCase(str(f, "charge_vat_on_fee_yes_no")) && !calc.vatOffOn(due) ? fee * vat : 0;
                double share = rate - fee - feeVat;
                String k = carKey + "|" + AutoCalculator.monthKey(m.format(label));
                List<Map<String, Object>> take = new ArrayList<>();
                double instalments = 0;
                if (!recorded.contains(k))
                    for (Map<String, Object> l : loansByCar.getOrDefault(carKey, List.of())) {
                        LocalDate from = date(l, "first_repayment_month");
                        if (from != null && java.time.YearMonth.from(from).isAfter(m)) continue;
                        double amt = Math.min(num(l, "monthly_instalment"), left.getOrDefault(str(l, "loan_no"), 0d));
                        if (amt <= 0.5) continue;
                        left.merge(str(l, "loan_no"), -amt, Double::sum);
                        take.add(row("loan_no", str(l, "loan_no"), "amount", Math.round(amt * 100) / 100.0));
                        instalments += amt;
                    }
                double owed = Math.round((share - instalments - settled.getOrDefault(k, 0d)) * 100) / 100.0;
                if (owed < 0.5) continue;
                rows.add(row("fleet_car_id", car, "client", str(f, "client_car_owner"),
                        "vehicle", (str(f, "vehicle_year_make_model") + " " + str(f, "plate_number")).trim(),
                        "for_month", m.format(label), "due_date", due.toString(), "share", Math.round(share * 100) / 100.0,
                        "instalments", Math.round(instalments * 100) / 100.0, "recover", take, "owed", owed));
                total += owed;
            }
        }
        rows.sort(Comparator.comparing((Map<String, Object> r) -> String.valueOf(r.get("due_date"))).thenComparing(r -> String.valueOf(r.get("client"))));
        return table("Payments due to clients", List.of(col("client", "Client", "text"), col("fleet_car_id", "Fleet car", "text"),
                col("for_month", "For month", "text"), col("due_date", "Due", "date"), col("share", "Share", "money"),
                col("instalments", "Less instalments", "money"), col("owed", "Due to client", "money")),
                rows, row("client", "Total", "owed", Math.round(total * 100) / 100.0));
    }

    /** Workbook Dashboard figures used here and by Company performance. */
    static Map<String, Double> figures(Ctx c) {
        Map<String, Double> f = new LinkedHashMap<>();
        double unsold = 0, days = 0; int daysN = 0;
        for (Map<String, Object> v : c.rows("Auto_Vehicles")) {
            if (!has(v, "car_id")) continue;
            if (!"Sold".equalsIgnoreCase(str(v, "status"))) unsold += num(v, "total_landed_cost");
            if (has(v, "days_in_stock")) { days += num(v, "days_in_stock"); daysN++; }
        }
        f.put("unsoldCars", unsold);
        f.put("avgDays", daysN == 0 ? 0 : days / daysN);
        f.put("buyerBalances", sum(c, "Auto_Sales", "balance_due"));
        f.put("vendorArrears", sum(c, "Auto_Fleet_Cars", "vendor_arrears"));
        f.put("owedToClients", sum(c, "Auto_Fleet_Cars", "still_owed_to_client"));
        double borrowed = sum(c, "Auto_Loans", "principal"), principalPaid = sum(c, "Auto_Repayments", "principal_portion");
        f.put("borrowed", borrowed);
        f.put("loanOutstanding", borrowed - principalPaid);
        return f;
    }

    // ------------------------------------------------------------------ Dashboard

    static Map<String, Object> dashboard(Ctx c) {
        Map<String, Object> r = report("Automobile dashboard",
                "Everything here is worked out from the Automobile tabs, as on the Dashboard of the Empire Auto workbook. All-time figures.");
        Map<String, Double> f = figures(c);
        blocks(r).add(kv("Stock",
                "Cars bought (total)", count(c, "Auto_Vehicles", "car_id", null), "number",
                "Cars in transit", count(c, "Auto_Vehicles", "status", "In Transit") + count(c, "Auto_Vehicles", "status", "Purchased"), "number",
                "Cars at port / clearing", count(c, "Auto_Vehicles", "status", "At Port / Clearing"), "number",
                "Cars in showroom", count(c, "Auto_Vehicles", "status", "In Showroom"), "number",
                "Cars sold", count(c, "Auto_Sales", "car_id", null), "number",
                "Cars in fleet", count(c, "Auto_Vehicles", "status", "Fleet"), "number",
                "Money tied up in unsold cars", f.get("unsoldCars"), "money",
                "Average days in stock", Math.round(f.get("avgDays")), "number"));
        double sales = 0, cost = 0;
        int pendingSales = 0;
        for (Map<String, Object> s : c.rows("Auto_Sales")) {
            if (!has(s, "car_id")) continue;
            if (AutoCalculator.profitFinal(s)) { sales += num(s, "net_sale_excl_vat"); cost += num(s, "landed_cost"); } else pendingSales++;
        }
        double fees = 0, hire = 0;
        for (Map<String, Object> p : c.rows("Auto_Vendor_Payments"))
            if (AutoCalculator.companyCar(Map.of("client_car_owner", OpsCalculator.str(p, "client_owner")))) hire += num(p, "mgmt_fee");
            else fees += num(p, "mgmt_fee");
        double interest = sum(c, "Auto_Repayments", "interest_portion");
        double overheads = 0;
        for (Map<String, Object> e : c.rows("Auto_Expenses")) if (!has(e, "car_id_optional")) overheads += num(e, "amount_excl_vat");
        double payroll = sum(c, "Auto_Payroll", "gross_pay"), marketers = sum(c, "Auto_Marketer_Payments", "amount");
        blocks(r).add(kv("Sales and profit",
                "Sales revenue excl. VAT", sales, "money", "Cost of cars sold", cost, "money",
                "Gross profit on car sales", sales - cost, "money", "Fleet management fees (owners' cars)", fees, "money",
                "Hire income from company fleet cars", hire, "money", "General overheads excl. VAT", overheads, "money", "Payroll (gross pay)", payroll, "money",
                "Paid to marketers", marketers, "money", "Loan interest paid", interest, "money",
                "Net profit", sales - cost + fees + hire - overheads - payroll - marketers - interest, "money",
                "Unpaid balances from buyers", f.get("buyerBalances"), "money",
                "Car sales not counted yet (price or cost not final)", pendingSales, "number"));
        double overseas = sum(c, "Auto_Vehicles", "overseas_cost");
        double nigeria = 0;
        for (Map<String, Object> v : c.rows("Auto_Vehicles"))
            for (String k : List.of("customs_duty_levies", "clearing_agent_fees", "port_terminal_charges", "local_delivery",
                    "repairs_prep", "papers_plate_reg", "other_costs_from_expenses_tab")) nigeria += num(v, k);
        blocks(r).add(kv("Cash spent",
                "Spent on cars - overseas", overseas, "money", "Spent on cars - Nigeria", nigeria, "money",
                "General overheads", overheads, "money", "Total spent", overseas + nigeria + overheads, "money",
                "Payments made to suppliers", sum(c, "Auto_Supplier_Payments", "amount"), "money",
                "Payments received from buyers", sum(c, "Auto_Buyer_Payments", "amount_received"), "money"));
        long overdue = count(c, "Auto_Loans", "status", "Overdue");
        double commit = 0;
        for (Map<String, Object> l : c.rows("Auto_Loans")) if (!"Paid Off".equals(str(l, "status"))) commit += num(l, "monthly_payment");
        blocks(r).add(kv("Loans",
                "Number of loans", count(c, "Auto_Loans", "loan_id", null), "number",
                "Total borrowed", f.get("borrowed"), "money",
                "Total repaid", sum(c, "Auto_Repayments", "amount_paid"), "money",
                "of which interest", interest, "money",
                "of which principal", sum(c, "Auto_Repayments", "principal_portion"), "money",
                "Outstanding loan balance", f.get("loanOutstanding"), "money",
                "Monthly repayment commitment", commit, "money",
                "Loans overdue", overdue, "number"));
        blocks(r).add(kv("Fleet management",
                "Active fleet cars", count(c, "Auto_Fleet_Cars", "status", "Active"), "number",
                "Expected from vendors to date", sum(c, "Auto_Fleet_Cars", "expected_from_vendor"), "money",
                "Collected from vendors", sum(c, "Auto_Fleet_Cars", "collected_from_vendor"), "money",
                "Vendor arrears", f.get("vendorArrears"), "money",
                "Fleet payments overdue", count(c, "Auto_Fleet_Cars", car -> num(car, "overdue_amount") > 0), "number",
                "Fleet income earned (management fees and company car hire)", sum(c, "Auto_Fleet_Cars", "mgmt_fees_earned"), "money",
                "Deductions recovered from clients", sum(c, "Auto_Fleet_Cars", "deductions"), "money",
                "Paid to clients", sum(c, "Auto_Fleet_Cars", "paid_to_client"), "money",
                "Still owed to clients", f.get("owedToClients"), "money"));
        Map<String, Object> due = clientPaymentsDue(c);
        blocks(r).add(kv("Payments due to clients", "Payments due to clients", ((Map<?, ?>) due.get("total")).get("owed"), "money"));
        blocks(r).add(due);
        List<Map<String, Object>> loans = new ArrayList<>();
        for (Map<String, Object> l : c.rows("Auto_Loans")) {
            if (!has(l, "loan_id")) continue;
            loans.add(row("loan_id", str(l, "loan_id"), "lender", str(l, "lender"), "principal", num(l, "principal"),
                    "monthly", num(l, "monthly_payment"), "repaid", num(l, "total_repaid"), "outstanding", num(l, "outstanding_balance"),
                    "next", str(l, "next_due_date"), "status", str(l, "status")));
        }
        blocks(r).add(table("Loans", List.of(col("loan_id", "Loan ID", "text"), col("lender", "Lender", "text"),
                col("principal", "Principal", "money"), col("monthly", "Monthly payment", "money"), col("repaid", "Total repaid", "money"),
                col("outstanding", "Outstanding", "money"), col("next", "Next due", "date"), col("status", "Status", "status")),
                loans, null));
        return r;
    }

    // ------------------------------------------------------------------ Profitability

    static Map<String, Object> profitability(Ctx c) {
        int year = c.year();
        Map<String, Object> r = report("Automobile profitability · " + year,
                "As on the Profitability tab of the Empire Auto workbook. Months run January to December of the reporting year (change it in Settings).");
        List<String> sources = new ArrayList<>(List.of("Auto Auction", "Private Seller", "Overseas Dealer", "Local Purchase"));
        for (Map<String, Object> v : c.rows("Auto_Vehicles")) if (has(v, "source_type") && !sources.contains(str(v, "source_type"))) sources.add(str(v, "source_type"));
        List<Map<String, Object>> bySource = new ArrayList<>();
        double tb = 0, ts = 0, tr = 0, tc = 0;
        for (String s : sources) {
            int bought = 0, sold = 0; double rev = 0, cost = 0;
            for (Map<String, Object> v : c.rows("Auto_Vehicles")) {
                if (!s.equalsIgnoreCase(str(v, "source_type"))) continue;
                bought++;
                double sp = num(v, "sale_price");
                rev += sp;
                if (sp > 0) { sold++; cost += num(v, "total_landed_cost"); }
            }
            tb += bought; ts += sold; tr += rev; tc += cost;
            bySource.add(row("source", s, "bought", bought, "sold", sold, "revenue", rev, "cost", cost, "gp", rev - cost,
                    "margin", rev == 0 ? 0 : (rev - cost) / rev, "avg", sold == 0 ? 0 : (rev - cost) / sold));
        }
        blocks(r).add(table("Profit by source", List.of(col("source", "Source", "text"), col("bought", "Cars bought", "number"),
                col("sold", "Cars sold", "number"), col("revenue", "Revenue", "money"), col("cost", "Cost of cars sold", "money"),
                col("gp", "Gross profit", "money"), col("margin", "Margin", "percent"), col("avg", "Avg profit per car", "money")),
                bySource, row("source", "Total", "bought", tb, "sold", ts, "revenue", tr, "cost", tc, "gp", tr - tc,
                        "margin", tr == 0 ? 0 : (tr - tc) / tr, "avg", ts == 0 ? 0 : (tr - tc) / ts)));

        double[][] m = monthly(c, year);
        String[] labels = {"Cars sold", "Car sales excl. VAT", "Cost of cars sold", "Gross profit on cars", "Fleet income (management fees and company car hire)",
                "Overheads (incl. payroll and marketers)", "Loan interest", "Net profit", "Cash in from car buyers", "Cash out to suppliers",
                "Collected from vendors", "Paid to clients"};
        List<Map<String, Object>> cols = new ArrayList<>();
        cols.add(col("line", "Line", "text"));
        for (int i = 1; i <= 12; i++) cols.add(col("m" + i, mon(year, i), "money"));
        cols.add(col("year", "Year", "money"));
        List<Map<String, Object>> pl = new ArrayList<>();
        for (int k = 0; k < labels.length; k++) {
            Map<String, Object> x = new LinkedHashMap<>();
            x.put("line", labels[k]);
            if (k == SOLD) x.put("_type", "number");
            if (k == GP || k == NET) x.put("_bold", true);
            for (int i = 1; i <= 12; i++) x.put("m" + i, m[i][k]);
            x.put("year", m[0][k]);
            pl.add(x);
            if (k == NET) pl.add(row("line", "Cash movements", "_heading", true));
        }
        blocks(r).add(kv("Year to date", "Car sales excl. VAT", m[0][SALES], "money", "Gross profit on cars", m[0][GP], "money",
                "Fleet income (management fees and company car hire)", m[0][FEES], "money", "Overheads (incl. payroll and marketers)", m[0][OVERHEADS], "money",
                "Loan interest", m[0][INTEREST], "money", "Net profit", m[0][NET], "money"));
        blocks(r).add(table("Monthly profit and loss", cols, pl, null));

        List<Map<String, Object>> cars = new ArrayList<>();
        for (Map<String, Object> s : c.rows("Auto_Sales")) {
            if (!has(s, "car_id")) continue;
            double p = num(s, "gross_profit");
            boolean fin = AutoCalculator.profitFinal(s);
            cars.add(row("car_id", str(s, "car_id"), "sale_date", str(s, "sale_date"), "vehicle", str(s, "vehicle"),
                    "buyer", str(s, "buyer_name"), "net", num(s, "net_sale_excl_vat"), "landed", num(s, "landed_cost"),
                    "gp", fin ? p : "", "margin", fin && s.get("margin") instanceof Number n ? n : "", "balance", has(s, "balance_due") ? num(s, "balance_due") : "",
                    "check", !fin ? str(s, "profit_status").isBlank() ? "Waiting for sale price" : str(s, "profit_status") : p < 0 ? "Loss-making" : "OK"));
        }
        blocks(r).add(table("Profit by car sold", List.of(col("car_id", "Car ID", "text"), col("sale_date", "Sale date", "date"),
                col("vehicle", "Vehicle", "text"), col("buyer", "Buyer", "text"), col("net", "Sale excl. VAT", "money"),
                col("landed", "Landed cost", "money"), col("gp", "Gross profit", "money"), col("margin", "Margin", "percent"),
                col("balance", "Balance due", "money"), col("check", "Check", "status")), cars, null));
        return r;
    }

    // ------------------------------------------------------------------ VAT

    static Map<String, Object> vatReport(Ctx c) {
        int year = c.year();
        Map<String, Object> r = report("Automobile VAT · " + year,
                "Output VAT: VAT inside car sale prices marked Yes on Car sales, and VAT on fleet management fees (Fleet cars "
                        + "\"Charge VAT on fee?\" = Yes). Input VAT: expenses marked Yes, and recoverable VAT on Vehicles by arrival date. "
                        + "Record VAT paid to NRS once for the whole company, under Company performance.");
        double[][] m = vat(c, year);
        List<Map<String, Object>> rows = new ArrayList<>();
        for (int i = 1; i <= 12; i++)
            rows.add(row("month", mon(year, i), "out_sales", m[i][OUT_SALES], "out_fees", m[i][OUT_FEES], "out", m[i][OUT],
                    "in_exp", m[i][IN_EXP], "in_cars", m[i][IN_CARS], "in", m[i][IN], "net", m[i][VAT_NET],
                    "due", iso(LocalDate.of(year, i, 1).plusMonths(1).withDayOfMonth(21))));
        blocks(r).add(table("By month", List.of(col("month", "Month", "text"), col("out_sales", "Output VAT - car sales", "money"),
                col("out_fees", "Output VAT - mgmt fees", "money"), col("out", "Total output VAT", "money"),
                col("in_exp", "Input VAT - expenses", "money"), col("in_cars", "Input VAT - car costs", "money"),
                col("in", "Total input VAT", "money"), col("net", "Net VAT payable", "money"), col("due", "Return due", "date")),
                rows, row("month", "Total", "out_sales", m[0][OUT_SALES], "out_fees", m[0][OUT_FEES], "out", m[0][OUT],
                        "in_exp", m[0][IN_EXP], "in_cars", m[0][IN_CARS], "in", m[0][IN], "net", m[0][VAT_NET])));
        return r;
    }

    // ------------------------------------------------------------------ Loan Schedule

    /** The workbook's Loan Schedule tab: every monthly payment of one loan, split into interest and principal. */
    static Map<String, Object> loanSchedule(Ctx c, String loanId) {
        Map<String, Object> r = report("Loan schedule",
                "Pick a loan to see each monthly payment with its interest and principal, as on the Loan Schedule tab of the Empire Auto workbook.");
        List<String> options = new ArrayList<>();
        for (Map<String, Object> l : c.rows("Auto_Loans"))
            if (has(l, "loan_id")) options.add(str(l, "loan_id") + " · " + str(l, "lender"));
        r.put("params", Map.of("loan", Map.of("label", "Loan", "options", options)));
        if (loanId.isBlank()) return r;
        Map<String, Object> l = c.rows("Auto_Loans").stream().filter(x -> loanId.equalsIgnoreCase(str(x, "loan_id"))).findFirst()
                .orElseThrow(() -> new org.springframework.web.server.ResponseStatusException(
                        org.springframework.http.HttpStatus.NOT_FOUND, loanId + " not found"));
        r.put("title", "Loan schedule: " + str(l, "loan_id") + " · " + str(l, "lender"));
        double principal = num(l, "principal"), rate = num(l, "annual_interest_rate"), monthly = num(l, "monthly_payment");
        int term = (int) num(l, "term_months"), made = (int) num(l, "payments_made");
        LocalDate first = date(l, "first_payment_date");
        List<Map<String, Object>> rows = new ArrayList<>();
        double open = principal, totalInterest = 0, totalPaid = 0;
        for (int n = 1; n <= term; n++) {
            double interest = open * rate / 12;
            double pay = n == term ? open + interest : Math.min(monthly, open + interest);
            double prin = pay - interest, close = open - prin;
            LocalDate due = first == null ? null : first.plusMonths(n - 1);
            String status = n <= made ? "Paid" : due != null && due.isBefore(c.today) ? "Overdue" : "Upcoming";
            rows.add(row("n", n, "due", iso(due), "opening", open, "interest", interest, "payment", pay,
                    "principal", prin, "closing", close, "status", status));
            totalInterest += interest; totalPaid += pay; open = close;
        }
        blocks(r).add(kv("Loan",
                "Lender", str(l, "lender"), "text", "Principal", principal, "money",
                "Annual interest rate", rate, "percent", "Term (months)", term, "number",
                "First payment", str(l, "first_payment_date"), "date", "Monthly payment", monthly, "money",
                "Outstanding now", num(l, "outstanding_balance"), "money", "Status", str(l, "status"), "text",
                "Total scheduled interest", totalInterest, "money", "Total scheduled payments", totalPaid, "money"));
        blocks(r).add(table("Schedule", List.of(col("n", "No.", "number"), col("due", "Due date", "date"),
                col("opening", "Opening balance", "money"), col("interest", "Interest", "money"), col("payment", "Payment", "money"),
                col("principal", "Principal", "money"), col("closing", "Closing balance", "money"), col("status", "Status", "status")),
                rows, row("n", "", "due", "Total", "interest", totalInterest, "payment", totalPaid, "principal", principal)));
        return r;
    }

    // ------------------------------------------------------------------ Client statement

    /** A fleet client's monthly statement: collections for their cars, deductions, payments to them, and payments we made on their behalf. */
    static Map<String, Object> clientStatement(Ctx c, String client, String month) {
        Map<String, Object> r = report("Client statement",
                "Monthly statement for a fleet client (car owner): what the vendors paid for their cars, our management fee, "
                        + "deductions, amounts recovered for payments made on their behalf, and payments made to them.");
        List<String> options = new ArrayList<>();
        for (Map<String, Object> x : c.rows("Auto_Clients")) if (has(x, "client_name")) options.add(str(x, "client_name"));
        r.put("params", Map.of("client", Map.of("label", "Client", "options", options)));
        if (client.isBlank()) return r;
        java.time.YearMonth ym;
        try { ym = java.time.YearMonth.from(LocalDate.parse(month.length() == 7 ? month + "-01" : month)); }
        catch (Exception e) { ym = java.time.YearMonth.from(c.today).minusMonths(1); }
        ClientStatement.Result s = ClientStatement.compute(c.d, client, ym);
        String label = ym.getMonth().getDisplayName(TextStyle.FULL, Locale.ENGLISH) + " " + ym.getYear();
        r.put("title", "Statement for " + client + " · " + label);
        r.put("month", ym.toString());
        r.put("client", client);
        Map<String, Object> who = c.rows("Auto_Clients").stream().filter(x -> client.equalsIgnoreCase(str(x, "client_name"))).findFirst().orElse(Map.of());
        List<String> carNames = new ArrayList<>();
        for (Map<String, Object> f : s.cars)
            carNames.add(str(f, "fleet_car_id") + " " + str(f, "vehicle_year_make_model") + (has(f, "plate_number") ? " (" + str(f, "plate_number") + ")" : ""));
        blocks(r).add(kv("Client", "Client", client, "text", "Phone", str(who, "phone"), "text",
                "Statement month", label, "text", "Cars in our fleet", String.join("; ", carNames), "text"));
        blocks(r).add(kv("Your car income",
                "Owed to you at the start of the month", s.opening, "money",
                "Your share collected this month", s.shares, "money",
                "Less deductions (repairs and other costs)", 0d - s.deductions, "money",
                "Less recovered for payments made on your behalf", 0d - s.loanDeductions, "money",
                "Less paid to you this month", 0d - s.paid, "money",
                "Owed to you at the end of the month", s.closing, "money"));
        if (!s.loans.isEmpty() || s.loanOpening != 0)
            blocks(r).add(kv("Payments we made on your behalf",
                    "Owed at the start of the month", s.loanOpening, "money", "Paid on your behalf this month", s.loanNew, "money",
                    "Recovered this month", 0d - s.loanRepaid, "money", "Owed at the end of the month", s.loanClosing, "money",
                    "Net position (owed to you less what you owe us)", s.closing - s.loanClosing, "money"));
        List<Map<String, Object>> coll = new ArrayList<>();
        double t1 = 0, t2 = 0, t3 = 0;
        // the client sees the fleet operator's ID, not their name
        Map<String, String> vendorIds = new HashMap<>();
        for (Map<String, Object> v : c.rows("Auto_Vendors"))
            if (!str(v, "vendor_name").isEmpty()) vendorIds.put(str(v, "vendor_name").toLowerCase(Locale.ROOT), str(v, "vendor_id"));
        for (Map<String, Object> p : s.collections) {
            double fee = num(p, "mgmt_fee") + num(p, "vat_on_fee");
            String op = vendorIds.getOrDefault(str(p, "vendor_operator").toLowerCase(Locale.ROOT), "");
            coll.add(row("date", str(p, "date_received"), "car", str(p, "fleet_car_id"), "vendor", op.isEmpty() ? "—" : op,
                    "received", num(p, "amount_received"), "fee", fee, "share", num(p, "client_share"), "ref", str(p, "reference")));
            t1 += num(p, "amount_received"); t2 += fee; t3 += num(p, "client_share");
        }
        blocks(r).add(table("Collected from the fleet operator", List.of(col("date", "Date", "date"), col("car", "Car", "text"),
                col("vendor", "Fleet operator ID", "text"), col("received", "Amount received", "money"),
                col("fee", "Management fee (incl. VAT)", "money"), col("share", "Your share", "money"), col("ref", "Reference", "text")),
                coll, row("date", "Total", "received", t1, "fee", t2, "share", t3)));
        List<Map<String, Object>> pays = new ArrayList<>();
        double d1 = 0, d2 = 0, d3 = 0;
        for (Map<String, Object> p : s.payments) {
            pays.add(row("date", str(p, "date_paid"), "voucher", str(p, "voucher_no"), "car", str(p, "fleet_car_id"),
                    "deductions", num(p, "deductions"), "details", str(p, "deduction_details"), "loan", num(p, "loan_repayment"),
                    "paid", num(p, "amount_paid_to_client"), "ref", str(p, "reference")));
            d1 += num(p, "deductions"); d2 += num(p, "loan_repayment"); d3 += num(p, "amount_paid_to_client");
        }
        blocks(r).add(table("Deductions and payments to you", List.of(col("date", "Date", "date"), col("voucher", "Voucher", "text"),
                col("car", "Car", "text"), col("deductions", "Deductions", "money"), col("details", "Deductions for", "text"),
                col("loan", "Recovered (paid on your behalf)", "money"), col("paid", "Paid to you", "money"), col("ref", "Reference", "text")),
                pays, row("date", "Total", "deductions", d1, "loan", d2, "paid", d3)));
        if (!s.loans.isEmpty())
            blocks(r).add(table("Payments on your behalf", List.of(col("loan_no", "Payment No.", "text"), col("date_given", "Paid on", "date"),
                    col("purpose", "Purpose", "text"), col("fleet_car_id", "Car", "text"), col("opening", "Start of month", "money"),
                    col("new", "Paid this month", "money"), col("repaid", "Recovered", "money"), col("closing", "End of month", "money"),
                    col("status", "Status", "status")), s.loans,
                    row("loan_no", "Total", "opening", s.loanOpening, "new", s.loanNew, "repaid", s.loanRepaid, "closing", s.loanClosing)));
        if (!s.loanRepayments.isEmpty())
            blocks(r).add(table("Amounts recovered this month", List.of(col("date", "Date", "date"), col("loan_no", "Payment No.", "text"),
                    col("how", "How", "text"), col("amount", "Amount", "money"), col("reference", "Reference", "text")), s.loanRepayments, null));
        return r;
    }
}
