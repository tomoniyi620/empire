package com.empire.investments.bankcharges;

import com.empire.investments.audit.Audit;
import com.empire.investments.model.User;
import com.empire.investments.notify.Notifier;
import com.empire.investments.ops.DueReminder;
import com.empire.investments.ops.DueReminderRepository;
import com.empire.investments.ops.OpsAccess;
import com.empire.investments.ops.OpsService;
import com.empire.investments.portal.PrivateStorage;
import com.fasterxml.jackson.databind.JsonNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.*;

/**
 * Bank charges on the solar business's outgoing transfers, worked out by the app and checked against the bank
 * statement each month.
 * <ul>
 *   <li>Every transfer out (from the start date in Settings) is charged once: CBN transfer fee, VAT on the fee,
 *       stamp duty (not on salaries) and the Cybersecurity Levy when it is on. Bank transfers on Expenses, Misc costs,
 *       Referral payments, Payroll and Loan repayments; Purchase order deposits and balances count as transfers.</li>
 *   <li>A misc cost's charges go on a "Bank charges" misc cost on the same PO / WO / assessment, so the job carries
 *       them. All the others go on one "Bank charges" expense for the month.</li>
 *   <li>Accounts submits the month's bank statement (file and its charge totals). From then on the month's expense
 *       follows the statement; the page shows the estimate, the statement and the difference.</li>
 *   <li>From the 5th, Accounts, Finance and admins are reminded until last month's statement is in.</li>
 * </ul>
 */
@Service
public class BankChargeService {

