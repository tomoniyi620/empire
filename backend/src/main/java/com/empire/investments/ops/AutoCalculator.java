package com.empire.investments.ops;

import com.fasterxml.jackson.databind.JsonNode;

import java.time.LocalDate;
import java.time.format.TextStyle;
import java.time.temporal.ChronoUnit;
import java.util.*;

import static com.empire.investments.ops.OpsCalculator.*;

/**
 * Works out the calculated (grey) columns of the Automobile tabs, following the formulas of
 * "Empire Auto Operations Worksheet v2 (with Fleet)", and the company-level Other Entries tab of
 * "Empire International Accounts 2026". Runs after OpsCalculator on every read.
 */
public class AutoCalculator {

    /** Why a car sale's profit is not final yet, or null when it is. */
    static String profitPending(double salePrice, Map<String, Object> car) {
        if (salePrice <= 0) return "Waiting for sale price";
        if (car != null && date(car, "arrival_date") == null) return "Waiting for final cost (car not arrived)";
        return null;
    }

    /** True once a car sale's profit can be counted (see profitPending). */
    static boolean profitFinal(Map<String, Object> sale) {
        Object st = sale.get("profit_status");
        return st == null || String.valueOf(st).isBlank() ? num(sale, "sale_price") > 0 : "Final".equals(String.valueOf(st));
    }


    private final Map<String, List<Map<String, Object>>> d;
    private final JsonNode settings;
    private final LocalDate today;

    public AutoCalculator(Map<String, List<Map<String, Object>>> data, JsonNode settings, LocalDate today) {
        this.d = data;
        this.settings = settings;
        this.today = today;
    }

    private List<Map<String, Object>> rows(String sheet) {
        return d.computeIfAbsent(sheet, k -> new ArrayList<>());
    }

    private double setting(String k, double dflt) {
        JsonNode n = settings.get(k);
        if (n == null || n.isNull()) return dflt;
        if (n.isNumber()) return n.asDouble();
        try { return Double.parseDouble(n.asText()); } catch (NumberFormatException e) { return dflt; }
    }

    double vat() { return setting("autoVatRate", 0.075); }

    /**
     * The business-wide VAT switch a super admin or admin sets in Settings (autoVatOff, autoVatOffFrom): no VAT on
     * car sales, quotations, invoices and fleet management fees dated on or after the day. A row's own VAT override wins.
     */
    boolean vatOffOn(LocalDate d) {
        if (settings == null || !"yes".equalsIgnoreCase(settings.path("autoVatOff").asText())) return false;
        String from = settings.path("autoVatOffFrom").asText("").trim();
        if (from.isEmpty() || d == null) return true;
        try { return !d.isBefore(LocalDate.parse(from.length() > 10 ? from.substring(0, 10) : from)); } catch (Exception e) { return true; }
    }

    private static String k(Map<String, Object> m, String key) { return str(m, key).toLowerCase(Locale.ROOT); }

    private static boolean yes(Map<String, Object> m, String key) { return "yes".equalsIgnoreCase(str(m, key)); }

    private static Map<String, Map<String, Object>> index(List<Map<String, Object>> rows, String key) {
        Map<String, Map<String, Object>> out = new HashMap<>();
        for (Map<String, Object> r : rows) if (has(r, key)) out.putIfAbsent(k(r, key), r);
        return out;
    }

    private static Map<String, Double> sumBy(List<Map<String, Object>> rows, String key, String amount) {
        Map<String, Double> out = new HashMap<>();
        for (Map<String, Object> r : rows) if (has(r, key)) out.merge(k(r, key), num(r, amount), Double::sum);
        return out;
    }

    /** "2007 Toyota Camry" from a Vehicles row. */
    static String vehicleName(Map<String, Object> v) {
        return (str(v, "year") + " " + str(v, "make") + " " + str(v, "model")).trim();
    }

    /** "Nov", "November", "2026-11-01" and "November 2026" all name the same month. */
    static String monthKey(String s) {
        s = s == null ? "" : s.trim();
        if (s.isEmpty()) return "";
        if (s.length() >= 10 && s.charAt(4) == '-') {
            try { return LocalDate.parse(s.substring(0, 10)).getMonth().getDisplayName(TextStyle.SHORT, Locale.ENGLISH).toLowerCase(Locale.ROOT); }
            catch (Exception ignored) { }
        }
        String w = s.split("[\\s\\-/]+")[0].toLowerCase(Locale.ROOT);
        return w.length() >= 3 ? w.substring(0, 3) : w;
    }

