package com.empire.investments.portal;

import com.empire.investments.model.User;
import com.empire.investments.ops.OpsService;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.io.InputStream;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * The loan letter (super admins only, from the admin menu): one letter for the whole company confirming the loans it
 * received in a period, from the solar Loans tab and the Automobile Loans tab together, for one lender or for all of
 * them. Each loan's date, purpose, amount, interest and term come from its row; what was repaid by the end of the
 * period and what was still owed then come from the repayments dated up to that day (Loan repayments, Automobile loan
 * repayments). Nothing is made up: a blank on the row stays blank in the letter. As a PDF or a Word document, on
 * Empire's letterhead, with lines for the company and the lender to sign.
 */
@RestController
@RequestMapping("/api/loan-letter")
public class LoanLetter {

    private static final ZoneId LAGOS = ZoneId.of("Africa/Lagos");
    private static final DateTimeFormatter LONG = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.ENGLISH);
    private static final DateTimeFormatter SHORT = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH);
    static final String TITLE = "Confirmation of Loans to the Company";

    private final OpsService ops;
    private final byte[] logo, shell;

    public LoanLetter(OpsService ops) {
        this.ops = ops;
        this.logo = bytes("static/images/logo.png");
        this.shell = bytes("legal/agreement-shell.docx");
    }

    private static byte[] bytes(String path) {
        try (InputStream in = new ClassPathResource(path).getInputStream()) { return in.readAllBytes(); } catch (IOException e) { return null; }
    }

    /** One loan as the letter shows it. */
    record Loan(String business, String id, LocalDate received, String lender, String lenderType, String purpose, double amount,
                String rate, String term, String firstRepayment, double principalRepaid, double interestPaid) {
        double owed() { return Math.max(0, amount - principalRepaid); }
    }

    private void superAdmin(UserDetails p) {
        User u = p == null ? null : ops.user(p.getUsername());
        if (u == null || u.getRole() != User.Role.SUPER_ADMIN)
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "The loan letter is for super admins");
    }

    // ------------------------------------------------------------------ endpoints

    /** The lenders on either Loans tab, for the letter's lender list. */
    @GetMapping("/lenders")
    public List<String> lenders(@AuthenticationPrincipal UserDetails p) {
        superAdmin(p);
        return lenders(ops.booksData());
    }

    @GetMapping("/letter.pdf")
    public ResponseEntity<byte[]> pdf(@RequestParam String from, @RequestParam String to, @RequestParam(required = false) String lender,
                                      @AuthenticationPrincipal UserDetails p) {
        superAdmin(p);
        Parts x = parts(ops.booksData(), ops.settings(), day(from, "from"), day(to, "to"), lender, today());
        return PortalQuotes.pdfResponse(LetterDoc.pdf(logo, ops.settings(), TITLE, TITLE, x.meta, x.blocks, x.closing, false), x.file + ".pdf");
    }

    @GetMapping("/letter.docx")
    public ResponseEntity<byte[]> word(@RequestParam String from, @RequestParam String to, @RequestParam(required = false) String lender,
                                       @AuthenticationPrincipal UserDetails p) throws IOException {
        superAdmin(p);
        Parts x = parts(ops.booksData(), ops.settings(), day(from, "from"), day(to, "to"), lender, today());
        return ResponseEntity.ok().contentType(MediaType.parseMediaType(SalesAgreement.DOCX))
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(x.file + ".docx").build().toString())
                .header("X-Content-Type-Options", "nosniff")
                .body(LetterDoc.docx(shell, ops.settings(), TITLE, x.meta, x.blocks, x.closing));
    }

    private static LocalDate today() { return LocalDate.now(LAGOS); }

    private static LocalDate day(String v, String what) {
        LocalDate d = date(v);
        if (d == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Give the " + what + " date as YYYY-MM-DD");
        return d;
    }

    // ------------------------------------------------------------------ the figures

    static String s(Map<String, Object> r, String k) { return SalesAgreement.s(r, k); }

    static double num(Map<String, Object> r, String k) { return SalesAgreement.num(r, k); }

    static LocalDate date(String v) {
        if (v == null || v.isBlank()) return null;
        try { return LocalDate.parse(v.trim().length() >= 10 ? v.trim().substring(0, 10) : v.trim()); } catch (RuntimeException e) { return null; }
    }

    static String longDate(LocalDate d) { return d == null ? "" : d.format(LONG); }

    static String shortDate(LocalDate d) { return d == null ? "" : d.format(SHORT); }

    static String money(double v) { return String.format(Locale.ENGLISH, "%,.2f", v); }

    private static String key(String v) { return v == null ? "" : v.trim().toLowerCase(Locale.ROOT); }

    static List<String> lenders(Map<String, List<Map<String, Object>>> d) {
        TreeMap<String, String> out = new TreeMap<>();
        for (String sheet : List.of("Loans", "Auto_Loans"))
            for (Map<String, Object> r : d.getOrDefault(sheet, List.of())) if (!s(r, "lender").isEmpty()) out.putIfAbsent(key(s(r, "lender")), s(r, "lender"));
        return new ArrayList<>(out.values());
    }

    private static String rate(Object v, String method) {
        if (v == null || String.valueOf(v).isBlank()) return "";
        double r = num(Map.of("v", v), "v");
        String pct = String.format(Locale.ENGLISH, "%.2f", r <= 1 ? r * 100 : r).replaceAll("\\.?0+$", "") + "% a year";
        return method == null || method.isBlank() ? pct : pct + ", " + method.toLowerCase(Locale.ROOT);
    }

    private static String term(Map<String, Object> r) {
        double n = num(r, "term_months");
        return n <= 0 ? "" : String.format(Locale.ENGLISH, "%.0f month%s", n, n == 1 ? "" : "s");
    }

    /** The loans received from the lender (blank: any lender) between from and to, both days counted, oldest first. */
    static List<Loan> loans(Map<String, List<Map<String, Object>>> d, LocalDate from, LocalDate to, String lender) {
        String who = key(lender);
        // what was repaid on each loan by the end of the period: principal and interest, by business and loan ID
        Map<String, double[]> paid = new HashMap<>();
        for (Map<String, Object> p : d.getOrDefault("Loan_Payments", List.of())) {
            LocalDate when = date(s(p, "date_paid"));
            if (when == null || when.isAfter(to) || s(p, "loan_id").isEmpty()) continue;
            double[] a = paid.computeIfAbsent("S|" + key(s(p, "loan_id")), k -> new double[2]);
            a[0] += num(p, "principal");
            a[1] += num(p, "interest");
        }
        for (Map<String, Object> p : d.getOrDefault("Auto_Repayments", List.of())) {
            LocalDate when = date(s(p, "payment_date"));
            if (when == null || when.isAfter(to) || s(p, "loan_id").isEmpty()) continue;
            double[] a = paid.computeIfAbsent("A|" + key(s(p, "loan_id")), k -> new double[2]);
            a[0] += num(p, "principal_portion");
            a[1] += num(p, "interest_portion");
        }
        List<Loan> out = new ArrayList<>();
        for (Map<String, Object> r : d.getOrDefault("Loans", List.of())) {
            LocalDate got = date(s(r, "date_received"));
            if (got == null || got.isBefore(from) || got.isAfter(to) || (!who.isEmpty() && !who.equals(key(s(r, "lender"))))) continue;
            double[] a = paid.getOrDefault("S|" + key(s(r, "loan_id")), new double[2]);
            out.add(new Loan("Solar", s(r, "loan_id"), got, s(r, "lender"), s(r, "lender_type"), s(r, "purpose"), num(r, "amount_borrowed"),
                    rate(r.get("interest_rate_per_year"), s(r, "interest_method")), term(r), shortDate(date(s(r, "first_repayment_date"))), a[0], a[1]));
        }
        for (Map<String, Object> r : d.getOrDefault("Auto_Loans", List.of())) {
            LocalDate got = date(s(r, "date_received"));
            if (got == null || got.isBefore(from) || got.isAfter(to) || (!who.isEmpty() && !who.equals(key(s(r, "lender"))))) continue;
            double[] a = paid.getOrDefault("A|" + key(s(r, "loan_id")), new double[2]);
            out.add(new Loan("Automobile", s(r, "loan_id"), got, s(r, "lender"), "", s(r, "purpose_car_id"), num(r, "principal"),
                    rate(r.get("annual_interest_rate"), ""), term(r), shortDate(date(s(r, "first_payment_date"))), a[0], a[1]));
        }
        out.sort(Comparator.comparing(Loan::received).thenComparing(Loan::business).thenComparing(Loan::id));
        return out;
    }

    // ------------------------------------------------------------------ the letter

    record Parts(String meta, List<Map<String, Object>> blocks, String closing, String file) { }

    private static Map<String, Object> text(String x) { return Map.of("x", x); }

    private static Map<String, Object> bold(String b) { return Map.of("b", b); }

    private static Map<String, Object> head(String h) { return Map.of("h", h); }

    static Parts parts(Map<String, List<Map<String, Object>>> d, JsonNode st, LocalDate from, LocalDate to, String lender, LocalDate today) {
        if (to.isBefore(from)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The period ends before it starts");
        String company = st.path("companyName").asText("Empire International Limited");
        String rc = st.path("rcNumber").asText("").trim();
        List<Loan> loans = loans(d, from, to, lender);
        // the lender's name as the rows spell it (the list gives it that way; a typed one may differ in case)
        String who = lender == null || lender.isBlank() ? "" : loans.stream().map(Loan::lender).findFirst().orElse(lender.trim());
        String period = longDate(from) + " to " + longDate(to);
        boolean all = who.isEmpty();
        boolean solar = loans.stream().anyMatch(l -> l.business().equals("Solar")), auto = loans.stream().anyMatch(l -> l.business().equals("Automobile"));

        List<Map<String, Object>> b = new ArrayList<>();
        b.add(text("Date: " + longDate(today)));
        if (!all) b.add(text("To: " + who));
        b.add(text("Subject: loans received by " + company + " from " + (all ? "its lenders" : who) + ", " + period + "."));
        if (loans.isEmpty()) {
            b.add(text(company + "'s records show no loans received from " + (all ? "any lender" : who) + " between " + period + "."));
        } else {
            b.add(text("This letter confirms that " + company + (rc.isEmpty() ? "" : " (" + rc + ")") + " received the "
                    + (loans.size() == 1 ? "loan" : loans.size() + " loans") + " listed below from " + (all ? "the lenders named" : who)
                    + " between " + period + ", as recorded in the company's books. The company acknowledges that it received these sums"
                    + " and that they are repayable on the terms shown for each loan, less what has been repaid."));

            b.add(head("Loans received"));
            List<List<String>> rows = new ArrayList<>();
            List<String> top = new ArrayList<>(List.of("No.", "Date received", "Loan ID"));
            if (solar && auto) top.add("Business");
            if (all) top.add("Lender");
            top.addAll(List.of("Purpose", "Amount (NGN)", "Interest", "Term", "First repayment"));
            rows.add(top);
            int i = 0;
            for (Loan l : loans) {
                List<String> r = new ArrayList<>(List.of(String.valueOf(++i), shortDate(l.received()), l.id()));
                if (solar && auto) r.add(l.business());
                if (all) r.add(l.lender());
                r.addAll(List.of(l.purpose(), money(l.amount()), l.rate(), l.term(), l.firstRepayment()));
                rows.add(r);
            }
            List<Integer> w = new ArrayList<>(List.of(4, 11, 8));
            if (solar && auto) w.add(9);
            if (all) w.add(12);
            w.addAll(List.of(solar && auto || all ? 17 : 22, 11, 11, 8, 11));
            b.add(Map.of("table", rows, "widths", w));

            double total = 0, tSolar = 0, tAuto = 0, principal = 0, interest = 0, owed = 0;
            for (Loan l : loans) {
                total += l.amount();
                if (l.business().equals("Solar")) tSolar += l.amount(); else tAuto += l.amount();
                principal += l.principalRepaid();
                interest += l.interestPaid();
                owed += l.owed();
            }
            b.add(head("Summary"));
            List<List<String>> sum = new ArrayList<>();
            sum.add(List.of("", "Amount (NGN)"));
            sum.add(List.of("Number of loans", String.valueOf(loans.size())));
            if (solar && auto) {
                sum.add(List.of("Received for the solar business", money(tSolar)));
                sum.add(List.of("Received for the Automobile business", money(tAuto)));
            }
            sum.add(List.of("Total received, " + period, money(total)));
            sum.add(List.of("Principal repaid on these loans by " + longDate(to), money(principal)));
            sum.add(List.of("Interest paid on these loans by " + longDate(to), money(interest)));
            sum.add(List.of("Principal still owed on " + longDate(to), money(owed)));
            b.add(Map.of("table", sum, "widths", List.of(3, 1)));
            b.add(text("Interest, the term and the repayment dates are as recorded for each loan. Interest due but not yet paid is not"
                    + " included in the principal still owed."));
        }

        b.add(head("Signatures"));
        b.add(bold("For and on behalf of " + company));
        b.add(text("Name: ______________________________    Position: ______________________________"));
        b.add(text("Signature: __________________________    Date: __________________________________"));
        if (!loans.isEmpty()) {
            b.add(bold(all ? "Lender's acknowledgement (one per lender, if needed)" : "Acknowledged by the lender: " + who));
            b.add(text("I confirm that the loans above are correct."));
            b.add(text("Signature: __________________________    Date: __________________________________"));
        }

        String meta = "Period: " + period + "  ·  Lender: " + (all ? "all lenders" : who);
        String closing = "Prepared from " + company + "'s loan records on " + longDate(today) + ".";
        String file = "Loan-letter-" + from + "-to-" + to + (all ? "" : "-" + who.replaceAll("[^A-Za-z0-9]+", "-").replaceAll("^-|-$", ""));
        return new Parts(meta, b, closing, file);
    }
}