    private static final Logger log = LoggerFactory.getLogger(BankChargeService.class);
    static final ZoneId LAGOS = ZoneId.of("Africa/Lagos");
    static final String CAT = "Bank charges";
    static final String TRANSFER = "Bank transfer";
    static final String BY = "system (bank charges)";
    static final Set<String> TYPES = Set.of("application/pdf", "image/jpeg", "image/png", "image/webp", "image/heic", "image/heif",
            "text/csv", "application/vnd.ms-excel", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
    static final long MAX_BYTES = 10L * 1024 * 1024;

    private final OpsService ops;
    private final OpsAccess access;
    private final BankChargeEntryRepository entries;
    private final BankStatementRepository statements;
    private final PrivateStorage storage;
    private final Notifier notifier;
    private final DueReminderRepository reminders;

    public BankChargeService(OpsService ops, OpsAccess access, BankChargeEntryRepository entries, BankStatementRepository statements,
                             PrivateStorage storage, Notifier notifier, DueReminderRepository reminders) {
        this.ops = ops;
        this.access = access;
        this.entries = entries;
        this.statements = statements;
        this.storage = storage;
        this.notifier = notifier;
        this.reminders = reminders;
    }

    // ------------------------------------------------------------------ who

    public boolean allowed(User u) {
        return access.isAdmin(u) || access.isAccounts(u) || (u != null && u.getRole() == User.Role.STAFF && u.hasDepartment(User.Department.FINANCE));
    }

    private void require(User u) {
        if (!allowed(u)) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Bank charges are for Accounts, Finance and admins");
    }

    // ------------------------------------------------------------------ transfers

    /** One payment out found in the tabs. */
    record Transfer(String sheet, String key, String part, LocalDate date, double amount, boolean salary, String label,
                    Map<String, Object> row) {}

    static String s(Map<String, Object> r, String k) {
        Object v = r.get(k);
        return v == null ? "" : String.valueOf(v).trim();
    }

    static double n(Map<String, Object> r, String k) {
        Object v = r.get(k);
        if (v instanceof Number x) return x.doubleValue();
        try { return Double.parseDouble(s(r, k).replace(",", "")); } catch (Exception e) { return 0; }
    }

    static LocalDate d(Map<String, Object> r, String k) {
        String v = s(r, k);
        if (v.length() < 10) return null;
        try { return LocalDate.parse(v.substring(0, 10)); } catch (Exception e) { return null; }
    }

    static boolean transfer(Map<String, Object> r) {
        return TRANSFER.equalsIgnoreCase(s(r, "payment_method"));
    }

    /** The transfers out dated from {@code from} on (Purchase orders: dated from then; their payments are today's). */
    static List<Transfer> transfers(Map<String, List<Map<String, Object>>> data, LocalDate from, LocalDate today) {
        List<Transfer> out = new ArrayList<>();
        for (Map<String, Object> r : data.getOrDefault("Expenses", List.of())) {
            LocalDate dt = d(r, "date");
            if (!transfer(r) || CAT.equalsIgnoreCase(s(r, "category")) || dt == null || dt.isBefore(from)) continue;
            out.add(new Transfer("Expenses", s(r, "_key"), "pay", dt, n(r, "total_incl_vat"), false,
                    "Expense " + s(r, "expense_no") + ": " + s(r, "description") + (s(r, "payee_vendor").isEmpty() ? "" : " to " + s(r, "payee_vendor")), r));
        }
        for (Map<String, Object> r : data.getOrDefault("Misc_Costs", List.of())) {
            LocalDate dt = d(r, "payment_date") != null ? d(r, "payment_date") : d(r, "date");
            if (!transfer(r) || !"yes".equalsIgnoreCase(s(r, "paid")) || CAT.equalsIgnoreCase(s(r, "category")) || dt == null || dt.isBefore(from)) continue;
            out.add(new Transfer("Misc_Costs", s(r, "_key"), "pay", dt, n(r, "total_incl_vat"), false,
                    "Misc cost " + s(r, "cost_id") + ": " + s(r, "description") + (s(r, "payee").isEmpty() ? "" : " to " + s(r, "payee")), r));
        }
        for (Map<String, Object> r : data.getOrDefault("Referral_Payments", List.of())) {
            LocalDate dt = d(r, "date_paid");
            if (!transfer(r) || dt == null || dt.isBefore(from)) continue;
            out.add(new Transfer("Referral_Payments", s(r, "_key"), "pay", dt, n(r, "amount_paid"), false,
                    "Referral payment " + s(r, "payment_no") + " to " + s(r, "marketer"), r));
        }
        for (Map<String, Object> r : data.getOrDefault("Payroll", List.of())) {
            LocalDate dt = d(r, "date_paid");
            if (!transfer(r) || !"paid".equalsIgnoreCase(s(r, "status")) || dt == null || dt.isBefore(from)) continue;
            out.add(new Transfer("Payroll", s(r, "_key"), "pay", dt, n(r, "net_pay"), true,
                    "Salary " + s(r, "payslip_no") + " to " + s(r, "employee"), r));
        }
        for (Map<String, Object> r : data.getOrDefault("Loan_Payments", List.of())) {
            LocalDate dt = d(r, "date_paid");
            if (!transfer(r) || dt == null || dt.isBefore(from)) continue;
            out.add(new Transfer("Loan_Payments", s(r, "_key"), "pay", dt, n(r, "amount_paid"), false,
                    "Loan repayment " + s(r, "payment_id") + " to " + s(r, "lender"), r));
        }
        for (Map<String, Object> r : data.getOrDefault("Purchase_Orders", List.of())) {
            LocalDate dt = d(r, "po_date");
            if (dt == null || dt.isBefore(from)) continue;
            String who = "PO " + s(r, "po_no") + " to " + s(r, "supplier");
            if (n(r, "deposit_paid") > 0) out.add(new Transfer("Purchase_Orders", s(r, "_key"), "deposit", today, n(r, "deposit_paid"), false, who + " (deposit)", r));
            if (n(r, "balance_paid") > 0) out.add(new Transfer("Purchase_Orders", s(r, "_key"), "balance", today, n(r, "balance_paid"), false, who + " (balance)", r));
        }
        return out;
    }

    LocalDate startDate(JsonNode s) {
        try { return LocalDate.parse(s.path("bankChargesFrom").asText("2026-12-18")); } catch (Exception e) { return LocalDate.of(2026, 12, 18); }
    }

    // ------------------------------------------------------------------ sync

    /** Charges every transfer not charged yet and brings the months' Bank charges expenses up to date. */
    public synchronized Map<String, Object> sync() {
        LocalDate today = LocalDate.now(LAGOS);
        JsonNode settings = ops.settings();
        BankChargeRules rules = BankChargeRules.from(settings);
        Set<String> touched = new TreeSet<>();
        int added = 0;
        for (Transfer t : transfers(ops.computedAll(), startDate(settings), today)) {
            if (t.amount() <= 0 || t.key().isEmpty()) continue;
            List<BankChargeEntry> had = entries.findBySourceSheetAndSourceKeyAndPart(t.sheet(), t.key(), t.part());
            double done = had.stream().mapToDouble(BankChargeEntry::getAmount).sum();
            boolean partPaid = t.sheet().equals("Purchase_Orders");
            // other tabs: one transfer per record; purchase orders: each increase in the amount paid is another transfer
            double amount = partPaid ? t.amount() - done : (had.isEmpty() ? t.amount() : 0);
            if (amount <= 1) continue;
            BankChargeRules.Charge c = rules.on(amount, t.salary());
            BankChargeEntry e = new BankChargeEntry();
            e.setEntryKey(t.sheet() + "|" + t.key() + "|" + t.part() + "|" + (had.size() + 1));
            e.setMonth(YearMonth.from(t.date()).toString());
            e.setSourceSheet(t.sheet());
            e.setSourceKey(t.key());
            e.setPart(t.part());
            e.setTxDate(t.date());
            e.setAmount(amount);
            e.setFee(c.fee());
            e.setVat(c.vat());
            e.setStamp(c.stamp());
            e.setLevy(c.levy());
            e.setLabel(cut(t.label() + (had.isEmpty() ? "" : " (further payment)"), 200));
            e.setCreatedAt(LocalDateTime.now(LAGOS));
            if (t.sheet().equals("Misc_Costs")) e.setChargedTo(miscCharge(t, c));
            entries.save(e);
            touched.add(e.getMonth());
            added++;
        }
        // keep every month with charges current (a statement or a settings change may have changed it)
        for (BankChargeEntry e : entries.findAll()) touched.add(e.getMonth());
        for (BankStatement st : statements.findAll()) touched.add(st.getMonth());
        for (String m : touched) bookMonth(m, today);
        if (added > 0) log.info("Bank charges: {} new transfer(s) charged", added);
        return Map.of("added", added, "months", touched.size());
    }

    /** A bank charges misc cost on the same PO / WO / assessment as the misc cost paid. Returns its key. */
    private String miscCharge(Transfer t, BankChargeRules.Charge c) {
        Map<String, Object> r = t.row(), v = new LinkedHashMap<>();
        v.put("date", t.date().toString());
        for (String k : List.of("po_no", "wo_no", "assessment_id")) if (!s(r, k).isEmpty()) v.put(k, s(r, k));
        v.put("category", CAT);
        v.put("description", cut("Bank charges on the transfer for " + s(r, "cost_id") + " (" + breakdown(c) + ")", 250));
        v.put("payee", "Bank");
        v.put("amount_excl_vat", round2(c.fee() + c.stamp() + c.levy()));
        v.put("vat_applies", c.vat() > 0 ? "Yes" : "No");
        if (c.vat() > 0) v.put("vat_override", c.vat());
        v.put("paid", "Yes");
        v.put("payment_date", t.date().toString());
        v.put("payment_method", "Direct debit");
        v.put("reference_receipt_no", "BANK-" + s(r, "cost_id"));
        v.put("notes", "Added by the app from the bank charges rules. Checked against the bank statement each month.");
        return ops.systemCreate("Misc_Costs", v, BY);
    }

    static String breakdown(BankChargeRules.Charge c) {
        StringBuilder b = new StringBuilder(String.format("fee ₦%,.2f + VAT ₦%,.2f", c.fee(), c.vat()));
        if (c.stamp() > 0) b.append(String.format(" + stamp duty ₦%,.2f", c.stamp()));
        if (c.levy() > 0) b.append(String.format(" + cyber levy ₦%,.2f", c.levy()));
        return b.toString();
    }

    /** The month's figures: estimate from the transfers, split into what goes on misc costs and on the expense. */
    record Totals(int count, double fee, double vat, double stamp, double levy, double miscFee, double miscVat, double miscOther) {
        double total() { return fee + vat + stamp + levy; }
        double miscTotal() { return miscFee + miscVat + miscOther; }
    }

    Totals totals(List<BankChargeEntry> list) {
        int count = 0;
        double fee = 0, vat = 0, stamp = 0, levy = 0, mf = 0, mv = 0, mo = 0;
        for (BankChargeEntry e : list) {
            count++;
            fee += e.getFee(); vat += e.getVat(); stamp += e.getStamp(); levy += e.getLevy();
            if (e.getSourceSheet().equals("Misc_Costs")) { mf += e.getFee(); mv += e.getVat(); mo += e.getStamp() + e.getLevy(); }
        }
        return new Totals(count, round2(fee), round2(vat), round2(stamp), round2(levy), round2(mf), round2(mv), round2(mo));
    }

    /** Creates or updates the month's Bank charges expense: the estimate, or the statement once it is in. */
    private void bookMonth(String month, LocalDate today) {
        List<BankChargeEntry> list = entries.findByMonthOrderByTxDateAscIdAsc(month);
        Totals t = totals(list);
        BankStatement st = statements.findByMonth(month).orElse(null);
        double net, vat;
        String basis;
        if (st != null && st.submitted()) {
            net = nz(st.getStmtFees()) + nz(st.getStmtStamp()) + nz(st.getStmtLevy()) - t.miscFee() - t.miscOther();
            vat = nz(st.getStmtVat()) - t.miscVat();
            basis = "From the bank statement, less the bank charges already on misc costs.";
        } else {
            net = t.fee() + t.stamp() + t.levy() - t.miscFee() - t.miscOther();
            vat = t.vat() - t.miscVat();
            basis = "Estimated by the app from " + t.count() + " transfer(s); replaced by the bank statement figures once Accounts submits it.";
        }
        net = Math.max(0, round2(net));
        vat = Math.max(0, round2(vat));
        String key = st == null ? null : st.getExpenseKey();
        if (net + vat <= 0 && key == null) return;
        YearMonth ym = YearMonth.parse(month);
        LocalDate day = ym.atEndOfMonth().isAfter(today) ? today : ym.atEndOfMonth();
        Map<String, Object> v = new LinkedHashMap<>();
        v.put("date", day.toString());
        v.put("category", CAT);
        v.put("cost_type", "Recurring");
        v.put("description", "Bank charges for " + ym.getMonth().getDisplayName(java.time.format.TextStyle.FULL, Locale.ENGLISH) + " " + ym.getYear()
                + " (transfer fees, VAT on fees, stamp duty" + (t.levy() > 0 || (st != null && nz(st.getStmtLevy()) > 0) ? ", cyber levy" : "") + ")");
        v.put("payee_vendor", "Bank");
        v.put("amount_excl_vat", net);
        v.put("vat_applies", vat > 0 ? "Yes" : "No");
        v.put("vat_override", vat);
        v.put("payment_method", "Direct debit");
        v.put("reference_receipt_no", "BANK-" + month);
        v.put("notes", "Kept up to date by the app (Bank charges page). " + basis);
        if (key == null || !ops.systemUpdate("Expenses", key, v, BY)) {
            key = ops.systemCreate("Expenses", v, BY);
            if (st == null) { st = new BankStatement(); st.setMonth(month); }
            st.setExpenseKey(key);
            statements.save(st);
        }
        for (BankChargeEntry e : list)
            if (e.getChargedTo() == null && !e.getSourceSheet().equals("Misc_Costs")) { e.setChargedTo(key); entries.save(e); }
    }

    // ------------------------------------------------------------------ page

    public Map<String, Object> months(User u) {
        require(u);
        LocalDate today = LocalDate.now(LAGOS);
        LocalDate from = startDate(ops.settings());
        Map<String, List<BankChargeEntry>> by = new TreeMap<>(Comparator.reverseOrder());
        for (BankChargeEntry e : entries.findAll()) by.computeIfAbsent(e.getMonth(), k -> new ArrayList<>()).add(e);
        // every month since the start, so a month with no transfers can still take its statement
        for (YearMonth m = YearMonth.from(from); !m.isAfter(YearMonth.from(today)); m = m.plusMonths(1))
            by.computeIfAbsent(m.toString(), k -> new ArrayList<>());
        List<Map<String, Object>> out = new ArrayList<>();
        for (var en : by.entrySet()) out.add(monthView(en.getKey(), en.getValue(), today));
        BankChargeRules r = BankChargeRules.from(ops.settings());
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("months", out);
        res.put("from", from.toString());
        res.put("rules", Map.of("tier1Max", r.tier1Max(), "fee1", r.fee1(), "tier2Max", r.tier2Max(), "fee2", r.fee2(), "fee3", r.fee3(),
                "vatRate", r.vatRate(), "stamp", r.stamp(), "stampFrom", r.stampFrom(), "levyOn", r.levyOn(), "levyPct", r.levyPct()));
        return res;
    }

    Map<String, Object> monthView(String month, List<BankChargeEntry> list, LocalDate today) {
        Totals t = totals(list);
        BankStatement st = statements.findByMonth(month).orElse(null);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("month", month);
        m.put("transfers", t.count());
        m.put("fee", t.fee());
        m.put("vat", t.vat());
        m.put("stamp", t.stamp());
        m.put("levy", t.levy());
        m.put("estimate", round2(t.total()));
        m.put("onMisc", round2(t.miscTotal()));
        m.put("expenseKey", st == null ? null : st.getExpenseKey());
        boolean in = st != null && st.submitted();
        m.put("statementIn", in);
        m.put("statementDue", !in && statementDue(month, today));
        if (in) {
            double total = round2(nz(st.getStmtFees()) + nz(st.getStmtVat()) + nz(st.getStmtStamp()) + nz(st.getStmtLevy()));
            Map<String, Object> s = new LinkedHashMap<>();
            s.put("fees", st.getStmtFees());
            s.put("vat", st.getStmtVat());
            s.put("stamp", st.getStmtStamp());
            s.put("levy", st.getStmtLevy());
            s.put("total", total);
            s.put("fileName", st.getFileName());
            s.put("hasFile", st.getStorageKey() != null);
            s.put("notes", st.getNotes());
            s.put("submittedBy", st.getSubmittedBy());
            s.put("submittedAt", st.getSubmittedAt() == null ? null : st.getSubmittedAt().toString());
            m.put("statement", s);
            m.put("difference", round2(total - t.total()));
        }
        return m;
    }

    /** A finished month's statement is due from the 5th of the next month. */
    static boolean statementDue(String month, LocalDate today) {
        return !today.isBefore(YearMonth.parse(month).plusMonths(1).atDay(5));
    }

    public List<Map<String, Object>> transfersOf(User u, String month) {
        require(u);
        checkMonth(month);
        List<Map<String, Object>> out = new ArrayList<>();
        for (BankChargeEntry e : entries.findByMonthOrderByTxDateAscIdAsc(month)) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("date", e.getTxDate() == null ? null : e.getTxDate().toString());
            m.put("sheet", e.getSourceSheet());
            m.put("key", e.getSourceKey());
            m.put("label", e.getLabel());
            m.put("amount", e.getAmount());
            m.put("fee", e.getFee());
            m.put("vat", e.getVat());
            m.put("stamp", e.getStamp());
            m.put("levy", e.getLevy());
            m.put("total", round2(e.total()));
            m.put("chargedTo", e.getChargedTo());
            out.add(m);
        }
        return out;
    }

