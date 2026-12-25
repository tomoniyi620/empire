package com.empire.investments.ops;

import com.empire.investments.model.User;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.*;

import static com.empire.investments.ops.OpsCalculator.*;

/**
 * The workbook's report tabs (Receivables, Past_Due_Loans, Profitability, VAT_Summary, VAT_Register,
 * Revenue_by_Employee, Revenue_by_Marketer, Repayment_Schedule), worked out from the same rows the
 * app's tabs use and following the workbook formulas.
 *
 * Every report comes back in one shape the app can draw and print:
 * { id, title, note, params, blocks: [ {type:"kv", title, items:[{label,value,type}]},
 *                                      {type:"table", title, columns:[{key,label,type}], rows:[...], total:{...}} ] }
 */
@Component
public class OpsReports {

    private static final ZoneId LAGOS = ZoneId.of("Africa/Lagos");

    /** Report id → title, and who may open it (the department files that carry the tab; admins see all). */
    record Def(String id, String title, String group, Set<String> depts) {}

    static final List<Def> DEFS = List.of(
            new Def("receivables", "Receivables (financed sales)", "Money", Set.of("FINANCE")),
            new Def("past_due_loans", "Past due loans", "Money", Set.of("FINANCE")),
            new Def("repayment_schedule", "Repayment schedule", "Money", Set.of("FINANCE")),
            new Def("payments_out", "Who we paid (marketers, technicians, staff, suppliers)", "Money", Set.of("FINANCE", "AUTO_FINANCE")),
            new Def("vat_summary", "VAT summary by month", "VAT", Set.of("FINANCE")),
            new Def("vat_register", "VAT register", "VAT", Set.of("FINANCE")),
            new Def("profitability", "Profitability", "Company (admins only)", Set.of()),
            new Def("revenue_by_employee", "Revenue by employee", "Company (admins only)", Set.of()),
            new Def("revenue_by_marketer", "Revenue by marketer", "Company (admins only)", Set.of()),
            new Def("company_performance", "Company performance (Accounts 2026)", "Company (admins only)", Set.of()),
            new Def("business_insights", "Business insights and projections", "Company (admins only)", Set.of()),
            new Def("staff_checkin", "Staff check-in: who is working (last 30 days)", "Company (admins only)", Set.of()),
            new Def("follow_ups", "Follow-ups due: leads, quotes, prospects and maintenance", "Sales", Set.of("SALES", "OPERATIONS")),
            new Def("training_videos", "Training videos: who has watched", "Company (admins only)", Set.of()),
            new Def("payroll", "Payroll (both businesses)", "Payroll", Set.of()),
            new Def("warranty", "Warranty report", "Warranty", Set.of("OPERATIONS", "SALES", "FINANCE")),
            new Def("shutdown_boxes", "Shutdown boxes", "Shutdown boxes", Set.of("OPERATIONS", "FINANCE")),
            new Def("lessons_learnt", "Lessons learnt: missed leads, lost quotes and sales", "Sales", Set.of("SALES", "FINANCE", "OPERATIONS")),
            new Def("people", "Customers, technicians, marketers and suppliers", "People", Set.of("SALES", "FINANCE", "OPERATIONS")),
            new Def("auto_dashboard", "Automobile dashboard", "Automobile", Set.of("AUTOMOBILE", "AUTO_SALES", "AUTO_FINANCE", "AUTO_OPERATIONS")),
            new Def("auto_profitability", "Automobile profitability", "Automobile (admins only)", Set.of()),
            new Def("auto_vat", "Automobile VAT", "Automobile", Set.of("AUTOMOBILE", "AUTO_FINANCE")),
            new Def("auto_loan_schedule", "Loan schedule", "Automobile (admins only)", Set.of()),
            new Def("auto_client_statement", "Client statement", "Automobile", Set.of("AUTOMOBILE", "AUTO_FINANCE", "AUTO_OPERATIONS")),
            new Def("auto_people", "People: customers, fleet clients, vendors, suppliers and marketers", "Automobile",
                    Set.of("AUTOMOBILE", "AUTO_SALES", "AUTO_FINANCE", "AUTO_OPERATIONS")));

    /** Automobile dashboard parts kept to admins: profit, spending and the company's own bank loans. */
    static final Set<String> AUTO_ADMIN_BLOCKS = Set.of("Sales and profit", "Cash spent", "Loans");

    private final OpsService service;
    private final OpsAccess access;
    /** Portal logins, for the Shutdown boxes report (absent in tests). */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.empire.investments.repository.UserRepository users;
    /** Who has watched the training videos (absent in tests). */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.empire.investments.training.TrainingTracker training;
    /** The audit log, for the staff check-in (absent in tests). */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.empire.investments.audit.AuditRepository audits;

    public OpsReports(OpsService service, OpsAccess access) {
        this.service = service;
        this.access = access;
    }

    public List<Map<String, Object>> list(User user) {
        List<Map<String, Object>> out = new ArrayList<>();
        boolean accounts = !access.isAdmin(user) && access.isAccounts(user);
        for (Def d : DEFS) if (allowed(user, d))
            out.add(Map.of("id", d.id(), "title", d.title(), "group", accounts ? d.group().replace(" (admins only)", "") : d.group()));
        return out;
    }

    private boolean allowed(User user, Def d) {
        if (access.isAdmin(user)) return true;
        // payroll goes to Accounts and Audit only when admins hand it payroll (Settings); every other money report always
        if ("payroll".equals(d.id())) return access.isAccounts(user) && access.accountsPayroll();
        if (access.isAccounts(user)) return true;
        for (User.Department dep : user.departments()) if (d.depts().contains(dep.name())) return true;
        return false;
    }

    /** A fleet client's own monthly statement, for the client portal: without the list of other clients. */
    public Map<String, Object> clientStatementFor(String client, String month) {
        Map<String, Object> r = AutoReports.clientStatement(new Ctx(service.computedAll(), service.settings(), LocalDate.now(LAGOS)), client, month);
        r.remove("params");
        return r;
    }