    public void run() {
        double vat = vat(), fx = setting("autoFxRate", 1395);
        // Tax ID (TIN, RC number or NIN) on customers, vendors and clients, and each invoice's bill-to, for e-invoices
        EInvoiceData.mark(d);

        // ---- Expenses: I input VAT, J amount excl. VAT
        for (Map<String, Object> r : rows("Auto_Expenses")) {
            if (!has(r, "amount")) continue;
            double e = num(r, "amount"), iv = vatOverride(r, yes(r, "claim_input_vat_yes_no") ? e * vat / (1 + vat) : 0);
            r.put("input_vat", round2(iv));
            r.put("amount_excl_vat", round2(e - iv));
        }
        Map<String, Double> expByCar = sumBy(rows("Auto_Expenses"), "car_id_optional", "amount_excl_vat");

        // ---- Vehicles: P total overseas $, R overseas cost ₦, Y other costs, Z landed cost
        for (Map<String, Object> v : rows("Auto_Vehicles")) {
            if (!has(v, "car_id")) continue;
            double p = num(v, "purchase_price_usd") + num(v, "auction_buyer_fees_usd") + num(v, "inland_towing_usd")
                    + num(v, "ocean_shipping_usd") + num(v, "other_overseas_usd");
            double rate = has(v, "rate_usd") ? num(v, "rate_usd") : fx;
            double rN = p * rate, y = expByCar.getOrDefault(k(v, "car_id"), 0d);
            double local = num(v, "customs_duty_levies") + num(v, "clearing_agent_fees") + num(v, "port_terminal_charges")
                    + num(v, "local_delivery") + num(v, "repairs_prep") + num(v, "papers_plate_reg");
            v.put("total_overseas_usd", round2(p));
            v.put("overseas_cost", round2(rN));
            v.put("other_costs_from_expenses_tab", round2(y));
            v.put("total_landed_cost", round2(rN + local + y - num(v, "recoverable_vat_in_costs_above")));
        }
        Map<String, Map<String, Object>> cars = index(rows("Auto_Vehicles"), "car_id");
        Map<String, Double> buyerPaid = sumBy(rows("Auto_Buyer_Payments"), "car_id", "amount_received");

        // ---- Sales: C vehicle, G received, H balance, I landed cost, J profit, K margin, O output VAT, P net
        for (Map<String, Object> s : rows("Auto_Sales")) {
            if (!has(s, "car_id")) continue;
            Map<String, Object> v = cars.get(k(s, "car_id"));
            s.put("vehicle", v == null ? "Car ID not found" : vehicleName(v));
            double f = num(s, "sale_price"), o = vatOverride(s, yes(s, "vat_charged_yes_no") && !vatOffOn(date(s, "sale_date")) ? f * vat / (1 + vat) : 0), net = f - o;
            double g = buyerPaid.getOrDefault(k(s, "car_id"), 0d), landed = v == null ? 0 : num(v, "total_landed_cost");
            s.put("amount_received", round2(g));
            s.put("landed_cost", round2(landed));
            // a car's profit only counts once both its sale price and its cost are final: cars are ordered and paid
            // for in stages, so a deposit or a part-paid cost would otherwise show as a loss
            String pending = profitPending(f, v);
            s.put("profit_status", pending == null ? "Final" : pending);
            if (pending == null) {
                s.put("balance_due", round2(f - g));
                s.put("gross_profit", round2(net - landed));
                s.put("margin", net == 0 ? "" : (net - landed) / net);
            } else if (f > 0) {
                s.put("balance_due", round2(f - g));
                s.remove("gross_profit"); s.remove("margin");
            } else { s.remove("balance_due"); s.remove("gross_profit"); s.remove("margin"); }
            s.put("output_vat", round2(o));
            s.put("net_sale_excl_vat", round2(net));
        }
        Map<String, Map<String, Object>> sales = index(rows("Auto_Sales"), "car_id");

        // ---- Vehicles: AF sale price (net), AG profit, AH days in stock
        for (Map<String, Object> v : rows("Auto_Vehicles")) {
            if (!has(v, "car_id")) continue;
            Map<String, Object> s = sales.get(k(v, "car_id"));
            if (s != null && profitFinal(s)) {
                v.put("sale_price", num(s, "net_sale_excl_vat"));
                v.put("profit", round2(num(s, "net_sale_excl_vat") - num(v, "total_landed_cost")));
            } else { v.remove("sale_price"); v.remove("profit"); }
            LocalDate arr = date(v, "arrival_date");
            if (arr != null) {
                LocalDate end = s != null && date(s, "sale_date") != null ? date(s, "sale_date") : today;
                v.put("days_in_stock", ChronoUnit.DAYS.between(arr, end));
            } else v.remove("days_in_stock");
        }

        // ---- Buyer payments: C buyer, H balance after this payment (in row order)
        Map<String, Double> running = new HashMap<>();
        for (Map<String, Object> p : rows("Auto_Buyer_Payments")) {
            if (!has(p, "car_id")) continue;
            Map<String, Object> s = sales.get(k(p, "car_id"));
            double after = running.merge(k(p, "car_id"), num(p, "amount_received"), Double::sum);
            p.put("buyer_name", s == null ? "Add sale on Sales tab" : str(s, "buyer_name"));
            if (s != null && num(s, "sale_price") > 0) p.put("balance_after_this", round2(num(s, "sale_price") - after)); else p.remove("balance_after_this");
        }

        // ---- Supplier payments: I amount in naira
        for (Map<String, Object> p : rows("Auto_Supplier_Payments")) {
            if (!has(p, "amount_in_currency")) continue;
            double g = num(p, "amount_in_currency");
            boolean usd = "USD".equalsIgnoreCase(str(p, "currency"));
            p.put("amount", round2(usd ? g * (has(p, "rate_usd") ? num(p, "rate_usd") : fx) : g));
        }

        // ---- Payments from vendors: C vendor, D client, G fee, L VAT on fee, H client share
        // (a car the company owns, client "Empire": the whole payment is income, nothing is owed to a client)
        Map<String, Map<String, Object>> fleet = index(rows("Auto_Fleet_Cars"), "fleet_car_id");
        for (Map<String, Object> p : rows("Auto_Vendor_Payments")) {
            if (!has(p, "fleet_car_id")) continue;
            Map<String, Object> f = fleet.get(k(p, "fleet_car_id"));
            p.put("vendor_operator", f == null ? "ID not found" : str(f, "vendor_fleet_operator"));
            p.put("client_owner", f == null ? "" : str(f, "client_car_owner"));
            if (!has(p, "amount_received")) continue;
            double amt = num(p, "amount_received");
            boolean vatOn = f != null && yes(f, "charge_vat_on_fee_yes_no") && !vatOffOn(date(p, "date_received"));
            double fee, feeVat;
            if (companyCar(f)) {
                // the company's own car: everything the operator pays is the company's income (VAT, when charged, is inside it)
                feeVat = vatOverride(p, vatOn ? amt * vat / (1 + vat) : 0);
                fee = amt - feeVat;
            } else {
                fee = amt * (f == null ? 0 : num(f, "mgmt_fee"));
                feeVat = vatOverride(p, vatOn ? fee * vat : 0);
            }
            p.put("mgmt_fee", round2(fee));
            p.put("vat_on_fee", round2(feeVat));
            p.put("client_share", round2(amt - fee - feeVat));
        }

        // ---- Payments to clients: C client, E share collected for the month, I still owed for the month
        Map<String, Double> sharesByMonth = new HashMap<>(), settledByMonth = new HashMap<>();
        for (Map<String, Object> p : rows("Auto_Vendor_Payments"))
            if (has(p, "fleet_car_id")) sharesByMonth.merge(k(p, "fleet_car_id") + "|" + monthKey(str(p, "for_month")), num(p, "client_share"), Double::sum);
        for (Map<String, Object> p : rows("Auto_Client_Payments"))
            if (has(p, "fleet_car_id") && has(p, "for_month"))
                settledByMonth.merge(k(p, "fleet_car_id") + "|" + monthKey(str(p, "for_month")),
                        num(p, "deductions") + num(p, "loan_repayment") + num(p, "amount_paid_to_client"), Double::sum);
        for (Map<String, Object> p : rows("Auto_Client_Payments")) {
            if (!has(p, "fleet_car_id")) continue;
            Map<String, Object> f = fleet.get(k(p, "fleet_car_id"));
            p.put("client_owner", f == null ? "ID not found" : str(f, "client_car_owner"));
            if (!has(p, "for_month")) { p.remove("client_share_collected_for_month"); p.remove("still_owed_for_month"); continue; }
            String mk = k(p, "fleet_car_id") + "|" + monthKey(str(p, "for_month"));
            double e = sharesByMonth.getOrDefault(mk, 0d);
            p.put("client_share_collected_for_month", round2(e));
            p.put("still_owed_for_month", round2(e - settledByMonth.getOrDefault(mk, 0d)));
        }

        // ---- Fleet cars: M..U and X
        Map<String, Double> collected = sumBy(rows("Auto_Vendor_Payments"), "fleet_car_id", "amount_received"),
                fees = sumBy(rows("Auto_Vendor_Payments"), "fleet_car_id", "mgmt_fee"),
                feeVat = sumBy(rows("Auto_Vendor_Payments"), "fleet_car_id", "vat_on_fee"),
                deductions = sumBy(rows("Auto_Client_Payments"), "fleet_car_id", "deductions"),
                paidClients = sumBy(rows("Auto_Client_Payments"), "fleet_car_id", "amount_paid_to_client"),
                loanDeducted = sumBy(rows("Auto_Client_Payments"), "fleet_car_id", "loan_repayment");
        for (Map<String, Object> f : rows("Auto_Fleet_Cars")) {
            if (!has(f, "fleet_car_id")) continue;
            String id = k(f, "fleet_car_id");
            LocalDate start = date(f, "start_date"), end = date(f, "end_date");
            int months = 0;
            if (start != null && num(f, "monthly_rate_from_vendor") != 0) {
                LocalDate to = end == null || end.isAfter(today) ? today : end;
                months = to.isBefore(start) ? 0 : OpsReports.datedifMonths(start, to) + 1;
            }
            double n = months * num(f, "monthly_rate_from_vendor"), o = collected.getOrDefault(id, 0d), q = fees.getOrDefault(id, 0d),
                    r = deductions.getOrDefault(id, 0d), x = feeVat.getOrDefault(id, 0d), s = o - q - r - x - loanDeducted.getOrDefault(id, 0d), t = paidClients.getOrDefault(id, 0d);
            f.put("months_due", months);
            f.put("expected_from_vendor", round2(n));
            f.put("collected_from_vendor", round2(o));
            f.put("vendor_arrears", round2(n - o));
            f.put("mgmt_fees_earned", round2(q));
            f.put("deductions", round2(r));
            f.put("client_share_due", round2(s));
            f.put("paid_to_client", round2(t));
            f.put("still_owed_to_client", round2(s - t));
            f.put("vat_on_fees", round2(x));
            dueDates(f, start, end, today, o);
        }

        // ---- Repayments (in row order): D opening, E interest, F principal, G closing
        Map<String, Map<String, Object>> loans = index(rows("Auto_Loans"), "loan_id");
        Map<String, Double> principalSoFar = new HashMap<>();
        for (Map<String, Object> p : rows("Auto_Repayments")) {
            if (!has(p, "loan_id")) continue;
            Map<String, Object> l = loans.get(k(p, "loan_id"));
            double open = l == null ? 0 : num(l, "principal") - principalSoFar.getOrDefault(k(p, "loan_id"), 0d);
            double c = num(p, "amount_paid"), e = l == null ? 0 : Math.min(c, Math.max(0, open) * num(l, "annual_interest_rate") / 12);
            double f = c - e;
            principalSoFar.merge(k(p, "loan_id"), f, Double::sum);
            p.put("opening_balance", round2(open));
            p.put("interest_portion", round2(e));
            p.put("principal_portion", round2(f));
            p.put("closing_balance", round2(open - f));
        }

        // ---- Loans: H monthly payment, J..P
        Map<String, Double> repaid = sumBy(rows("Auto_Repayments"), "loan_id", "amount_paid"),
                interest = sumBy(rows("Auto_Repayments"), "loan_id", "interest_portion"),
                principal = sumBy(rows("Auto_Repayments"), "loan_id", "principal_portion");
        Map<String, Integer> count = new HashMap<>();
        for (Map<String, Object> p : rows("Auto_Repayments")) if (has(p, "loan_id")) count.merge(k(p, "loan_id"), 1, Integer::sum);
        for (Map<String, Object> l : rows("Auto_Loans")) {
            if (!has(l, "loan_id")) continue;
            String id = k(l, "loan_id");
            int n = (int) num(l, "term_months");
            double pv = num(l, "principal"), rate = num(l, "annual_interest_rate");
            double h = n == 0 || pv == 0 ? 0 : rate == 0 ? pv / n : pmt(rate / 12, n, pv);
            double m = pv - principal.getOrDefault(id, 0d);
            int made = count.getOrDefault(id, 0);
            LocalDate first = date(l, "first_payment_date"), next = first == null || m <= 0 ? null : first.plusMonths(made);
            l.put("monthly_payment", round2(h));
            l.put("total_repaid", round2(repaid.getOrDefault(id, 0d)));
            l.put("interest_paid", round2(interest.getOrDefault(id, 0d)));
            l.put("principal_paid", round2(principal.getOrDefault(id, 0d)));
            l.put("outstanding_balance", round2(m));
            l.put("payments_made", made);
            if (next != null) l.put("next_due_date", next.toString()); else l.remove("next_due_date");
            l.put("status", m <= 0 ? "Paid Off" : next != null && today.isAfter(next) ? "Overdue" : "Current");
        }

        // ---- Quotations
        double validDays = setting("autoQuoteValidDays", 7), terms = setting("autoInvoiceTermsDays", 7);
        for (Map<String, Object> q : rows("Auto_Quotations")) {
            if (!has(q, "quote_no")) continue;
            Map<String, Object> v = cars.get(k(q, "car_id"));
            q.put("description", has(q, "description_optional") ? str(q, "description_optional") : v == null ? "" : carDescription(v));
            double m = num(q, "price") - num(q, "discount"), n = vatOverride(q, yes(q, "vat_yes_no") && !vatOffOn(date(q, "quote_date")) ? m * vat / (1 + vat) : 0);
            q.put("total", round2(m));
            q.put("of_which_vat", round2(n));
            q.put("total_excl_vat", round2(m - n));
            LocalDate qd = date(q, "quote_date"), until = qd == null ? null : qd.plusDays((long) (has(q, "valid_days") ? num(q, "valid_days") : validDays));
            if (until != null) q.put("valid_until", until.toString()); else q.remove("valid_until");
            q.put("status", has(q, "outcome") ? str(q, "outcome") : until != null && today.isAfter(until) ? "Expired" : "Open");
        }

        // ---- Invoices
        for (Map<String, Object> inv : rows("Auto_Invoices")) {
            if (!has(inv, "invoice_no")) continue;
            String type = str(inv, "type"), ref = k(inv, "car_id_fleet_car_id");
            String desc = str(inv, "description_optional");
            if (desc.isEmpty() && type.equals("Car Sale") && cars.containsKey(ref)) desc = "Sale of vehicle: " + carDescription(cars.get(ref));
            if (desc.isEmpty() && type.equals("Fleet Monthly") && fleet.containsKey(ref)) {
                Map<String, Object> f = fleet.get(ref);
                desc = "Fleet car " + str(f, "vehicle_year_make_model") + " (" + str(f, "plate_number") + ")"
                        + (has(inv, "for_month") ? " - " + monthLabel(str(inv, "for_month")) : "");
            }
            inv.put("description", desc);
            double l = has(inv, "amount_optional") ? num(inv, "amount_optional")
                    : type.equals("Car Sale") ? (sales.containsKey(ref) ? num(sales.get(ref), "sale_price") : 0)
                    : type.equals("Fleet Monthly") ? (fleet.containsKey(ref) ? num(fleet.get(ref), "monthly_rate_from_vendor") : 0) : 0;
            double n = vatOverride(inv, yes(inv, "vat_yes_no") && !vatOffOn(date(inv, "invoice_date")) ? l * vat / (1 + vat) : 0);
            double r;
            if (type.equals("Car Sale")) r = buyerPaid.getOrDefault(ref, 0d);
            else if (type.equals("Fleet Monthly")) {
                r = 0;
                String mk = monthKey(str(inv, "for_month"));
                for (Map<String, Object> p : rows("Auto_Vendor_Payments"))
                    if (k(p, "fleet_car_id").equals(ref) && monthKey(str(p, "for_month")).equals(mk)) r += num(p, "amount_received");
            } else r = num(inv, "paid_other_type");
            double s = Math.max(0, l - r);
            LocalDate idate = date(inv, "invoice_date"), due = idate == null ? null : idate.plusDays((long) terms);
            boolean late = due != null && today.isAfter(due);
            inv.put("amount", round2(l));
            inv.put("of_which_vat", round2(n));
            inv.put("amount_excl_vat", round2(l - n));
            if (due != null) inv.put("due_date", due.toString()); else inv.remove("due_date");
            inv.put("amount_paid", round2(r));
            inv.put("balance_due", round2(s));
            inv.put("status", l > 0 && s <= 0 ? "Paid" : r > 0 ? (late ? "Part paid - overdue" : "Part paid") : late ? "Overdue" : "Unpaid");
        }

        parties();
        clientLoans();
        marketers();
        payroll();

        // ---- Company-level other entries: VAT and total
        for (Map<String, Object> e : rows("Company_Entries")) {
            if (!has(e, "amount_excl_vat")) continue;
            double a = num(e, "amount_excl_vat"), v = vatOverride(e, yes(e, "vat_applies") ? a * vat : 0);
            e.put("vat", round2(v));
            e.put("total_incl_vat", round2(a + v));
        }
    }