    public Map<String, Object> submit(User u, String month, MultipartFile file, Double fees, Double vat, Double stamp, Double levy, String notes) throws IOException {
        require(u);
        checkMonth(month);
        if (fees == null || vat == null || stamp == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Type the statement's transfer fees, VAT and stamp duty for the month (0 where none)");
        for (Double x : new Double[]{fees, vat, stamp, levy}) if (x != null && (x < 0 || x > 100_000_000)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Check the amounts");
        BankStatement st = statements.findByMonth(month).orElseGet(() -> { BankStatement n = new BankStatement(); n.setMonth(month); return n; });
        if (file != null && !file.isEmpty()) {
            if (file.getSize() > MAX_BYTES) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Files must be 10 MB or smaller");
            String ct = file.getContentType() == null ? "" : file.getContentType().toLowerCase(Locale.ROOT);
            if (!TYPES.contains(ct)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Upload the statement as a PDF, a photo, CSV or Excel file");
            String name = Optional.ofNullable(file.getOriginalFilename()).orElse("statement").replaceAll("[^A-Za-z0-9._-]", "_");
            if (name.length() > 120) name = name.substring(name.length() - 120);
            String key = "bank-statements/" + month + "/" + UUID.randomUUID() + "-" + name;
            storage.put(key, file.getBytes(), ct);
            st.setFileName(name);
            st.setContentType(ct);
            st.setStorageKey(key);
            st.setSizeBytes(file.getSize());
        } else if (st.getStorageKey() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Attach the bank statement for the month");
        }
        st.setStmtFees(round2(fees));
        st.setStmtVat(round2(vat));
        st.setStmtStamp(round2(stamp));
        st.setStmtLevy(levy == null ? 0.0 : round2(levy));
        st.setNotes(notes == null || notes.isBlank() ? null : cut(notes.trim(), 1000));
        st.setSubmittedBy(u.getUsername());
        st.setSubmittedAt(LocalDateTime.now(LAGOS));
        statements.save(st);
        bookMonth(month, LocalDate.now(LAGOS));
        List<BankChargeEntry> list = entries.findByMonthOrderByTxDateAscIdAsc(month);
        Map<String, Object> view = monthView(month, list, LocalDate.now(LAGOS));
        Audit.note("Submitted a bank statement", "Bank charges " + month,
                String.format("Statement: fees ₦%,.2f, VAT ₦%,.2f, stamp duty ₦%,.2f, levy ₦%,.2f; app estimate ₦%,.2f; difference ₦%,.2f",
                        st.getStmtFees(), st.getStmtVat(), st.getStmtStamp(), st.getStmtLevy(), (Double) view.get("estimate"), (Double) view.get("difference")));
        return view;
    }

    public BankStatement file(User u, String month) {
        require(u);
        checkMonth(month);
        BankStatement st = statements.findByMonth(month).orElse(null);
        if (st == null || st.getStorageKey() == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "No statement for " + month);
        return st;
    }

    public byte[] bytes(BankStatement st) throws IOException {
        return storage.get(st.getStorageKey());
    }

    // ------------------------------------------------------------------ reminder

    /** From the 5th: last month's statement is due. Reminds on the 5th and every 3 days after until it is in. */
    public void remind(LocalDate today) {
        if (today.getDayOfMonth() < 5) return;
        YearMonth last = YearMonth.from(today).minusMonths(1);
        if (last.isBefore(YearMonth.from(startDate(ops.settings())))) return;
        String month = last.toString();
        if (statements.findByMonth(month).map(BankStatement::submitted).orElse(false)) return;
        if ((today.getDayOfMonth() - 5) % 3 != 0) return;
        String key = "bankstmt|" + month + "|" + today;
        if (reminders.existsByReminderKey(key)) return;
        String name = last.getMonth().getDisplayName(java.time.format.TextStyle.FULL, Locale.ENGLISH) + " " + last.getYear();
        Totals t = totals(entries.findByMonthOrderByTxDateAscIdAsc(month));
        notifier.send(notifier.staffOf(List.of(User.Department.ACCOUNTS, User.Department.FINANCE), true), null,
                "Bank statement for " + name + " is due",
                String.format("Upload the %s bank statement and type its charges. The app estimated ₦%,.2f on %d transfer(s).", name, t.total(), t.count()),
                "/staff/bank-charges/?m=" + month);
        DueReminder r = new DueReminder();
        r.setReminderKey(key);
        r.setSentAt(LocalDateTime.now(LAGOS));
        reminders.save(r);
    }

    // ------------------------------------------------------------------ bits

    static void checkMonth(String month) {
        try { YearMonth.parse(month); } catch (Exception e) { throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Month must look like 2026-12"); }
    }

    static double nz(Double v) { return v == null ? 0 : v; }
    static double round2(double v) { return Math.round(v * 100.0) / 100.0; }
    static String cut(String s, int n) { return s == null || s.length() <= n ? s : s.substring(0, n); }
}