    public Map<String, Object> build(String id, Map<String, String> params, User user) {
        Def def = DEFS.stream().filter(d -> d.id().equals(id)).findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown report: " + id));
        if (!allowed(user, def)) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "No access to " + def.title());
        Map<String, Object> r = "training_videos".equals(id) && training != null ? training.report()
                : "people".equals(id) || "auto_people".equals(id)
                ? PeopleReports.build(new Ctx(service.booksData(), service.settings(), LocalDate.now(LAGOS)), peopleLogins(), "auto_people".equals(id))
                : "payments_out".equals(id)
                ? PaymentsOutReport.build(new Ctx(service.booksData(), service.settings(), LocalDate.now(LAGOS)), params.getOrDefault("period", ""),
                        access.isAdmin(user) || (access.isAccounts(user) && access.accountsPayroll()),
                        access.isAdmin(user) || access.isAccounts(user))
                : "shutdown_boxes".equals(id)
                ? shutdownBoxes(new Ctx(service.booksData(), service.settings(), LocalDate.now(LAGOS)),
                        new Ctx(service.computedAll(), service.settings(), LocalDate.now(LAGOS)), portalLogins())
                : build(id, params, extras(id, new Ctx(service.booksData(), service.settings(), LocalDate.now(LAGOS))));
        r.putIfAbsent("title", def.title());
        if ("auto_dashboard".equals(id) && !access.isAdmin(user) && !access.isAccounts(user) && r.get("blocks") instanceof List<?> blocks)
            blocks.removeIf(b -> b instanceof Map<?, ?> m && AUTO_ADMIN_BLOCKS.contains(String.valueOf(m.get("title"))));
        return r;
    }

    /** Works out one report from already-calculated rows (also used by the tests). */
    Map<String, Object> build(String id, Map<String, String> params, Ctx c) {
        Map<String, Object> r = switch (id) {
            case "receivables" -> receivables(c);
            case "past_due_loans" -> pastDue(c);
            case "repayment_schedule" -> repaymentSchedule(c, params.getOrDefault("sale", ""));
            case "payments_out" -> PaymentsOutReport.build(c, params.getOrDefault("period", ""), true, true);
            case "vat_summary" -> vatSummary(c);
            case "vat_register" -> vatRegister(c);
            case "profitability" -> profitability(c);
            case "revenue_by_employee" -> revenueByEmployee(c);
            case "revenue_by_marketer" -> revenueByMarketer(c);
            case "company_performance" -> companyPerformance(c);
            case "business_insights" -> insights(c);
            case "staff_checkin" -> StaffCheckIn.build(c);
            case "follow_ups" -> FollowUps.build(c);
            case "payroll" -> payroll(c);
            case "warranty" -> warranty(c);
            case "shutdown_boxes" -> shutdownBoxes(c, null, Map.of());
            case "people" -> PeopleReports.build(c, Map.of(), false);
            case "lessons_learnt" -> LessonsReport.build(c);
            case "auto_people" -> PeopleReports.build(c, Map.of(), true);
            case "auto_dashboard" -> AutoReports.dashboard(c);
            case "auto_profitability" -> AutoReports.profitability(c);
            case "auto_vat" -> AutoReports.vatReport(c);
            case "auto_loan_schedule" -> AutoReports.loanSchedule(c, params.getOrDefault("loan", ""));
            case "auto_client_statement" -> AutoReports.clientStatement(c, params.getOrDefault("client", ""), params.getOrDefault("month", ""));
            default -> throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown report: " + id);
        };
        r.put("id", id);
        r.put("asOf", c.today.toString());
        return r;
    }

    // ------------------------------------------------------------------ shared data

    static final class Ctx {
        final Map<String, List<Map<String, Object>>> d;
        final JsonNode settings;
        final LocalDate today;
        /** The standard packages (name, bomKey, installCost...), for the competitiveness figures; null in some tests. */
        JsonNode packages;
        /** What each user did in the app (sign-ins, changes), for the staff check-in; empty in tests. */
        List<com.empire.investments.audit.AuditEntry> audit = List.of();
        /** Usernames of active staff and admins: username to full name and departments, for the staff check-in. */
        Map<String, String[]> staff = Map.of();

        Ctx(Map<String, List<Map<String, Object>>> d, JsonNode settings, LocalDate today) {
            this.d = d;
            this.settings = settings;
            this.today = today;
        }

        List<Map<String, Object>> rows(String s) { return d.getOrDefault(s, List.of()); }

        double set(String k, double dflt) {
            JsonNode n = settings.get(k);
            if (n == null || n.isNull()) return dflt;
            if (n.isNumber()) return n.asDouble();
            try { return Double.parseDouble(n.asText()); } catch (NumberFormatException e) { return dflt; }
        }

        int year() { return (int) set("reportingYear", today.getYear()); }
    }

    // ------------------------------------------------------------------ helpers for report JSON

    static Map<String, Object> report(String title, String note) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("title", title);
        r.put("note", note);
        r.put("blocks", new ArrayList<Map<String, Object>>());
        return r;
    }

    @SuppressWarnings("unchecked")
    static List<Map<String, Object>> blocks(Map<String, Object> r) {
        return (List<Map<String, Object>>) r.get("blocks");
    }

    static Map<String, Object> col(String key, String label, String type) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("key", key);
        m.put("label", label);
        m.put("type", type);
        return m;
    }

    static Map<String, Object> table(String title, List<Map<String, Object>> cols, List<Map<String, Object>> rows,
                                             Map<String, Object> total) {
        Map<String, Object> t = new LinkedHashMap<>();
        t.put("type", "table");
        t.put("title", title);
        t.put("columns", cols);
        t.put("rows", rows);
        if (total != null) t.put("total", total);
        return t;
    }

    static Map<String, Object> kv(String title, Object... labelValueType) {
        List<Map<String, Object>> items = new ArrayList<>();
        for (int i = 0; i + 2 < labelValueType.length; i += 3) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("label", labelValueType[i]);
            m.put("value", labelValueType[i + 1]);
            m.put("type", labelValueType[i + 2]);
            items.add(m);
        }
        Map<String, Object> b = new LinkedHashMap<>();
        b.put("type", "kv");
        b.put("title", title);
        b.put("items", items);
        return b;
    }

    static Map<String, Object> row(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i + 1 < kv.length; i += 2) m.put(String.valueOf(kv[i]), kv[i + 1]);
        return m;
    }

    static String iso(LocalDate d) { return d == null ? "" : d.toString(); }

    public static String naira(double v) { return "\u20A6" + String.format(Locale.ENGLISH, "%,.0f", v); }

    static String pctText(double v) {
        return new java.math.BigDecimal(v * 100).setScale(1, java.math.RoundingMode.HALF_UP).stripTrailingZeros().toPlainString() + "%";
    }

    /** Excel DATEDIF(start, end, "m"): whole months from start to end. */
    static int datedifMonths(LocalDate start, LocalDate end) {
        int m = (end.getYear() - start.getYear()) * 12 + end.getMonthValue() - start.getMonthValue();
        if (end.getDayOfMonth() < start.getDayOfMonth()) m--;
        return Math.max(0, m);
    }

    private static boolean cancelled(Map<String, Object> sale) {
        return "Cancelled".equalsIgnoreCase(str(sale, "status"));
    }

    private static boolean inMonth(LocalDate d, int year, int month) {
        return d != null && d.getYear() == year && d.getMonthValue() == month;
    }

    private static String ym(LocalDate d) {
        return d == null ? "" : String.format("%d-%02d", d.getYear(), d.getMonthValue());
    }

    /** Instalment payments of one sale, as (date, cumulative instalments paid up to that payment). */
    private static List<Object[]> instalmentHistory(Ctx c, String saleId) {
        List<Object[]> out = new ArrayList<>();
        for (Map<String, Object> p : c.rows("Payments")) {
            if (OpsCalculator.voided(p) || !saleId.equalsIgnoreCase(str(p, "sale_id"))) continue;
            if (!"Instalment".equalsIgnoreCase(str(p, "payment_type"))) continue;
            LocalDate dt = date(p, "date");
            if (dt == null) continue;
            out.add(new Object[]{dt, num(p, "instalments_paid_to_date_this_sale")});
        }
        return out;
    }

    /** Earliest payment date by which cumulative instalments reached the amount (workbook MINIFS on Payments M). */
    private static LocalDate paidOffOn(List<Object[]> history, double cumulativeNeeded) {
        LocalDate best = null;
        for (Object[] h : history)
            if ((double) h[1] >= cumulativeNeeded && (best == null || ((LocalDate) h[0]).isBefore(best))) best = (LocalDate) h[0];
        return best;
    }

    private static double paymentsOfType(Ctx c, String saleId, String type) {
        double s = 0;
        for (Map<String, Object> p : c.rows("Payments"))
            if (!OpsCalculator.voided(p) && saleId.equalsIgnoreCase(str(p, "sale_id")) && type.equalsIgnoreCase(str(p, "payment_type"))) s += num(p, "amount");
        return s;
    }

    // ------------------------------------------------------------------ Receivables

    /** One Receivables row per financed sale, as on the Receivables tab. */
    private List<Map<String, Object>> receivableRows(Ctx c) {
        int grace = (int) c.set("graceDays", 2);
        int defInst = (int) c.set("defaultInstalments", 3), defDays = (int) c.set("defaultDays", 90);
        double chargePct = c.set("defaultChargePct", 0.01);
        LocalDate asOf = c.today.minusDays(grace);
        List<Map<String, Object>> out = new ArrayList<>();
        for (Map<String, Object> s : c.rows("Sales")) {
            String id = str(s, "sale_id");
            if (id.isEmpty() || !"Financed".equalsIgnoreCase(str(s, "sale_type"))) continue;
            double inst = num(s, "monthly_instalment");
            int term = (int) num(s, "term_used_months");
            LocalDate first = date(s, "first_instalment_date");
            Integer due = first == null ? null : asOf.isBefore(first) ? 0 : Math.min(term, datedifMonths(first, asOf) + 1);
            double paid = paymentsOfType(c, id, "Instalment");
            Double arrears = due == null ? null : Math.max(0, due * inst - paid);
            Integer behind = due == null ? null : inst == 0 ? 0 : (int) Math.ceil(arrears / inst - 1e-9);
            double remaining = Math.max(0, inst * term - paid);
            String status = remaining <= 10 ? "Settled" : first == null ? "No start date" : arrears > 0 ? "OVERDUE" : "Current";
            LocalDate next = first == null || remaining <= 10 ? null : first.plusMonths(Math.min(term, due == null ? 0 : due));
            LocalDate oldest = "OVERDUE".equals(status) && due != null ? first.plusMonths(due - behind) : null;
            Long dpd = oldest == null ? null : Math.max(0, ChronoUnit.DAYS.between(oldest, c.today));
            String loanStatus = "OVERDUE".equals(status)
                    ? (behind >= defInst || (dpd != null && dpd >= defDays) ? "Default" : "Past Due") : status;
            double charges = 0;
            if (inst != 0 && first != null) {
                List<Object[]> hist = instalmentHistory(c, id);
                for (int n = 1; n <= term; n++) {
                    LocalDate paidOn = paidOffOn(hist, n * inst - 10);
                    long late = ChronoUnit.DAYS.between(first.plusMonths(n - 1), paidOn == null ? c.today : paidOn);
                    charges += round0(chargePct * inst * Math.max(0, late));
                }
            }
            double chargesPaid = paymentsOfType(c, id, "Default charge");
            double chargesOwed = Math.max(0, charges - chargesPaid);
            out.add(row("sale_id", id, "customer", str(s, "customer"), "package", str(s, "package"),
                    "amount_financed", num(s, "amount_financed"), "monthly_instalment", inst, "term", term,
                    "first_instalment_date", iso(first), "instalments_due", due == null ? "" : due,
                    "amount_due", due == null ? "" : due * inst, "instalments_paid", paid,
                    "arrears", arrears == null ? "" : arrears, "instalments_behind", behind == null ? "" : behind,
                    "remaining", remaining, "status", status, "next_due_date", iso(next),
                    "oldest_missed_due_date", iso(oldest), "days_past_due", dpd == null ? "" : dpd,
                    "loan_status", loanStatus, "charges_accrued", charges, "charges_paid", chargesPaid,
                    "charges_owed", chargesOwed, "to_pay_now", (arrears == null ? 0 : arrears) + chargesOwed,
                    "marketer", str(s, "referred_by_marketer"), "sales_employee", str(s, "employee_credited")));
        }
        return out;
    }

    private Map<String, Object> receivables(Ctx c) {
        Map<String, Object> r = report("Receivables (financed sales)",
                "Calculated from Sales and Payments. A sale shows OVERDUE when instalments due (after the "
                        + (int) c.set("graceDays", 2) + "-day grace period) are more than instalments paid. Default charges are "
                        + pct(c.set("defaultChargePct", 0.01)) + " a day of each missed instalment, from the day after it was due.");
        List<Map<String, Object>> rows = receivableRows(c);
        double arrears = 0, remaining = 0, owed = 0, toPay = 0;
        int overdue = 0;
        for (Map<String, Object> x : rows) {
            arrears += num(x, "arrears");
            remaining += num(x, "remaining");
            owed += num(x, "charges_owed");
            toPay += num(x, "to_pay_now");
            if ("OVERDUE".equals(x.get("status"))) overdue++;
        }
        blocks(r).add(kv("Totals", "Financed sales", rows.size(), "number", "Overdue", overdue, "number",
                "Arrears", arrears, "money", "Remaining instalments", remaining, "money",
                "Default charges owed", owed, "money", "To pay now (arrears + charges)", toPay, "money"));
        blocks(r).add(table("Financed sales", List.of(
                col("sale_id", "Sale ID", "text"), col("customer", "Customer", "text"), col("package", "Package", "text"),
                col("amount_financed", "Amount financed", "money"), col("monthly_instalment", "Monthly instalment", "money"),
                col("term", "Term (months)", "number"), col("first_instalment_date", "First instalment", "date"),
                col("instalments_due", "Instalments due", "number"), col("amount_due", "Amount due to date", "money"),
                col("instalments_paid", "Instalments paid", "money"), col("arrears", "Arrears", "money"),
                col("instalments_behind", "Instalments behind", "number"), col("remaining", "Remaining instalments", "money"),
                col("status", "Status", "status"), col("next_due_date", "Next due date", "date"),
                col("oldest_missed_due_date", "Oldest missed due date", "date"), col("days_past_due", "Days past due", "number"),
                col("loan_status", "Loan status", "status"), col("charges_accrued", "Default charges accrued", "money"),
                col("charges_paid", "Default charges paid", "money"), col("charges_owed", "Default charges owed", "money"),
                col("to_pay_now", "To pay now", "money")), rows,
                row("sale_id", "Total", "arrears", arrears, "remaining", remaining, "charges_owed", owed, "to_pay_now", toPay)));
        return r;
    }

    private static String pct(double v) {
        double p = v * 100;
        return (p == Math.rint(p) ? String.valueOf((long) p) : String.valueOf(round2(p))) + "%";
    }

    // ------------------------------------------------------------------ Past due loans

    private Map<String, Object> pastDue(Ctx c) {
        int defInst = (int) c.set("defaultInstalments", 3), defDays = (int) c.set("defaultDays", 90);
        Map<String, Object> r = report("Past due loans",
                "Financed sales that are behind on instalments, from Receivables. Past Due = 1 or more instalments behind. "
                        + "Default = " + defInst + " instalments behind or " + defDays + " days past due (change in Settings).");
        List<Map<String, Object>> rec = receivableRows(c);
        Map<String, Map<String, Object>> customers = new HashMap<>();
        for (Map<String, Object> cu : c.rows("Customers")) customers.putIfAbsent(str(cu, "full_name").toLowerCase(Locale.ROOT), cu);
        List<Map<String, Object>> summary = new ArrayList<>(), list = new ArrayList<>();
        int totalN = 0;
        double ta = 0, tr = 0, tc = 0;
        for (String st : List.of("Past Due", "Default")) {
            int n = 0;
            double a = 0, rem = 0, ch = 0;
            for (Map<String, Object> x : rec)
                if (st.equals(x.get("loan_status"))) { n++; a += num(x, "arrears"); rem += num(x, "remaining"); ch += num(x, "charges_owed"); }
            summary.add(row("loan_status", st, "accounts", n, "arrears", a, "remaining", rem, "charges_owed", ch));
            totalN += n; ta += a; tr += rem; tc += ch;
        }
        long active = rec.stream().filter(x -> "Current".equals(x.get("status")) || "OVERDUE".equals(x.get("status"))).count();
        blocks(r).add(table("Summary", List.of(col("loan_status", "Loan status", "status"), col("accounts", "Accounts", "number"),
                        col("arrears", "Arrears", "money"), col("remaining", "Remaining instalments", "money"),
                        col("charges_owed", "Default charges owed", "money")), summary,
                row("loan_status", "Total", "accounts", totalN, "arrears", ta, "remaining", tr, "charges_owed", tc)));
        blocks(r).add(kv("", "Share of active loans that are past due or in default", active == 0 ? 0 : (double) totalN / active, "percent"));
        for (Map<String, Object> x : rec) {
            if (!"Past Due".equals(x.get("loan_status")) && !"Default".equals(x.get("loan_status"))) continue;
            Map<String, Object> cu = customers.get(str(x, "customer").toLowerCase(Locale.ROOT));
            list.add(row("sale_id", x.get("sale_id"), "customer", x.get("customer"), "phone", cu == null ? "" : str(cu, "phone"),
                    "package", x.get("package"), "loan_status", x.get("loan_status"), "instalments_behind", x.get("instalments_behind"),
                    "arrears", x.get("arrears"), "days_past_due", x.get("days_past_due"), "oldest_missed_due_date", x.get("oldest_missed_due_date"),
                    "monthly_instalment", x.get("monthly_instalment"), "remaining", x.get("remaining"), "marketer", x.get("marketer"),
                    "sales_employee", x.get("sales_employee"), "charges_owed", x.get("charges_owed"), "to_pay_now", x.get("to_pay_now")));
        }
        blocks(r).add(table("Accounts to chase", List.of(col("sale_id", "Sale ID", "text"), col("customer", "Customer", "text"),
                col("phone", "Phone", "text"), col("package", "Package", "text"), col("loan_status", "Loan status", "status"),
                col("instalments_behind", "Instalments behind", "number"), col("arrears", "Arrears", "money"),
                col("days_past_due", "Days past due", "number"), col("oldest_missed_due_date", "Oldest missed due date", "date"),
                col("monthly_instalment", "Monthly instalment", "money"), col("remaining", "Remaining instalments", "money"),
                col("marketer", "Marketer", "text"), col("sales_employee", "Sales employee", "text"),
                col("charges_owed", "Default charges owed", "money"), col("to_pay_now", "To pay now", "money")), list, null));
        return r;
    }

    // ------------------------------------------------------------------ Warranty

    /** Cover on installed items (Warranty Register) and Solarcare plans: what is ending, what has ended, open claims. */
    /**
     * Every shutdown box: the account it is on (customer, sale, work order), its status, whether the home should have
     * power, what the box last said, and payment standing. Also boxes that need attention and accounts with more than one.
     */
    /** Customer name (lower case) to their portal username(s), for the Shutdown boxes report. */
    /** Every active portal login, by role and the name it goes by in that role's tab. */
    /** A report for the app itself (the monthly staff check-in message), with no user to check. */
    public Map<String, Object> forSystem(String id) {
        Map<String, Object> r = build(id, Map.of(), extras(id, new Ctx(service.booksData(), service.settings(), LocalDate.now(LAGOS))));
        DEFS.stream().filter(d -> d.id().equals(id)).findFirst().ifPresent(d -> r.putIfAbsent("title", d.title()));
        return r;
    }

    /** Today's follow-ups for each person named on the records ("" = not assigned), for the morning reminder. */
    public Map<String, Integer> followUpsByPerson() {
        return FollowUps.byPerson(new Ctx(service.booksData(), service.settings(), LocalDate.now(LAGOS)));
    }

    /** Adds what some reports need beyond the rows: the packages, and for the staff check-in the audit log and staff. */
    private Ctx extras(String id, Ctx c) {
        c.packages = service.packages();
        if ("staff_checkin".equals(id) && audits != null && users != null) {
            java.time.LocalDateTime from = c.today.minusDays(StaffCheckIn.DAYS * 2L).atStartOfDay();
            c.audit = audits.findByAtGreaterThanEqual(from);
            Map<String, String[]> staff = new LinkedHashMap<>();
            for (User u : users.findAll()) {
                if (!u.isActive() || u.getMergedInto() != null) continue;
                User.Role role = u.getRole();
                if (role != User.Role.STAFF && role != User.Role.ADMIN && role != User.Role.SUPER_ADMIN) continue;
                String depts = role == User.Role.STAFF ? String.join(", ", u.departments().stream().map(Enum::name).toList()) : "Admin";
                staff.put(u.getUsername(), new String[] {u.getFullName() == null ? "" : u.getFullName().trim(), depts});
            }
            c.staff = staff;
        }
        return c;
    }

    private Map<String, List<PeopleReports.Login>> peopleLogins() {
        Map<String, List<PeopleReports.Login>> out = new HashMap<>();
        if (users == null) return out;
        for (User u : users.findAll()) {
            if (u.getMergedInto() != null || !u.isActive()) continue;
            PeopleReports.Login l = new PeopleReports.Login(u.getUsername(), u.getLastLoginAt(), Boolean.TRUE.equals(u.getMustChangePassword()));
            for (User.Role role : u.portalRoles())
                for (String n : u.namesFor(role)) out.computeIfAbsent(PeopleReports.key(role, n), k -> new ArrayList<>()).add(l);
        }
        return out;
    }

    private Map<String, String> portalLogins() {
        Map<String, String> out = new HashMap<>();
        if (users == null) return out;
        for (com.empire.investments.model.User u : users.findAll()) {
            if (u.getMergedInto() != null || !u.isActive() || !u.portalRoles().contains(User.Role.CUSTOMER)) continue;
            for (String n : u.namesFor(User.Role.CUSTOMER)) out.merge(n.toLowerCase(Locale.ROOT), u.getUsername(), (a, b) -> a + ", " + b);
        }
        return out;
    }

    /** One box as the Shutdown boxes report lists it. */
    private static Map<String, Object> boxLine(Map<String, Object> b, Map<String, Map<String, Object>> sales,
                                               Map<String, Map<String, Object>> customers, Map<String, String> logins) {
        String st = str(b, "status"), saleId = str(b, "sale_id");
        Map<String, Object> sale = saleId.isEmpty() ? null : sales.get(saleId.toUpperCase(Locale.ROOT));
        String customer = !str(b, "customer").isEmpty() ? str(b, "customer") : sale == null ? "" : str(sale, "customer");
        Map<String, Object> cust = customers.get(customer.toLowerCase(Locale.ROOT));
        boolean inUse = "Installed".equalsIgnoreCase(st);
        return row("box_id", str(b, "box_id"), "box_serial", str(b, "box_serial"), "sim_iccid", str(b, "sim_iccid"),
                "sim_number", str(b, "sim_number"), "customer", customer, "customer_id", str(b, "customer_id"),
                "phone", cust == null ? "" : str(cust, "phone"), "portal_login", logins.getOrDefault(customer.toLowerCase(Locale.ROOT), customer.isEmpty() ? "" : "No login"),
                "sale_id", saleId, "package", sale == null ? "" : str(sale, "package"),
                "sale_type", sale == null ? "" : str(sale, "sale_type"), "sale_status", sale == null ? "" : str(sale, "status"),
                "wo_no", str(b, "wo_no"), "installed_on", str(b, "installed_on"), "status", st, "power", inUse ? str(b, "power") : "Not in use",
                "box_state", str(b, "box_state"), "last_box_reply", str(b, "last_box_reply"), "last_reply_at", str(b, "last_reply_at"),
                "setup_stage", str(b, "setup_stage"), "paid_until", str(b, "paid_until"), "next_due_date", str(b, "next_due_date"),
                "instalments_behind", b.getOrDefault("instalments_behind", ""), "arrears", b.getOrDefault("arrears", ""),
                "override_until", str(b, "override_until"), "override_by", str(b, "override_by"),
                "field_hold", holdText(b), "state_alert", str(b, "state_alert"),
                "check", str(b, "check"), "send_error", str(b, "send_error"), "notes", str(b, "notes"));
    }

    private static String holdText(Map<String, Object> b) {
        if (str(b, "field_hold_until").isEmpty()) return "";
        String wo = str(b, "field_hold_wo"), by = str(b, "field_hold_by");
        if ("Locked OFF by the office".equals(wo)) return "Locked OFF by " + by + " until someone turns it on";
        if ("Set by the office".equals(wo)) return "Held by hand by " + by + " until " + str(b, "field_hold_until");
        return "Field test by " + by + " until " + str(b, "field_hold_until");
    }

    private static Map<String, Map<String, Object>> byUpper(List<Map<String, Object>> rows, String col, boolean lower) {
        Map<String, Map<String, Object>> m = new HashMap<>();
        for (Map<String, Object> x : rows) m.put(lower ? str(x, col).toLowerCase(Locale.ROOT) : str(x, col).toUpperCase(Locale.ROOT), x);
        return m;
    }

    /** test: all the data, test accounts included (their boxes are listed apart, outside the totals); null leaves them out. */
    private Map<String, Object> shutdownBoxes(Ctx c, Ctx test, Map<String, String> logins) {
        Map<String, Object> r = report("Shutdown boxes",
                "From Shutdown Boxes, Sales, Customers and Payments. \"Should be\" follows the sale's confirmed instalments (after the "
                        + (int) c.set("graceDays", 2) + "-day grace period); \"Box says\" is the box's own last report. All the boxes on one sale "
                        + "switch together. Only an admin can add, remove or move a box.");
        Map<String, Map<String, Object>> sales = byUpper(c.rows("Sales"), "sale_id", false), customers = byUpper(c.rows("Customers"), "full_name", true);
        List<Map<String, Object>> all = new ArrayList<>(), attention = new ArrayList<>(), multi = new ArrayList<>();
        Map<String, List<Map<String, Object>>> bySale = new LinkedHashMap<>();
        int installed = 0, stock = 0, removed = 0, on = 0, off = 0, unlocked = 0, held = 0, lockedOff = 0, wrong = 0;
        double arrears = 0;
        for (Map<String, Object> b : c.rows("Shutdown_Boxes")) {
            String st = str(b, "status"), power = str(b, "power"), saleId = str(b, "sale_id");
            if ("Installed".equalsIgnoreCase(st)) installed++;
            else if ("In stock".equalsIgnoreCase(st)) stock++;
            else if ("Removed".equalsIgnoreCase(st)) removed++;
            boolean inUse = "Installed".equalsIgnoreCase(st);
            if (inUse) {
                if (power.startsWith("Unlocked")) unlocked++;
                else if (power.startsWith("Off")) off++;
                else if (power.startsWith("On")) on++;
                if ("Locked OFF by the office".equals(str(b, "field_hold_wo"))) lockedOff++;
                else if (!str(b, "override_until").isEmpty() || !str(b, "field_hold_until").isEmpty()) held++;
                if (!str(b, "state_alert").isEmpty()) wrong++;
                arrears += num(b, "arrears");
                if (!saleId.isEmpty()) bySale.computeIfAbsent(saleId.toUpperCase(Locale.ROOT), k -> new ArrayList<>()).add(b);
            }
            Map<String, Object> line = boxLine(b, sales, customers, logins);
            all.add(line);
            List<String> why = new ArrayList<>();
            if (!"OK".equals(str(b, "check")) && !str(b, "check").isEmpty()) why.add(str(b, "check"));
            if (inUse && !str(b, "send_error").isEmpty()) why.add("Send error: " + str(b, "send_error"));
            if (inUse && !str(b, "state_alert").isEmpty()) why.add((str(b, "state_alert").contains("should be Home power OFF") ? "Possible tampering: " : "Wrong state: ") + str(b, "state_alert"));
            else if (inUse && !str(b, "no_answer_noted").isEmpty()) why.add("Box not answering");
            if (inUse && !str(b, "setup_stage").isEmpty() && !"Done".equalsIgnoreCase(str(b, "setup_stage"))) why.add("Setup not finished: " + str(b, "setup_stage"));
            if (!why.isEmpty()) {
                Map<String, Object> a = new LinkedHashMap<>(line);
                a.put("why", String.join("; ", why));
                attention.add(a);
            }
        }
        for (Map.Entry<String, List<Map<String, Object>>> e : bySale.entrySet()) {
            if (e.getValue().size() < 2) continue;
            List<String> ids = new ArrayList<>();
            for (Map<String, Object> b : e.getValue()) ids.add(str(b, "box_id") + (str(b, "box_serial").isEmpty() ? "" : " (" + str(b, "box_serial") + ")"));
            Map<String, Object> first = e.getValue().get(0);
            multi.add(row("sale_id", str(first, "sale_id"), "customer", str(first, "customer"), "boxes", e.getValue().size(),
                    "box_ids", String.join(", ", ids), "power", str(first, "power")));
        }
        blocks(r).add(kv("Totals", "Boxes", all.size(), "number", "Installed", installed, "number", "In stock", stock, "number",
                "Removed", removed, "number", "Power on", on, "number", "Power off (behind on payments)", off, "number",
                "Unlocked for good (paid off)", unlocked, "number", "Kept on by an approver, held by hand or in a field test", held, "number",
                "Locked OFF by the office", lockedOff, "number", "Wrong-state alerts (power loss or tampering)", wrong, "number",
                "Arrears on installed boxes", arrears, "money", "Need attention", attention.size(), "number",
                "Accounts with more than one box", multi.size(), "number"));
        List<Map<String, Object>> cols = List.of(
                col("box_id", "Box ID", "text"), col("box_serial", "Serial", "text"), col("sim_iccid", "SIM ICCID", "text"),
                col("sim_number", "SIM number", "text"), col("customer", "Customer", "text"), col("customer_id", "Customer ID", "text"),
                col("phone", "Phone", "text"), col("portal_login", "Portal login", "text"), col("sale_id", "Sale ID", "text"), col("package", "Package", "text"),
                col("sale_type", "Sale type", "text"), col("sale_status", "Sale status", "status"), col("wo_no", "Work order", "text"),
                col("installed_on", "Installed on", "date"), col("status", "Box status", "status"), col("power", "Should be", "status"),
                col("box_state", "Box says", "text"), col("last_box_reply", "Last reply", "text"), col("last_reply_at", "Last reply at", "text"),
                col("setup_stage", "Setup", "text"), col("paid_until", "Paid until", "date"), col("next_due_date", "Next due", "date"),
                col("instalments_behind", "Instalments behind", "number"), col("arrears", "Arrears", "money"),
                col("override_until", "Kept on until", "date"), col("override_by", "Kept on by", "text"), col("field_hold", "Hold / lock", "text"), col("state_alert", "Wrong-state alert", "text"),
                col("check", "Check", "status"), col("send_error", "Send error", "text"), col("notes", "Notes", "text"));
        if (!attention.isEmpty()) {
            List<Map<String, Object>> ac = new ArrayList<>();
            ac.add(col("why", "Needs attention because", "text"));
            for (Map<String, Object> x : cols) if (List.of("box_id", "box_serial", "customer", "phone", "sale_id", "status", "power", "box_state", "last_reply_at").contains(x.get("key"))) ac.add(x);
            blocks(r).add(table("Need attention", ac, attention, null));
        }
        if (!multi.isEmpty())
            blocks(r).add(table("Accounts with more than one box", List.of(col("sale_id", "Sale ID", "text"), col("customer", "Customer", "text"),
                    col("boxes", "Boxes", "number"), col("box_ids", "Box IDs", "text"), col("power", "Should be", "status")), multi, null));
        blocks(r).add(table("All boxes", cols, all, row("box_id", "Total", "arrears", arrears)));
        // test accounts (e.g. a staff member trying the portal): listed apart, never in the totals above
        if (test != null) {
            Set<String> real = new HashSet<>();
            for (Map<String, Object> b : c.rows("Shutdown_Boxes")) real.add(str(b, "box_id"));
            Map<String, Map<String, Object>> tSales = byUpper(test.rows("Sales"), "sale_id", false), tCust = byUpper(test.rows("Customers"), "full_name", true);
            List<Map<String, Object>> tests = new ArrayList<>();
            for (Map<String, Object> b : test.rows("Shutdown_Boxes"))
                if (!real.contains(str(b, "box_id"))) tests.add(boxLine(b, tSales, tCust, logins));
            if (!tests.isEmpty()) blocks(r).add(table("Test accounts (not in the totals)", cols, tests, null));
        }
        return r;
    }

    private Map<String, Object> warranty(Ctx c) {
        int alert = (int) c.set("warrantyAlertDays", 60);
        Map<String, Object> r = report("Warranty report",
                "Manufacturer warranty on each installed item (Warranty Register) and extended warranty (Solarcare) plans. "
                        + "\"Ending soon\" = within " + alert + " days (Settings: warranty alert days). Customers and staff are reminded "
                        + alert + ", 30 and 7 days before cover ends and on the day.");
        List<Map<String, Object>> reg = c.rows("Warranty_Register"), ew = c.rows("Extended_Warranty"), claims = c.rows("Warranty_Claims");
        int active = 0, soon = 0, expired = 0, ewActive = 0, ewSoon = 0, ewExpired = 0, open = 0;
        List<Map<String, Object>> ending = new ArrayList<>(), ended = new ArrayList<>(), plans = new ArrayList<>(), openClaims = new ArrayList<>();
        for (Map<String, Object> x : reg) {
            LocalDate ends = date(x, "warranty_ends");
            if (ends == null) continue;
            long left = java.time.temporal.ChronoUnit.DAYS.between(c.today, ends);
            Map<String, Object> line = row("customer", str(x, "customer"), "cover", str(x, "cover"), "item", str(x, "description"),
                    "serial", str(x, "serial_number"), "sale_id", str(x, "sale_id"), "wo_no", str(x, "wo_no"), "ends", ends.toString(), "days_left", Math.max(0, left));
            if (left < 0) { expired++; if (left >= -180) ended.add(line); }
            else if (left <= alert) { soon++; ending.add(line); }
            else active++;
        }
        for (Map<String, Object> x : ew) {
            String st = str(x, "plan_status");
            if (st.equals("Active")) ewActive++;
            else if (st.equals("Expiring soon")) ewSoon++;
            else if (st.equals("Expired")) ewExpired++;
            LocalDate ends = date(x, "cover_ends");
            plans.add(row("ew_no", str(x, "ew_no"), "customer", str(x, "customer"), "package", str(x, "package"), "plan", str(x, "plan_type"),
                    "years", x.get("years_covered"), "starts", str(x, "cover_starts_installed_on"), "ends", ends == null ? "" : ends.toString(),
                    "status", st, "price", x.get("price_used_excl_vat")));
            if (ends != null && (st.equals("Expiring soon") || st.equals("Expired")) && !ends.isBefore(c.today.minusDays(180))) {
                long left = java.time.temporal.ChronoUnit.DAYS.between(c.today, ends);
                Map<String, Object> line = row("customer", str(x, "customer"), "cover", "Extended warranty (Solarcare) " + str(x, "ew_no"),
                        "item", str(x, "package"), "serial", "", "sale_id", str(x, "sale_id"), "wo_no", "", "ends", ends.toString(), "days_left", Math.max(0, left));
                (left < 0 ? ended : ending).add(line);
            }
        }
        for (Map<String, Object> x : claims) {
            String st = str(x, "status");
            if (st.equals("Resolved") || st.equals("Rejected")) continue;
            open++;
            openClaims.add(row("claim_id", str(x, "claim_id"), "date", str(x, "date_reported"), "customer", str(x, "customer"), "item", str(x, "item"),
                    "serial", str(x, "serial_number"), "at_claim", str(x, "warranty_status_at_claim"), "action", str(x, "action"),
                    "technician", str(x, "technician"), "status", st.isEmpty() ? "Open" : st, "days_open", x.get("days_open")));
        }
        ending.sort(Comparator.comparing(m -> String.valueOf(m.get("ends"))));
        ended.sort(Comparator.comparing((Map<String, Object> m) -> String.valueOf(m.get("ends"))).reversed());
        blocks(r).add(kv("Manufacturer warranty (installed items)", "Active", active, "number", "Ending within " + alert + " days", soon, "number",
                "Expired", expired, "number"));
        blocks(r).add(kv("Extended warranty (Solarcare plans)", "Active", ewActive, "number", "Expiring soon", ewSoon, "number",
                "Expired", ewExpired, "number", "Open warranty claims", open, "number"));
        List<Map<String, Object>> lineCols = List.of(col("customer", "Customer", "text"), col("cover", "Cover", "text"), col("item", "Item / plan", "text"),
                col("serial", "Serial no.", "text"), col("sale_id", "Sale ID", "text"), col("wo_no", "Work order", "text"),
                col("ends", "Cover ends", "date"), col("days_left", "Days left", "number"));
        blocks(r).add(table("Cover ending within " + alert + " days (call the customer; offer Solarcare)", lineCols, ending, null));
        blocks(r).add(table("Cover ended in the last 6 months (renewal opportunities)", lineCols, ended, null));
        blocks(r).add(table("Open warranty claims", List.of(col("claim_id", "Claim ID", "text"), col("date", "Reported", "date"),
                col("customer", "Customer", "text"), col("item", "Item", "text"), col("serial", "Serial no.", "text"),
                col("at_claim", "Warranty at claim", "status"), col("action", "Action", "text"), col("technician", "Technician", "text"),
                col("status", "Status", "status"), col("days_open", "Days open", "number")), openClaims, null));
        blocks(r).add(table("Extended warranty plans (Solarcare)", List.of(col("ew_no", "EW no.", "text"), col("customer", "Customer", "text"),
                col("package", "Package", "text"), col("plan", "Plan", "text"), col("years", "Years", "number"), col("starts", "Cover starts", "date"),
                col("ends", "Cover ends", "date"), col("status", "Status", "status"), col("price", "Price excl. VAT", "money")), plans, null));
        return r;
    }

    // ------------------------------------------------------------------ Repayment schedule

    private Map<String, Object> repaymentSchedule(Ctx c, String saleId) {
        Map<String, Object> r = report("Repayment schedule (financed sale)",
                "Each instalment with its interest and principal, marked Paid, Upcoming or OVERDUE from the Payments tab.");
        List<String> options = new ArrayList<>();
        for (Map<String, Object> s : c.rows("Sales"))
            if ("Financed".equalsIgnoreCase(str(s, "sale_type")) && has(s, "sale_id"))
                options.add(str(s, "sale_id") + " · " + str(s, "customer"));
        r.put("params", Map.of("sale", Map.of("label", "Financed sale", "options", options)));
        if (saleId.isBlank()) return r;
        Map<String, Object> sale = c.rows("Sales").stream().filter(s -> saleId.equalsIgnoreCase(str(s, "sale_id"))).findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, saleId + " not found"));
        r.put("title", "Repayment schedule: " + str(sale, "sale_id") + " · " + str(sale, "customer"));
        int grace = (int) c.set("graceDays", 2);
        double apr = c.set("apr", 0.25), chargePct = c.set("defaultChargePct", 0.01);
        double financed = num(sale, "amount_financed"), inst = num(sale, "monthly_instalment");
        int term = (int) num(sale, "term_used_months");
        LocalDate first = date(sale, "first_instalment_date");
        double paid = paymentsOfType(c, saleId, "Instalment");
        double chargesPaid = paymentsOfType(c, saleId, "Default charge");
        List<Object[]> hist = instalmentHistory(c, saleId);
        List<Map<String, Object>> rows = new ArrayList<>();
        double opening = financed, cum = 0, charges = 0;
        if (first != null) {
            for (int n = 1; n <= term; n++) {
                LocalDate due = first.plusMonths(n - 1);
                double interest = opening * apr / 12;
                double pay = n == term ? opening + interest : inst;
                double principal = pay - interest, closing = opening - principal;
                cum += pay;
                String status = paid >= cum - 10 ? "Paid" : due.plusDays(grace).isBefore(c.today) ? "OVERDUE" : "Upcoming";
                LocalDate off = paidOffOn(hist, cum - 10);
                double charge = round0(chargePct * pay * Math.max(0, ChronoUnit.DAYS.between(due, off == null ? c.today : off)));
                charges += charge;
                rows.add(row("no", n, "due_date", iso(due), "opening", round0(opening), "interest", round0(interest), "instalment", round0(pay),
                        "principal", round0(principal), "closing", round0(closing), "cumulative_due", round0(cum), "cumulative_paid", paid,
                        "status", status, "paid_off_on", iso(off), "default_charge", charge));
                opening = closing;
            }
        }
        blocks(r).add(kv("Loan", "Customer", str(sale, "customer"), "text", "Package", str(sale, "package"), "text",
                "Amount financed", financed, "money", "Term (months)", term, "number", "Monthly instalment", inst, "money",
                "First instalment date", iso(first), "date", "Interest rate per year", apr, "percent",
                "Instalments paid to date", paid, "money", "Default charges accrued", charges, "money",
                "Default charges paid", chargesPaid, "money", "Default charges owed", Math.max(0, charges - chargesPaid), "money"));
        if (first == null) blocks(r).add(kv("", "This sale has no first instalment date yet", "Add it on the Sales tab", "text"));
        blocks(r).add(table("Schedule", List.of(col("no", "No.", "number"), col("due_date", "Due date", "date"),
                col("opening", "Opening balance", "money"), col("interest", "Interest", "money"), col("instalment", "Instalment", "money"),
                col("principal", "Principal", "money"), col("closing", "Closing balance", "money"),
                col("cumulative_due", "Cumulative due", "money"), col("cumulative_paid", "Cumulative paid", "money"),
                col("status", "Status", "status"), col("paid_off_on", "Paid off on", "date"),
                col("default_charge", "Default charge", "money")), rows, null));
        return r;
    }

    // ------------------------------------------------------------------ VAT

    static List<Map<String, Object>> vatRows(Ctx c) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Map<String, Object> i : c.rows("Invoices")) {
            double v = num(i, "vat");
            LocalDate dt = date(i, "invoice_date");
            if (v <= 0 || dt == null) continue;
            double net = num(i, "subtotal_excl_vat");
            out.add(row("date", iso(dt), "type", "Output", "document_no", str(i, "invoice_no"), "party", str(i, "customer"),
                    "net", net, "rate", net == 0 ? 0 : v / net, "vat", v, "gross", net + v, "period", ym(dt)));
        }
        Map<String, String> poSupplier = new HashMap<>();
        for (Map<String, Object> p : c.rows("Purchase_Orders")) poSupplier.put(str(p, "po_no").toLowerCase(Locale.ROOT), str(p, "supplier"));
        for (Map<String, Object> l : c.rows("PO_Lines")) {
            double v = num(l, "vat");
            LocalDate dt = date(l, "supplier_invoice_date");
            if (v <= 0 || dt == null) continue;
            double net = num(l, "line_total_excl_vat");
            out.add(row("date", iso(dt), "type", "Input", "document_no", str(l, "supplier_invoice_no"),
                    "party", poSupplier.getOrDefault(str(l, "po_no").toLowerCase(Locale.ROOT), ""),
                    "net", net, "rate", net == 0 ? 0 : v / net, "vat", v, "gross", net + v, "period", ym(dt)));
        }
        return out;
    }

    private Map<String, Object> vatRegister(Ctx c) {
        Map<String, Object> r = report("VAT register",
                "Output VAT comes from Invoices. Input VAT comes from PO lines that have a supplier invoice date.");
        List<Map<String, Object>> rows = vatRows(c);
        double out = 0, in = 0;
        for (Map<String, Object> x : rows) if ("Output".equals(x.get("type"))) out += num(x, "vat"); else in += num(x, "vat");
        blocks(r).add(kv("Totals", "Output VAT", out, "money", "Input VAT", in, "money", "Net VAT payable", out - in, "money"));
        blocks(r).add(table("Register", List.of(col("date", "Date", "date"), col("type", "Type", "status"),
                col("document_no", "Document no.", "text"), col("party", "Party", "text"), col("net", "Net", "money"),
                col("rate", "VAT rate", "percent"), col("vat", "VAT", "money"), col("gross", "Gross", "money"),
                col("period", "Period", "text")), rows, null));
        return r;
    }

    private Map<String, Object> vatSummary(Ctx c) {
        int year = c.year();
        int fileDay = (int) c.set("vatFilingDay", 21);
        Map<String, Object> r = report("VAT summary by month · " + year,
                "Output VAT (charged to customers) less input VAT (paid to suppliers) gives the VAT payable. "
                        + "A negative figure means input VAT exceeds output VAT for that month. Change the reporting year in Settings. "
                        + "Confirm filing rules and any VAT exemptions with your tax adviser.");
        List<Map<String, Object>> reg = vatRows(c), rows = new ArrayList<>();
        double cum = 0, ts = 0, to = 0, ti = 0;
        for (int m = 1; m <= 12; m++) {
            String p = String.format("%d-%02d", year, m);
            double sales = 0, out = 0, in = 0;
            for (Map<String, Object> x : reg) {
                if (!p.equals(x.get("period"))) continue;
                if ("Output".equals(x.get("type"))) { sales += num(x, "net"); out += num(x, "vat"); } else in += num(x, "vat");
            }
            cum += out - in;
            ts += sales; to += out; ti += in;
            LocalDate dueBy = LocalDate.of(year, m, 1).plusMonths(1);
            dueBy = dueBy.withDayOfMonth(Math.min(fileDay, dueBy.lengthOfMonth()));
            rows.add(row("month", LocalDate.of(year, m, 1).getMonth().getDisplayName(java.time.format.TextStyle.SHORT, Locale.ENGLISH),
                    "period", p, "sales", sales, "output", out, "input", in, "net", out - in, "cumulative", cum, "due_by", iso(dueBy)));
        }
        blocks(r).add(table("By month", List.of(col("month", "Month", "text"), col("period", "Period", "text"),
                col("sales", "Sales excl. VAT", "money"), col("output", "Output VAT", "money"), col("input", "Input VAT", "money"),
                col("net", "Net VAT payable", "money"), col("cumulative", "Cumulative payable", "money"),
                col("due_by", "Return due by", "date")), rows,
                row("month", "Total", "sales", ts, "output", to, "input", ti, "net", to - ti)));
        return r;
    }

    // ------------------------------------------------------------------ Profitability

    /** Business insights (BusinessInsights), with the receivables and the profit of each sale from the reports here. */
    @SuppressWarnings("unchecked")
    private Map<String, Object> insights(Ctx c) {
        List<Map<String, Object>> bySale = List.of();
        for (Map<String, Object> b : blocks(profitability(c)))
            if (String.valueOf(b.get("title")).startsWith("Profit by sale")) bySale = (List<Map<String, Object>>) b.get("rows");
        return BusinessInsights.build(c, receivableRows(c), bySale);
    }

    private Map<String, Object> profitability(Ctx c) {
        int year = c.year();
        Map<String, Object> r = report("Profitability · " + year,
                "Calculated from Sales, Inventory, Stock movements, Work orders, Misc costs, Expenses, Payroll and Loan repayments. "
                        + "Amounts are excl. VAT. Costs count in the month of the sale. Change the reporting year in Settings.");
        Map<String, Double> equip = new HashMap<>(), acc = new HashMap<>(), tech = new HashMap<>(), misc = new HashMap<>(), exp = new HashMap<>();
        for (Map<String, Object> x : c.rows("Inventory")) if (has(x, "sale_id")) equip.merge(key(x, "sale_id"), num(x, "unit_cost"), Double::sum);
        for (Map<String, Object> x : c.rows("Stock_Movements")) if (has(x, "sale_id_via_wo")) acc.merge(key(x, "sale_id_via_wo"), num(x, "value_issued"), Double::sum);
        for (Map<String, Object> x : c.rows("Work_Orders"))
            if (has(x, "sale_id")) tech.merge(key(x, "sale_id"), has(x, "technician_fee") ? num(x, "technician_fee") : num(x, "fee_override"), Double::sum);
        for (Map<String, Object> x : c.rows("Misc_Costs")) if (has(x, "sale_id")) misc.merge(key(x, "sale_id"), num(x, "amount_excl_vat"), Double::sum);
        for (Map<String, Object> x : c.rows("Expenses")) if (has(x, "sale_id_linked")) exp.merge(key(x, "sale_id_linked"), num(x, "amount_excl_vat"), Double::sum);

        List<Map<String, Object>> bySale = new ArrayList<>();
        double[][] m = new double[13][];
        for (int i = 1; i <= 12; i++) m[i] = new double[6]; // sales, equip, acc, tech, job, referral
        for (Map<String, Object> s : c.rows("Sales")) {
            if (!has(s, "sale_id")) continue;
            String k = key(s, "sale_id");
            boolean canc = cancelled(s);
            double sales = num(s, "net_price_excl_vat"), e = equip.getOrDefault(k, 0d), a = acc.getOrDefault(k, 0d),
                    t = tech.getOrDefault(k, 0d), mi = misc.getOrDefault(k, 0d), ex = exp.getOrDefault(k, 0d), ref = num(s, "referral_commission");
            double cost = e + a + t + mi + ex + ref, gp = (canc ? 0 : sales) - cost;
            String check = canc ? "Cancelled: costs counted, no revenue" : e + a == 0 ? "No stock issued to this sale yet" : gp < 0 ? "Loss-making" : "OK";
            bySale.add(row("sale_id", str(s, "sale_id"), "sale_date", str(s, "sale_date"), "customer", str(s, "customer"),
                    "package", str(s, "package"), "status", str(s, "status"), "sales", sales, "equipment", e, "accessories", a,
                    "technician", t, "misc", mi, "expenses", ex, "referral", ref, "cost", cost, "gross_profit", gp,
                    "margin", canc || sales == 0 ? "" : gp / sales, "check", check));
            LocalDate dt = date(s, "sale_date");
            if (dt != null && dt.getYear() == year) {
                double[] mm = m[dt.getMonthValue()];
                if (!canc) { mm[0] += sales; mm[5] += ref; }
                mm[1] += e; mm[2] += a; mm[3] += t; mm[4] += mi + ex;
            }
        }
        double[] recurring = new double[13], nonRec = new double[13], miscOver = new double[13], interest = new double[13], payroll = new double[13];
        for (Map<String, Object> x : c.rows("Expenses")) {
            LocalDate dt = date(x, "date");
            if (dt == null || dt.getYear() != year || has(x, "sale_id_linked")) continue;
            if ("Recurring".equalsIgnoreCase(str(x, "cost_type"))) recurring[dt.getMonthValue()] += num(x, "amount_excl_vat");
            else nonRec[dt.getMonthValue()] += num(x, "amount_excl_vat");
        }
        for (Map<String, Object> x : c.rows("Misc_Costs")) {
            LocalDate dt = date(x, "date");
            if (dt != null && dt.getYear() == year && !has(x, "sale_id")) miscOver[dt.getMonthValue()] += num(x, "amount_excl_vat");
        }
        for (Map<String, Object> x : c.rows("Loan_Payments")) {
            LocalDate dt = date(x, "date_paid");
            if (dt != null && dt.getYear() == year) interest[dt.getMonthValue()] += num(x, "interest");
        }
        for (Map<String, Object> x : c.rows("Payroll")) {
            LocalDate dt = date(x, "pay_month_any_date_in_month");
            if (dt != null && dt.getYear() == year) payroll[dt.getMonthValue()] += num(x, "gross_pay");
        }

        String[] lines = {"Sales, excl. VAT", "Equipment cost (serialised units issued to the sale)",
                "Accessories and materials (stock issued on the work order)", "Technician fees",
                "Job costs (misc costs and expenses linked to the sale)", "Referral commission", "Total cost of sales",
                "Gross profit", "Gross margin", "Recurring expenses not linked to a sale",
                "Non-recurring expenses not linked to a sale", "Misc costs not linked to a sale",
                "Loan interest (from loan repayments)", "Payroll (gross pay)", "Total overheads", "Net profit", "Net margin"};
        double[][] grid = new double[lines.length][14];
        for (int i = 1; i <= 12; i++) {
            double[] mm = m[i];
            double cos = mm[1] + mm[2] + mm[3] + mm[4] + mm[5], gp = mm[0] - cos;
            double over = recurring[i] + nonRec[i] + miscOver[i] + interest[i] + payroll[i];
            double[] v = {mm[0], mm[1], mm[2], mm[3], mm[4], mm[5], cos, gp, 0, recurring[i], nonRec[i], miscOver[i], interest[i], payroll[i], over, gp - over, 0};
            for (int l = 0; l < lines.length; l++) { grid[l][i] = v[l]; grid[l][13] += v[l]; }
        }
        for (int i = 1; i <= 13; i++) {
            grid[8][i] = grid[0][i] == 0 ? 0 : grid[7][i] / grid[0][i];
            grid[16][i] = grid[0][i] == 0 ? 0 : grid[15][i] / grid[0][i];
        }
        List<Map<String, Object>> cols = new ArrayList<>();
        cols.add(col("line", "Line", "text"));
        for (int i = 1; i <= 12; i++)
            cols.add(col("m" + i, LocalDate.of(year, i, 1).getMonth().getDisplayName(java.time.format.TextStyle.SHORT, Locale.ENGLISH), "money"));
        cols.add(col("year", "Year", "money"));
        List<Map<String, Object>> pl = new ArrayList<>();
        for (int l = 0; l < lines.length; l++) {
            Map<String, Object> x = new LinkedHashMap<>();
            x.put("line", lines[l]);
            boolean percent = l == 8 || l == 16;
            if (percent) x.put("_type", "percent");
            if (l == 6 || l == 7 || l == 14 || l == 15) x.put("_bold", true);
            for (int i = 1; i <= 12; i++) x.put("m" + i, grid[l][i]);
            x.put("year", grid[l][13]);
            pl.add(x);
            if (l == 8) pl.add(row("line", "Overheads", "_heading", true));
        }
        blocks(r).add(kv("Year to date", "Sales excl. VAT", grid[0][13], "money", "Gross profit", grid[7][13], "money",
                "Gross margin", grid[8][13], "percent", "Total overheads", grid[14][13], "money",
                "Net profit", grid[15][13], "money", "Net margin", grid[16][13], "percent"));
        blocks(r).add(table("Profit and loss by month", cols, pl, null));
        double tSales = 0, tCost = 0, tGp = 0;
        for (Map<String, Object> x : bySale) { if (!"Cancelled".equalsIgnoreCase(str(x, "status"))) tSales += num(x, "sales"); tCost += num(x, "cost"); tGp += num(x, "gross_profit"); }
        blocks(r).add(table("Profit by sale (all years)", List.of(col("sale_id", "Sale ID", "text"), col("sale_date", "Sale date", "date"),
                col("customer", "Customer", "text"), col("package", "Package", "text"), col("status", "Status", "status"),
                col("sales", "Sales excl. VAT", "money"), col("equipment", "Equipment cost", "money"),
                col("accessories", "Accessories and materials", "money"), col("technician", "Technician fees", "money"),
                col("misc", "Misc costs linked", "money"), col("expenses", "Expenses linked", "money"),
                col("referral", "Referral commission", "money"), col("cost", "Total cost of sales", "money"),
                col("gross_profit", "Gross profit", "money"), col("margin", "Gross margin", "percent"), col("check", "Check", "status")),
                bySale, row("sale_id", "Total", "sales", tSales, "cost", tCost, "gross_profit", tGp)));
        return r;
    }

    private static String key(Map<String, Object> m, String k) {
        return str(m, k).toLowerCase(Locale.ROOT);
    }

    // ------------------------------------------------------------------ Revenue by employee / marketer

    private static boolean inYear(Map<String, Object> s, int year) {
        LocalDate d = date(s, "sale_date");
        return d != null && d.getYear() == year;
    }

    // ------------------------------------------------------------------ Payroll

    /** Payslips of both businesses (Payroll and Auto_Payroll) for the reporting year: by month, by employee, unpaid. */
    static Map<String, Object> payroll(Ctx c) {
        int year = c.year();
        Map<String, Object> r = report("Payroll · " + year,
                "From the Payroll tabs of Green Energy (solar) and Automobile, by the pay month on each payslip. "
                        + "PAYE and pension deducted in a month are to be remitted by the 10th of the following month "
                        + "(confirm the dates with your tax adviser and pension administrator). Change the reporting year in Settings.");
        String[][] books = {{"Payroll", "Employees", "Green Energy"}, {"Auto_Payroll", "Auto_Employees", "Automobile"}};
        double[][] m = new double[13][9]; // solar gross, auto gross, gross, paye, pension, other, net, slips, unpaid
        Map<String, Map<String, Object>> byEmp = new LinkedHashMap<>();
        List<Map<String, Object>> unpaid = new ArrayList<>();
        double paidNet = 0, unpaidNet = 0;
        for (String[] b : books) {
            Map<String, Map<String, Object>> staff = new HashMap<>();
            for (Map<String, Object> e : c.rows(b[1])) staff.put(str(e, "full_name").toLowerCase(Locale.ROOT), e);
            for (Map<String, Object> p : c.rows(b[0])) {
                LocalDate dt = date(p, "pay_month_any_date_in_month");
                if (dt == null || dt.getYear() != year) continue;
                int i = dt.getMonthValue();
                double gross = num(p, "gross_pay"), net = num(p, "net_pay");
                boolean paid = has(p, "date_paid") || "Paid".equalsIgnoreCase(str(p, "status"));
                m[i][b[0].equals("Payroll") ? 0 : 1] += gross;
                m[i][2] += gross;
                m[i][3] += num(p, "paye_tax");
                m[i][4] += num(p, "employee_pension");
                m[i][5] += num(p, "other_deductions");
                m[i][6] += net;
                m[i][7]++;
                if (paid) paidNet += net; else { m[i][8]++; unpaidNet += net; }
                String name = str(p, "employee");
                Map<String, Object> e = byEmp.computeIfAbsent(b[2] + "|" + name.toLowerCase(Locale.ROOT), k -> {
                    Map<String, Object> st = staff.getOrDefault(name.toLowerCase(Locale.ROOT), Map.of());
                    return row("employee", name, "business", b[2], "job_title", str(st, "job_title"),
                            "basic", num(st, "monthly_basic_salary"), "gross", 0d, "paye", 0d, "pension", 0d, "net", 0d, "slips", 0d, "last_paid", "");
                });
                e.put("gross", num(e, "gross") + gross);
                e.put("paye", num(e, "paye") + num(p, "paye_tax"));
                e.put("pension", num(e, "pension") + num(p, "employee_pension"));
                e.put("net", num(e, "net") + net);
                e.put("slips", num(e, "slips") + 1);
                String dp = str(p, "date_paid");
                if (dp.compareTo(String.valueOf(e.get("last_paid"))) > 0) e.put("last_paid", dp);
                if (!paid) unpaid.add(row("payslip_no", str(p, "payslip_no"), "month", ym(dt), "employee", name, "business", b[2],
                        "net", net, "status", str(p, "status").isEmpty() ? "Not paid" : str(p, "status")));
            }
        }
        double[] t = new double[9];
        List<Map<String, Object>> months = new ArrayList<>();
        for (int i = 1; i <= 12; i++) {
            for (int k = 0; k < 9; k++) t[k] += m[i][k];
            LocalDate due = LocalDate.of(year, i, 1).plusMonths(1).withDayOfMonth(10);
            months.add(row("month", LocalDate.of(year, i, 1).getMonth().getDisplayName(java.time.format.TextStyle.SHORT, Locale.ENGLISH),
                    "solar", m[i][0], "auto", m[i][1], "gross", m[i][2], "paye", m[i][3], "pension", m[i][4], "other", m[i][5],
                    "net", m[i][6], "slips", m[i][7], "unpaid", m[i][8], "remit_by", m[i][7] > 0 ? iso(due) : ""));
        }
        blocks(r).add(kv("This year", "Gross pay", t[2], "money", "PAYE deducted", t[3], "money",
                "Pension deducted (employee)", t[4], "money", "Net pay", t[6], "money",
                "Net pay already paid", paidNet, "money", "Net pay not yet paid", unpaidNet, "money",
                "Payslips", t[7], "number", "Payslips not paid", t[8], "number"));
        blocks(r).add(table("By month", List.of(col("month", "Month", "text"), col("solar", "Green Energy gross", "money"),
                col("auto", "Automobile gross", "money"), col("gross", "Total gross", "money"), col("paye", "PAYE", "money"),
                col("pension", "Pension (employee)", "money"), col("other", "Other deductions", "money"), col("net", "Net pay", "money"),
                col("slips", "Payslips", "number"), col("unpaid", "Not paid", "number"), col("remit_by", "Remit PAYE and pension by", "date")),
                months, row("month", "Total", "solar", t[0], "auto", t[1], "gross", t[2], "paye", t[3], "pension", t[4], "other", t[5],
                        "net", t[6], "slips", t[7], "unpaid", t[8])));
        List<Map<String, Object>> emps = new ArrayList<>(byEmp.values());
        emps.sort(Comparator.comparing((Map<String, Object> e) -> String.valueOf(e.get("business"))).thenComparing(e -> String.valueOf(e.get("employee"))));
        blocks(r).add(table("By employee (year to date)", List.of(col("employee", "Employee", "text"), col("business", "Business", "text"),
                col("job_title", "Job title", "text"), col("basic", "Monthly basic", "money"), col("gross", "Gross", "money"),
                col("paye", "PAYE", "money"), col("pension", "Pension", "money"), col("net", "Net pay", "money"),
                col("slips", "Payslips", "number"), col("last_paid", "Last paid", "date")), emps, null));
        blocks(r).add(table("Payslips not yet paid", List.of(col("payslip_no", "Payslip", "text"), col("month", "Month", "text"),
                col("employee", "Employee", "text"), col("business", "Business", "text"), col("net", "Net pay", "money"),
                col("status", "Status", "status")), unpaid, null));
        return r;
    }

    private Map<String, Object> revenueByEmployee(Ctx c) {
        int year = c.year();
        Map<String, Object> r = report("Revenue by employee",
                "Revenue is the net sale price excl. VAT of sales credited to each employee (cancelled sales excluded). "
                        + "An employee is credited from the converted lead's assigned employee, unless the sale names a different one. "
                        + "Reporting year " + year + ".");
        List<Map<String, Object>> sales = c.rows("Sales").stream().filter(s -> has(s, "customer") && !cancelled(s)).toList();
        List<Map<String, Object>> leads = c.rows("Leads").stream().filter(l -> has(l, "lead_name")).toList();
        double totalRev = sales.stream().mapToDouble(s -> num(s, "net_price_excl_vat")).sum();
        List<Map<String, Object>> rows = new ArrayList<>();
        Map<String, Object> total = revenueRow("TOTAL", "", leads, sales, year, totalRev);
        total.put("referred", sales.stream().filter(s -> has(s, "referred_by_employee")).count());
        total.put("bonus", sales.stream().filter(s -> has(s, "referred_by_employee")).mapToDouble(s -> num(s, "employee_referral_bonus")).sum());
        Map<String, Object> rest = new LinkedHashMap<>(total);
        rest.put("name", "Not credited to an employee");
        for (Map<String, Object> e : c.rows("Employees")) {
            String n = str(e, "full_name");
            if (n.isEmpty()) continue;
            List<Map<String, Object>> el = leads.stream().filter(l -> n.equalsIgnoreCase(str(l, "assigned_employee"))).toList();
            List<Map<String, Object>> es = sales.stream().filter(s -> n.equalsIgnoreCase(str(s, "employee_credited"))).toList();
            Map<String, Object> x = revenueRow(n, str(e, "job_title"), el, es, year, totalRev);
            List<Map<String, Object>> ref = sales.stream().filter(s -> n.equalsIgnoreCase(str(s, "referred_by_employee"))).toList();
            x.put("referred", ref.size());
            x.put("bonus", ref.stream().mapToDouble(s -> num(s, "employee_referral_bonus")).sum());
            rows.add(x);
            for (String k : List.of("leads", "converted", "sales", "revenue", "revenue_year", "collected", "outstanding", "referred", "bonus"))
                rest.put(k, num(rest, k) - num(x, k));
        }
        rest.put("conversion", num(rest, "leads") == 0 ? 0 : num(rest, "converted") / num(rest, "leads"));
        rest.put("share", totalRev == 0 ? 0 : num(rest, "revenue") / totalRev);
        rows.add(0, rest);
        List<Map<String, Object>> cols = new ArrayList<>(revenueCols("Employee", "Job title"));
        cols.add(col("referred", "Customers referred", "number"));
        cols.add(col("bonus", "Referral bonus earned", "money"));
        blocks(r).add(table("By employee", cols, rows, total));
        return r;
    }

    private Map<String, Object> revenueByMarketer(Ctx c) {
        int year = c.year();
        Map<String, Object> r = report("Revenue by marketer",
                "Revenue is the net sale price excl. VAT of sales where the marketer is named in \"Referred by (marketer)\" on Sales "
                        + "(cancelled sales excluded). Sales with no marketer are excluded here; see Revenue by employee. "
                        + "Reporting year " + year + ".");
        List<Map<String, Object>> sales = c.rows("Sales").stream().filter(s -> has(s, "customer") && !cancelled(s)).toList();
        List<Map<String, Object>> leads = c.rows("Leads").stream().filter(l -> has(l, "lead_name")).toList();
        List<Map<String, Object>> rows = new ArrayList<>();
        Map<String, Object> total = row("name", "TOTAL");
        for (Map<String, Object> mk : c.rows("Marketers")) {
            String n = str(mk, "name");
            if (n.isEmpty()) continue;
            Map<String, Object> x = revenueRow(n, str(mk, "phone"),
                    leads.stream().filter(l -> n.equalsIgnoreCase(str(l, "marketer"))).toList(),
                    sales.stream().filter(s -> n.equalsIgnoreCase(str(s, "referred_by_marketer"))).toList(), year, 0);
            x.put("earned", num(mk, "commission_earned"));
            x.put("paid", num(mk, "paid_per_register"));
            x.put("owed", num(mk, "balance_owed"));
            rows.add(x);
        }
        for (String k : List.of("leads", "converted", "sales", "revenue", "revenue_year", "collected", "outstanding", "earned", "paid", "owed"))
            total.put(k, rows.stream().mapToDouble(x -> num(x, k)).sum());
        double totalRev = num(total, "revenue");
        total.put("conversion", num(total, "leads") == 0 ? 0 : num(total, "converted") / num(total, "leads"));
        total.put("share", totalRev == 0 ? 0 : 1);
        for (Map<String, Object> x : rows) x.put("share", totalRev == 0 ? 0 : num(x, "revenue") / totalRev);
        List<Map<String, Object>> cols = new ArrayList<>(revenueCols("Marketer", "Phone"));
        cols.add(col("earned", "Commission earned", "money"));
        cols.add(col("paid", "Commission paid", "money"));
        cols.add(col("owed", "Commission balance owed", "money"));
        blocks(r).add(table("By marketer", cols, rows, total));
        return r;
    }

    private static Map<String, Object> revenueRow(String name, String sub, List<Map<String, Object>> leads,
                                                  List<Map<String, Object>> sales, int year, double totalRev) {
        long conv = leads.stream().filter(l -> "Converted".equalsIgnoreCase(str(l, "status"))).count();
        double rev = sales.stream().mapToDouble(s -> num(s, "net_price_excl_vat")).sum();
        return row("name", name, "sub", sub, "leads", leads.size(), "converted", conv,
                "conversion", leads.isEmpty() ? 0 : (double) conv / leads.size(), "sales", sales.size(), "revenue", rev,
                "revenue_year", sales.stream().filter(s -> inYear(s, year)).mapToDouble(s -> num(s, "net_price_excl_vat")).sum(),
                "collected", sales.stream().mapToDouble(s -> num(s, "paid_to_date")).sum(),
                "outstanding", sales.stream().mapToDouble(s -> num(s, "balance_outstanding")).sum(),
                "share", totalRev == 0 ? 0 : rev / totalRev);
    }

    private static List<Map<String, Object>> revenueCols(String nameLabel, String subLabel) {
        return List.of(col("name", nameLabel, "text"), col("sub", subLabel, "text"), col("leads", "Leads assigned", "number"),
                col("converted", "Leads converted", "number"), col("conversion", "Lead conversion rate", "percent"),
                col("sales", "Sales", "number"), col("revenue", "Revenue excl. VAT, all time", "money"),
                col("revenue_year", "Revenue excl. VAT, reporting year", "money"),
                col("collected", "Collected to date, incl. VAT", "money"), col("outstanding", "Outstanding, incl. VAT", "money"),
                col("share", "% of total revenue", "percent"));
    }

    // ------------------------------------------------------------------ Company performance (Accounts 2026)

    @SuppressWarnings("unchecked")
    private static Map<String, Map<String, Object>> tableRows(Map<String, Object> report, String title, String keyCol) {
        Map<String, Map<String, Object>> out = new LinkedHashMap<>();
        for (Map<String, Object> b : blocks(report))
            if (title.equals(b.get("title")))
                for (Map<String, Object> x : (List<Map<String, Object>>) b.get("rows")) out.put(String.valueOf(x.get(keyCol)), x);
        return out;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> tableTotal(Map<String, Object> report, String title) {
        for (Map<String, Object> b : blocks(report))
            if (title.equals(b.get("title")) && b.get("total") != null) return (Map<String, Object>) b.get("total");
        return Map.of();
    }

    private static double[] months(Map<String, Object> plRow) {
        double[] v = new double[13];
        if (plRow == null) return v;
        for (int i = 1; i <= 12; i++) { v[i] = num(plRow, "m" + i); v[0] += v[i]; }
        return v;
    }

    private static double[] add(double[]... xs) {
        double[] v = new double[13];
        for (double[] x : xs) for (int i = 0; i < 13; i++) v[i] += x[i];
        return v;
    }

    private static double[] sub(double[] a, double[] b) {
        double[] v = new double[13];
        for (int i = 0; i < 13; i++) v[i] = a[i] - b[i];
        return v;
    }

    private Map<String, Object> companyPerformance(Ctx c) {
        int year = c.year();
        Map<String, Object> r = report("Company performance · " + year,
                "Empire International Limited: Green Energy (solar) and Automobile together, as in the Accounts " + year
                        + " workbook, worked out live from both businesses' tabs. Amounts excl. VAT. Company-level income and costs "
                        + "that are in neither business go in Other entries; VAT paid to NRS and cash balances are recorded here too.");

        // Green Energy: the solar Profitability report (workbook Profitability rows 7, 13, 17-21)
        Map<String, Map<String, Object>> ge = tableRows(profitability(c), "Profit and loss by month", "line");
        double[] geSales = months(ge.get("Sales, excl. VAT")), geCost = months(ge.get("Total cost of sales"));
        double[] geGp = sub(geSales, geCost);
        double[] geOver = add(months(ge.get("Recurring expenses not linked to a sale")),
                months(ge.get("Non-recurring expenses not linked to a sale")), months(ge.get("Misc costs not linked to a sale")));
        double[] gePay = months(ge.get("Payroll (gross pay)")), geInt = months(ge.get("Loan interest (from loan repayments)"));
        double[] geNet = sub(sub(sub(geGp, geOver), gePay), geInt);

        // Automobile: the Auto Profitability tab
        double[][] am = AutoReports.monthly(c, year);
        double[] aSales = new double[13], aCost = new double[13], aFees = new double[13], aOver = new double[13], aInt = new double[13];
        for (int i = 1; i <= 12; i++) {
            aSales[i] = am[i][AutoReports.SALES]; aCost[i] = am[i][AutoReports.COST]; aFees[i] = am[i][AutoReports.FEES];
            aOver[i] = am[i][AutoReports.OVERHEADS]; aInt[i] = am[i][AutoReports.INTEREST];
        }
        for (double[] x : new double[][]{aSales, aCost, aFees, aOver, aInt}) { x[0] = 0; for (int i = 1; i <= 12; i++) x[0] += x[i]; }
        double[] aGp = sub(aSales, aCost);
        double[] aNet = sub(sub(add(aGp, aFees), aOver), aInt);

        // Company level: Other entries
        double[] oInc = new double[13], oExp = new double[13], oOutVat = new double[13], oInVat = new double[13];
        for (Map<String, Object> e : c.rows("Company_Entries")) {
            LocalDate dt = date(e, "date");
            if (dt == null || dt.getYear() != year) continue;
            int i = dt.getMonthValue();
            boolean income = "Income".equalsIgnoreCase(str(e, "type"));
            (income ? oInc : oExp)[i] += num(e, "amount_excl_vat");
            (income ? oOutVat : oInVat)[i] += num(e, "vat");
        }
        for (double[] x : new double[][]{oInc, oExp, oOutVat, oInVat}) { x[0] = 0; for (int i = 1; i <= 12; i++) x[0] += x[i]; }
        double[] oNet = sub(oInc, oExp);

        double[] tRev = add(geSales, aSales, aFees, oInc), tCost = add(geCost, aCost), tGp = sub(tRev, tCost);
        double[] tOver = add(geOver, gePay, aOver, oExp), tInt = add(geInt, aInt);
        double[] pbt = sub(sub(tGp, tOver), tInt);

        // Company income tax (Nigeria Tax Act 2025): a small company (gross turnover and fixed assets both within the
        // limits in Settings) pays 0%; every other company pays 30%. Tax is on the year's profit, never below nil.
        LocalDate yearEnd = LocalDate.of(year, 12, 31), assetsAt = c.today.isBefore(yearEnd) ? c.today : yearEnd;
        double[] fixedAssets = new double[3];
        String[] bizNames = {"Green Energy", "Automobile", "Company Level"};
        for (Map<String, Object> a : c.rows("Company_Fixed_Assets")) {
            LocalDate got = date(a, "date_acquired"), gone = date(a, "date_disposed");
            if (got != null && got.isAfter(assetsAt)) continue;
            if (gone != null && !gone.isAfter(assetsAt)) continue;
            int b = Arrays.asList(bizNames).indexOf(str(a, "business"));
            fixedAssets[b < 0 ? 2 : b] += num(a, "cost");
        }
        double totalFixed = fixedAssets[0] + fixedAssets[1] + fixedAssets[2];
        double turnoverLimit = c.set("citTurnoverLimit", 100_000_000), assetsLimit = c.set("citFixedAssetsLimit", 250_000_000);
        boolean overTurnover = tRev[0] > turnoverLimit, overAssets = totalFixed > assetsLimit;
        boolean small = !overTurnover && !overAssets;
        double taxRate = small ? c.set("citSmallRate", 0) : c.set("citLargeRate", 0.30);
        double[] tax = new double[13], pat = new double[13], margin = new double[13];
        double cum = 0, taxedSoFar = 0;
        for (int i = 1; i <= 12; i++) {   // monthly share, so the months add up to the year's tax
            cum += pbt[i];
            double toDate = Math.max(0, cum) * taxRate + 0.0;
            tax[i] = toDate - taxedSoFar; taxedSoFar = toDate;
        }
        tax[0] = Math.max(0, pbt[0]) * taxRate + 0.0;
        for (int i = 0; i < 13; i++) { pat[i] = pbt[i] - tax[i]; margin[i] = tRev[i] == 0 ? 0 : pat[i] / tRev[i]; }
        double taxPaid = 0;
        List<Map<String, Object>> taxPayRows = new ArrayList<>();
        for (Map<String, Object> p : c.rows("Company_Tax_Payments")) {
            if (!String.valueOf(year).equals(str(p, "tax_year").trim())) continue;
            taxPaid += num(p, "amount_paid");
            taxPayRows.add(row("no", str(p, "payment_no"), "date", str(p, "date_paid"), "amount", num(p, "amount_paid"),
                    "ref", str(p, "receipt_ref"), "notes", str(p, "notes")));
        }
        double taxBalance = tax[0] - taxPaid;
        LocalDate taxDue = LocalDate.of(year + 1, 6, 30);
        String taxStatus = tax[0] <= 0 && taxPaid == 0 ? "Nil" : taxBalance <= 0 ? "Paid"
                : c.today.isAfter(taxDue) ? "Overdue" : c.today.isAfter(yearEnd) ? "Due" : "Year in progress";
        List<String> alerts = new ArrayList<>();
        if (overTurnover) alerts.add("Gross turnover for " + year + " is " + naira(tRev[0]) + ", over the small-company limit of "
                + naira(turnoverLimit) + ". The company is taxed as a large company: income tax at " + pctText(taxRate) + ".");
        else if (tRev[0] >= 0.8 * turnoverLimit) alerts.add("Gross turnover for " + year + " is " + naira(tRev[0]) + ", "
                + pctText(tRev[0] / turnoverLimit) + " of the " + naira(turnoverLimit) + " small-company limit.");
        if (overAssets) alerts.add("Fixed assets total " + naira(totalFixed) + ", over the small-company limit of "
                + naira(assetsLimit) + ". The company is taxed as a large company: income tax at " + pctText(taxRate) + ".");
        else if (totalFixed >= 0.8 * assetsLimit) alerts.add("Fixed assets total " + naira(totalFixed) + ", "
                + pctText(totalFixed / assetsLimit) + " of the " + naira(assetsLimit) + " small-company limit.");
        if ("Overdue".equals(taxStatus)) alerts.add("Company income tax for " + year + " of " + naira(taxBalance)
                + " was due to NRS by " + taxDue + " and is unpaid.");
        r.put("alerts", alerts);

        // VAT: one return for the company
        Map<String, Map<String, Object>> geVat = tableRows(vatSummary(c), "By month", "period");
        double[][] av = AutoReports.vat(c, year);
        double[] paid = new double[13];
        String[] paidOn = new String[13], paidRef = new String[13];
        for (Map<String, Object> p : c.rows("Company_VAT_Payments")) {
            LocalDate vm = date(p, "vat_month");
            if (vm == null || vm.getYear() != year) continue;
            paid[vm.getMonthValue()] += num(p, "amount_paid");
            paidOn[vm.getMonthValue()] = str(p, "date_paid");
            paidRef[vm.getMonthValue()] = str(p, "receipt_ref");
        }
        List<Map<String, Object>> vatRowsOut = new ArrayList<>();
        double[] vt = new double[10];
        double vatBalance = 0;
        int vatOverdue = 0;
        for (int i = 1; i <= 12; i++) {
            Map<String, Object> g = geVat.getOrDefault(String.format("%d-%02d", year, i), Map.of());
            double go = num(g, "output"), gi = num(g, "input"), ao = av[i][AutoReports.OUT], ai = av[i][AutoReports.IN];
            double out = go + ao + oOutVat[i], in = gi + ai + oInVat[i], net = out - in, bal = net - paid[i];
            LocalDate due = LocalDate.of(year, i, 1).plusMonths(1).withDayOfMonth(21);
            String status = net <= 0 && paid[i] == 0 ? "Nil / Credit" : bal <= 0 ? "Paid" : c.today.isAfter(due) ? "Overdue" : "Due";
            if ("Overdue".equals(status)) vatOverdue++;
            vatBalance += bal;
            double[] vals = {go, gi, ao, ai, oOutVat[i], oInVat[i], out, in, net, paid[i]};
            for (int k = 0; k < vals.length; k++) vt[k] += vals[k];
            vatRowsOut.add(row("month", AutoReports.mon(year, i), "ge_out", go, "ge_in", gi, "auto_out", ao, "auto_in", ai,
                    "other_out", oOutVat[i], "other_in", oInVat[i], "out", out, "in", in, "net", net, "due", iso(due),
                    "paid", paid[i], "date_paid", paidOn[i] == null ? "" : paidOn[i], "ref", paidRef[i] == null ? "" : paidRef[i],
                    "balance", bal, "status", status));
        }

        // Position (snapshot today)
        Map<String, Double> cash = new HashMap<>();
        Map<String, String> cashDate = new HashMap<>();
        for (Map<String, Object> e : c.rows("Company_Cash")) {
            String k = str(e, "business") + "|" + str(e, "kind"), dt = str(e, "date");
            if (!cashDate.containsKey(k) || dt.compareTo(cashDate.get(k)) >= 0) { cashDate.put(k, dt); cash.put(k, num(e, "amount")); }
        }
        double geStock = 0;
        for (Map<String, Object> x : c.rows("Inventory")) if ("In stock".equalsIgnoreCase(str(x, "status"))) geStock += num(x, "unit_cost");
        double geCustomers = num(tableTotal(receivables(c), "Financed sales"), "remaining");
        double geSuppliers = 0, geTech = 0, geReferral = 0, geLoans = 0;
        for (Map<String, Object> x : c.rows("Purchase_Orders")) geSuppliers += num(x, "amount_outstanding");
        for (Map<String, Object> x : c.rows("Work_Orders")) geTech += num(x, "balance_owed_to_technician");
        for (Map<String, Object> x : c.rows("Marketers")) geReferral += Math.max(0, num(x, "balance_owed"));
        for (Map<String, Object> x : c.rows("Loans")) geLoans += Math.max(0, num(x, "balance_owed"));
        Map<String, Double> af = AutoReports.figures(c);
        String[] biz = {"Green Energy", "Automobile", "Company Level"};
        Object[][] pos = {
                {"What the company has / is owed", null, null, null, null},
                {"Cash at bank", null, null, null, "Recorded under Cash balances (latest entry)"},
                {"Cash in hand", null, null, null, "Recorded under Cash balances (latest entry)"},
                {"Stock / cars on hand (at cost)", geStock, af.get("unsoldCars"), 0d, "Solar units in stock; money tied up in unsold cars"},
                {"Customer balances still to collect", geCustomers, af.get("buyerBalances"), 0d, "Solar instalments to collect; unpaid car buyer balances"},
                {"Fleet operators in arrears (vendors owe us)", 0d, af.get("vendorArrears"), 0d, "Fleet cars vendor arrears"},
                {"Fixed assets (at cost)", fixedAssets[0], fixedAssets[1], fixedAssets[2], "Fixed assets tab (still owned)"},
                {"Total assets", null, null, null, null},
                {"What the company owes", null, null, null, null},
                {"Owed to suppliers", geSuppliers, 0d, 0d, "Solar purchase orders unpaid"},
                {"Owed to fleet clients (car owners)", 0d, af.get("owedToClients"), 0d, "Still owed to fleet clients"},
                {"Technician fees owed", geTech, 0d, 0d, "Solar work orders"},
                {"Referral commission unpaid", geReferral, 0d, 0d, "Marketers' balances owed"},
                {"Loan balances", geLoans, af.get("loanOutstanding"), 0d, "Loans tabs"},
                {"VAT owed to NRS", 0d, 0d, vatBalance, "VAT return balance (below)"},
                {"Company income tax owed to NRS", 0d, 0d, Math.max(0, taxBalance), "Company income tax (below)"},
                {"Total liabilities", null, null, null, null},
                {"Net position (assets - liabilities)", null, null, null, "Indicative only: excludes equity"}};
        for (int i = 1; i <= 2; i++) for (int b = 0; b < 3; b++) pos[i][b + 1] = cash.getOrDefault(biz[b] + "|" + pos[i][0], 0d);
        double[] assets = new double[3], liab = new double[3];
        for (int b = 0; b < 3; b++) {
            for (int i = 1; i <= 6; i++) assets[b] += (Double) pos[i][b + 1];
            for (int i = 9; i <= 15; i++) liab[b] += (Double) pos[i][b + 1];
            pos[7][b + 1] = assets[b]; pos[16][b + 1] = liab[b]; pos[17][b + 1] = assets[b] - liab[b];
        }
        List<Map<String, Object>> posRows = new ArrayList<>();
        for (int i = 0; i < pos.length; i++) {
            if (pos[i][1] == null) { posRows.add(row("item", pos[i][0], "_heading", true)); continue; }
            double t = (Double) pos[i][1] + (Double) pos[i][2] + (Double) pos[i][3];
            Map<String, Object> x = row("item", pos[i][0], "ge", pos[i][1], "auto", pos[i][2], "company", pos[i][3], "total", t,
                    "source", pos[i][4] == null ? "" : pos[i][4]);
            if (i == 7 || i == 16 || i == 17) x.put("_bold", true);
            posRows.add(x);
        }
        double netPosition = assets[0] + assets[1] + assets[2] - liab[0] - liab[1] - liab[2];

        // Summary
        double geRev = geSales[0], aRev = aSales[0] + aFees[0], oRev = oInc[0];
        List<Map<String, Object>> sum = new ArrayList<>();
        sum.add(row("item", "Revenue, excl. VAT", "ge", geRev, "auto", aRev, "company", oRev, "total", geRev + aRev + oRev));
        sum.add(row("item", "Gross profit", "ge", geGp[0], "auto", aGp[0] + aFees[0], "company", oInc[0], "total", geGp[0] + aGp[0] + aFees[0] + oInc[0]));
        sum.add(row("item", "Net profit before tax", "ge", geNet[0], "auto", aNet[0], "company", oNet[0], "total", geNet[0] + aNet[0] + oNet[0], "_bold", true));
        double tr = geRev + aRev + oRev, tn = geNet[0] + aNet[0] + oNet[0];
        sum.add(row("item", "Net margin", "_type", "percent", "ge", geRev == 0 ? 0 : geNet[0] / geRev, "auto", aRev == 0 ? 0 : aNet[0] / aRev,
                "company", oRev == 0 ? 0 : oNet[0] / oRev, "total", tr == 0 ? 0 : tn / tr));
        sum.add(row("item", "Loan balances owed", "ge", geLoans, "auto", af.get("loanOutstanding"), "company", 0d, "total", geLoans + af.get("loanOutstanding")));
        sum.add(row("item", "Customer balances to collect", "ge", geCustomers, "auto", af.get("buyerBalances"), "company", 0d,
                "total", geCustomers + af.get("buyerBalances")));
        List<Map<String, Object>> fourCols = List.of(col("item", "Item", "text"), col("ge", "Green Energy", "money"),
                col("auto", "Automobile", "money"), col("company", "Company level", "money"), col("total", "Total", "money"));
        blocks(r).add(kv("Year to date · " + year, "Total revenue", tRev[0], "money", "Gross profit", tGp[0], "money",
                "Profit before tax", pbt[0], "money", "Company income tax due", tax[0], "money",
                "Net profit after tax", pat[0], "money", "Net margin", margin[0], "percent",
                "Company income tax paid to NRS", taxPaid, "money",
                "VAT payable to NRS (outstanding)", vatBalance, "money", "VAT returns overdue", vatOverdue, "number",
                "Net position", netPosition, "money"));
        blocks(r).add(table("Summary", fourCols, sum, null));

        // Income statement by month
        List<Map<String, Object>> cols = new ArrayList<>();
        cols.add(col("line", "Line", "text"));
        for (int i = 1; i <= 12; i++) cols.add(col("m" + i, AutoReports.mon(year, i), "money"));
        cols.add(col("year", "Total", "money"));
        List<Map<String, Object>> is = new ArrayList<>();
        Object[][] lines = {
                {"Green Energy", null}, {"Sales, excl. VAT", geSales}, {"Cost of sales", geCost}, {"Gross profit", geGp, true},
                {"Overheads (expenses and misc costs)", geOver}, {"Payroll", gePay}, {"Loan interest", geInt}, {"Green Energy net profit", geNet, true},
                {"Automobile", null}, {"Car sales, excl. VAT", aSales}, {"Cost of cars sold", aCost}, {"Gross profit on cars", aGp, true},
                {"Fleet income (management fees and company car hire)", aFees}, {"Overheads", aOver}, {"Loan interest", aInt}, {"Automobile net profit", aNet, true},
                {"Company level", null}, {"Other income", oInc}, {"Other expenses", oExp}, {"Company-level net", oNet, true},
                {"Empire International Limited - total", null}, {"Total revenue", tRev}, {"Total cost of sales", tCost},
                {"Gross profit", tGp, true}, {"Overheads and payroll", tOver}, {"Loan interest", tInt}, {"Profit before tax", pbt, true},
                {"Company income tax (" + pctText(taxRate) + ")", tax}, {"Net profit after tax", pat, true}, {"Net margin", margin, "percent"}};
        for (Object[] l : lines) {
            if (l[1] == null) { is.add(row("line", l[0], "_heading", true)); continue; }
            double[] v = (double[]) l[1];
            Map<String, Object> x = new LinkedHashMap<>();
            x.put("line", l[0]);
            for (int i = 1; i <= 12; i++) x.put("m" + i, v[i]);
            x.put("year", v[0]);
            if (l.length > 2 && Boolean.TRUE.equals(l[2])) x.put("_bold", true);
            if (l.length > 2 && "percent".equals(l[2])) x.put("_type", "percent");
            is.add(x);
        }
        blocks(r).add(table("Income statement", cols, is, null));

        blocks(r).add(table("VAT return (whole company)", List.of(col("month", "Month", "text"),
                        col("ge_out", "Green Energy output", "money"), col("ge_in", "Green Energy input", "money"),
                        col("auto_out", "Auto output", "money"), col("auto_in", "Auto input", "money"),
                        col("other_out", "Other output", "money"), col("other_in", "Other input", "money"),
                        col("out", "Total output VAT", "money"), col("in", "Total input VAT", "money"), col("net", "Net VAT payable", "money"),
                        col("due", "Return due", "date"), col("paid", "Paid to NRS", "money"), col("date_paid", "Date paid", "date"),
                        col("ref", "Receipt / ref", "text"), col("balance", "Balance", "money"), col("status", "Status", "status")),
                vatRowsOut, row("month", "Total", "ge_out", vt[0], "ge_in", vt[1], "auto_out", vt[2], "auto_in", vt[3],
                        "other_out", vt[4], "other_in", vt[5], "out", vt[6], "in", vt[7], "net", vt[8], "paid", vt[9], "balance", vatBalance)));

        blocks(r).add(kv("Company income tax · " + year,
                "Company size", small ? "Small company" : "Large company", "text",
                "Tax rate", taxRate, "percent",
                "Gross turnover (excl. VAT)" + (c.today.isBefore(yearEnd) ? ", year to date" : ""), tRev[0], "money",
                "Small-company turnover limit", turnoverLimit, "money",
                "Fixed assets (at cost, " + assetsAt + ")", totalFixed, "money",
                "Small-company fixed assets limit", assetsLimit, "money",
                "Profit before tax", pbt[0], "money",
                "Tax due", tax[0], "money",
                "Tax paid to NRS", taxPaid, "money",
                "Balance owed to NRS", taxBalance, "money",
                "Return and payment due by", taxDue.toString(), "date",
                "Status", taxStatus, "status"));
        blocks(r).add(table("Company income tax paid to NRS for " + year, List.of(col("no", "Payment No.", "text"),
                        col("date", "Date paid", "date"), col("amount", "Amount", "money"), col("ref", "NRS receipt / ref", "text"),
                        col("notes", "Notes", "text")), taxPayRows,
                row("no", "Total", "amount", taxPaid)));

        List<Map<String, Object>> posCols = new ArrayList<>(fourCols);
        posCols.add(col("source", "Source", "text"));
        blocks(r).add(table("Financial position (today)", posCols, posRows, null));
        return r;
    }
}