    // ------------------------------------------------------------------ Customers, vendors, clients, suppliers

    private static String joinNonBlank(String sep, String... parts) {
        StringBuilder b = new StringBuilder();
        for (String p : parts) if (p != null && !p.isBlank()) { if (b.length() > 0) b.append(sep); b.append(p.trim()); }
        return b.toString();
    }

    /** Totals for each person the business deals with, and their contact details on quotes and invoices. */
    private void parties() {
        for (String t : List.of("Auto_Customers", "Auto_Vendors", "Auto_Clients", "Auto_Suppliers"))
            for (Map<String, Object> r : rows(t)) r.put("address_email", joinNonBlank(" / ", str(r, "address"), str(r, "email")));

        // Customers: cars bought, balances, open quotes and unpaid invoices
        Map<String, double[]> cu = new HashMap<>();
        for (Map<String, Object> sl : rows("Auto_Sales")) {
            if (!has(sl, "buyer_name")) continue;
            double[] x = cu.computeIfAbsent(k(sl, "buyer_name"), z -> new double[4]);
            x[0]++; x[1] += num(sl, "sale_price"); x[2] += num(sl, "balance_due");
        }
        Map<String, Double> openQ = new HashMap<>(), unpaid = new HashMap<>();
        for (Map<String, Object> q : rows("Auto_Quotations")) if ("Open".equals(str(q, "status"))) openQ.merge(k(q, "customer_name"), 1d, Double::sum);
        for (Map<String, Object> inv : rows("Auto_Invoices")) unpaid.merge(k(inv, "bill_to"), num(inv, "balance_due"), Double::sum);
        for (Map<String, Object> c : rows("Auto_Customers")) {
            String n = k(c, "full_name");
            double[] x = cu.getOrDefault(n, new double[4]);
            c.put("cars_bought", (long) x[0]); c.put("total_bought", round2(x[1])); c.put("balance_owed", round2(x[2]));
            c.put("open_quotes", openQ.getOrDefault(n, 0d).longValue()); c.put("unpaid_invoices", round2(unpaid.getOrDefault(n, 0d)));
        }

        // Vendors and clients: from the fleet cars
        Map<String, double[]> ven = new HashMap<>(), cli = new HashMap<>();
        Map<String, String> clientBank = new HashMap<>();
        for (Map<String, Object> f : rows("Auto_Fleet_Cars")) {
            if (!has(f, "fleet_car_id")) continue;
            double[] v = ven.computeIfAbsent(k(f, "vendor_fleet_operator"), z -> new double[3]);
            v[0]++; v[1] += num(f, "collected_from_vendor"); v[2] += num(f, "vendor_arrears");
            double[] c = cli.computeIfAbsent(k(f, "client_car_owner"), z -> new double[3]);
            c[0]++; c[1] += num(f, "paid_to_client"); c[2] += num(f, "still_owed_to_client");
            if (has(f, "client_bank_details")) clientBank.putIfAbsent(k(f, "client_car_owner"), str(f, "client_bank_details"));
        }
        for (Map<String, Object> v : rows("Auto_Vendors")) {
            double[] x = ven.getOrDefault(k(v, "vendor_name"), new double[3]);
            v.put("fleet_cars", (long) x[0]); v.put("collected", round2(x[1])); v.put("arrears", round2(x[2]));
        }
        for (Map<String, Object> c : rows("Auto_Clients")) {
            double[] x = cli.getOrDefault(k(c, "client_name"), new double[3]);
            c.put("fleet_cars", (long) x[0]); c.put("paid_to_client", round2(x[1])); c.put("still_owed", round2(x[2]));
            String bank = joinNonBlank(", ", str(c, "bank_name"), str(c, "account_name"), str(c, "account_number"));
            c.put("bank_details", bank.isEmpty() ? clientBank.getOrDefault(k(c, "client_name"), "") : bank);
        }

        // Suppliers: what has been paid to them
        Map<String, double[]> sup = new HashMap<>();
        for (Map<String, Object> p : rows("Auto_Supplier_Payments")) {
            if (!has(p, "supplier_name")) continue;
            double[] x = sup.computeIfAbsent(k(p, "supplier_name"), z -> new double[2]);
            x[0] += num(p, "amount"); x[1]++;
        }
        for (Map<String, Object> s2 : rows("Auto_Suppliers")) {
            double[] x = sup.getOrDefault(k(s2, "supplier_name"), new double[2]);
            s2.put("total_paid", round2(x[0])); s2.put("payments", (long) x[1]);
        }

        // Quotes and invoices: phone and address from the Customers tab (or Vendors, for fleet invoices) when left blank
        Map<String, Map<String, Object>> custBy = index(rows("Auto_Customers"), "full_name"), venBy = index(rows("Auto_Vendors"), "vendor_name");
        for (String t : List.of("Auto_Quotations", "Auto_Invoices")) {
            String nameKey = t.equals("Auto_Quotations") ? "customer_name" : "bill_to";
            for (Map<String, Object> r : rows(t)) {
                Map<String, Object> who = custBy.get(k(r, nameKey));
                if (who == null) who = venBy.get(k(r, nameKey));
                if (who == null) continue;
                if (!has(r, "phone") && has(who, "phone")) r.put("phone", str(who, "phone"));
                if (!has(r, "address_email") && has(who, "address_email")) r.put("address_email", str(who, "address_email"));
            }
        }
    }

    // ------------------------------------------------------------------ Client loans and statements

    /** Marketers: commission is the amount agreed on each referral (no fixed %); payments are recorded as made. */
    private void marketers() {
        Map<String, Double> paidByReferral = new HashMap<>(), paidByMarketer = new HashMap<>();
        for (Map<String, Object> p : rows("Auto_Marketer_Payments")) {
            if (has(p, "referral_no")) paidByReferral.merge(k(p, "referral_no"), num(p, "amount"), Double::sum);
            if (has(p, "marketer")) paidByMarketer.merge(k(p, "marketer"), num(p, "amount"), Double::sum);
        }
        Map<String, double[]> byMarketer = new HashMap<>(); // referrals, closed, agreed on closed
        for (Map<String, Object> r : rows("Auto_Marketer_Referrals")) {
            if (!has(r, "marketer")) continue;
            double paid = paidByReferral.getOrDefault(k(r, "referral_no"), 0d);
            boolean closed = str(r, "status").startsWith("Closed");
            r.put("paid", round2(paid));
            r.put("balance", round2(closed ? num(r, "commission_agreed") - paid : 0));
            double[] x = byMarketer.computeIfAbsent(k(r, "marketer"), q -> new double[3]);
            x[0]++;
            if (closed) { x[1]++; x[2] += num(r, "commission_agreed"); }
        }
        for (Map<String, Object> m : rows("Auto_Marketers")) {
            if (!has(m, "name")) continue;
            double[] x = byMarketer.getOrDefault(k(m, "name"), new double[3]);
            double paid = paidByMarketer.getOrDefault(k(m, "name"), 0d);
            m.put("referrals", (long) x[0]);
            m.put("closed", (long) x[1]);
            m.put("commission_agreed", round2(x[2]));
            m.put("paid", round2(paid));
            m.put("balance_owed", round2(x[2] - paid));
        }
    }

    /** Automobile payroll, worked out as the solar Payroll tab: gross and net pay, and each employee's totals this year. */
    private void payroll() {
        Map<String, Map<String, Object>> emp = new HashMap<>();
        for (Map<String, Object> e : rows("Auto_Employees")) if (has(e, "full_name")) emp.put(k(e, "full_name"), e);
        int year = (int) setting("reportingYear", today.getYear());
        Map<String, double[]> totals = new HashMap<>();
        for (Map<String, Object> r : rows("Auto_Payroll")) {
            if (!has(r, "employee")) continue;
            Map<String, Object> e = emp.get(k(r, "employee"));
            r.put("employee_id", e == null ? "" : str(e, "employee_id"));
            double basic = has(r, "basic_salary_override") ? num(r, "basic_salary_override") : e == null ? 0 : num(e, "monthly_basic_salary");
            double gross = basic + num(r, "allowances") + num(r, "overtime") + num(r, "bonus");
            double net = gross - num(r, "paye_tax") - num(r, "employee_pension") - num(r, "other_deductions");
            r.put("basic_salary_used", round2(basic));
            r.put("gross_pay", round2(gross));
            r.put("net_pay", round2(net));
            LocalDate m = date(r, "pay_month_any_date_in_month");
            if (m != null && m.getYear() == year) {
                double[] t = totals.computeIfAbsent(k(r, "employee"), q -> new double[2]);
                t[0] += gross; t[1] += net;
            }
        }
        for (Map<String, Object> e : rows("Auto_Employees")) {
            if (!has(e, "full_name")) continue;
            double[] t = totals.getOrDefault(k(e, "full_name"), new double[2]);
            e.put("gross_pay_this_year", round2(t[0]));
            e.put("net_pay_this_year", round2(t[1]));
        }
    }

    private void clientLoans() {
        Map<String, Map<String, Object>> loansBy = index(rows("Auto_Client_Loans"), "loan_no");
        Map<String, Double> repaid = new HashMap<>();
        for (Map<String, Object> p : rows("Auto_Client_Payments"))
            if (has(p, "loan_no")) repaid.merge(k(p, "loan_no"), num(p, "loan_repayment"), Double::sum);
        for (Map<String, Object> p : rows("Auto_Client_Loan_Repayments")) {
            if (!has(p, "loan_no")) continue;
            repaid.merge(k(p, "loan_no"), num(p, "amount"), Double::sum);
            Map<String, Object> l = loansBy.get(k(p, "loan_no"));
            p.put("client", l == null ? "Loan not found" : str(l, "client"));
        }
        for (Map<String, Object> l : rows("Auto_Client_Loans")) {
            if (!has(l, "loan_no")) continue;
            double total = round2(num(l, "amount") * (1 + num(l, "charge_pct"))), back = repaid.getOrDefault(k(l, "loan_no"), 0d);
            double bal = round2(total - back);
            LocalDate first = date(l, "first_repayment_month");
            double expected = 0;
            if (first != null && num(l, "monthly_instalment") > 0) {
                // each instalment falls due at the end of its month, so the current month counts only on its last day
                java.time.YearMonth due = java.time.YearMonth.from(today);
                if (today.getDayOfMonth() < due.lengthOfMonth()) due = due.minusMonths(1);
                long months = ChronoUnit.MONTHS.between(java.time.YearMonth.from(first), due) + 1;
                if (months > 0) expected = Math.min(total, months * num(l, "monthly_instalment"));
            }
            double behind = Math.max(0, round2(expected - back));
            l.put("total_due", total);
            l.put("repaid", round2(back));
            l.put("balance", bal);
            l.put("expected_by_now", round2(expected));
            l.put("arrears", behind);
            l.put("status", total > 0 && bal <= 0 ? "Recovered" : behind > 0 ? "Behind" : "Open");
        }
        for (Map<String, Object> st : rows("Auto_Client_Statements")) {
            LocalDate m = date(st, "month");
            if (m == null || !has(st, "client")) continue;
            ClientStatement.Result r = ClientStatement.compute(d, str(st, "client"), java.time.YearMonth.from(m));
            st.put("owed_to_client", round2(r.closing));
            st.put("loan_balance", round2(r.loanClosing));
            st.put("status", yes(st, "sent") ? "Sent" : "Ready to send");
        }
    }

    /** "2007 Toyota Camry - VIN 4T1..." */
    static String carDescription(Map<String, Object> v) {
        return vehicleName(v) + (has(v, "vin") ? " - VIN " + str(v, "vin") : "");
    }

    /** "November 2026" for a date; the typed text otherwise. */
    static String monthLabel(String s) {
        if (s.length() >= 10 && s.charAt(4) == '-') {
            try {
                LocalDate d = LocalDate.parse(s.substring(0, 10));
                return d.getMonth().getDisplayName(TextStyle.FULL, Locale.ENGLISH) + " " + d.getYear();
            } catch (Exception ignored) { }
        }
        return s;
    }

    /**
     * The operator pays on a set day each month (Payment Due Day; the start date's day when blank). Works out the next
     * due date, how much of what fell due by today is unpaid, and since which due date. Paused and ended cars get no
     * next due date; their unpaid past dues still show.
     */
    static void dueDates(Map<String, Object> f, LocalDate start, LocalDate end, LocalDate today, double collected) {
        f.put("next_due_date", null);
        f.put("overdue_amount", 0d);
        f.put("overdue_since", null);
        double rate = num(f, "monthly_rate_from_vendor");
        if (start == null || rate <= 0) return;
        int day = (int) num(f, "payment_due_day");
        if (day < 1 || day > 31) day = start.getDayOfMonth();
        java.util.List<LocalDate> passed = new java.util.ArrayList<>();
        LocalDate next = null;
        java.time.YearMonth m = java.time.YearMonth.from(start);
        for (int i = 0; i < 600; i++, m = m.plusMonths(1)) {
            LocalDate due = m.atDay(Math.min(day, m.lengthOfMonth()));
            if (due.isBefore(start)) continue;
            if (end != null && due.isAfter(end)) break;
            if (due.isAfter(today)) { next = due; break; }
            passed.add(due);
        }
        boolean active = "Active".equalsIgnoreCase(str(f, "status")) || str(f, "status").isEmpty();
        if (active) f.put("next_due_date", next == null ? null : next.toString());
        double owed = passed.size() * rate - collected;
        if (owed > 0.5) {
            int covered = (int) Math.floor((collected + 0.5) / rate);
            f.put("overdue_amount", round2(owed));
            f.put("overdue_since", passed.get(Math.min(covered, passed.size() - 1)).toString());
        }
    }


    /** A fleet car the company owns itself (its owner is recorded as "Empire"): its fleet income is all the company's. */
    public static boolean companyCar(Map<String, Object> f) {
        if (f == null) return false;
        String o = String.valueOf(f.getOrDefault("client_car_owner", "")).trim().toLowerCase(Locale.ROOT);
        return o.equals("empire") || o.startsWith("empire international") || o.equals("empire (company)");
    }
}
