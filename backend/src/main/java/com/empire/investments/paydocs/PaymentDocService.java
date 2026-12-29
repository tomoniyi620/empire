package com.empire.investments.paydocs;

import com.empire.investments.audit.Audit;
import com.empire.investments.model.User;
import com.empire.investments.ops.OpsAccess;
import com.empire.investments.ops.OpsSchema;
import com.empire.investments.ops.OpsService;
import com.empire.investments.portal.PrivateStorage;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.security.MessageDigest;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static com.empire.investments.ops.OpsCalculator.*;

/**
 * Payment documents: receipts and proofs of payment for money in and out, uploaded, read (PDF receipts), filed by
 * business, month and direction, and matched to the payment record they belong to. Linking a receipt fills in the
 * record's transaction ID and date where they are blank.
 */
@Service
public class PaymentDocService {

    private static final ZoneId LAGOS = ZoneId.of("Africa/Lagos");
    static final Set<String> BUSINESSES = Set.of("SOLAR", "AUTOMOBILE", "COMPANY");
    static final Set<String> TYPES = Set.of("application/pdf", "image/jpeg", "image/png", "image/webp", "image/heic", "image/heif");
    static final long MAX_BYTES = 10L * 1024 * 1024;

    /** A tab that records payments: where its date, amount, payer/payee and transaction ID are. An amount key may add
     *  columns ("deposit_paid+balance_paid") and a date key may fall back ("actual_completion|date_issued").
     *  multi: the record covers several payments (a PO's deposit and balance, a car's purchase, shipping and duty), so
     *  it can hold several receipts, each for part of the amount. */
    record Source(String sheet, String business, String dir, String dateKey, String amountKey, String partyKey, String refKey, String label, boolean multi) {
        Source(String sheet, String business, String dir, String dateKey, String amountKey, String partyKey, String refKey, String label) {
            this(sheet, business, dir, dateKey, amountKey, partyKey, refKey, label, false);
        }
    }

    static final List<Source> SOURCES = List.of(
            new Source("Payments", "SOLAR", "IN", "date", "amount", "customer", "reference_receipt_no", "Customer payment"),
            new Source("Referral_Payments", "SOLAR", "OUT", "date_paid", "amount_paid", "marketer", "reference", "Marketer payment"),
            new Source("Expenses", "SOLAR", "OUT", "date", "total_incl_vat", "payee_vendor", "reference_receipt_no", "Expense"),
            new Source("Misc_Costs", "SOLAR", "OUT", "payment_date", "total_incl_vat", "payee", "reference_receipt_no", "Misc cost"),
            new Source("Payroll", "SOLAR", "OUT", "date_paid", "net_pay", "employee", "reference", "Salary"),
            new Source("Loan_Payments", "SOLAR", "OUT", "date_paid", "amount_paid", "lender", "reference", "Loan repayment"),
            new Source("Purchase_Orders", "SOLAR", "OUT", "po_date", "deposit_paid+balance_paid", "supplier", null, "Payment to supplier (PO)", true),
            // what the carrier was paid for a supplier delivery (owner, 2026-12-28); the dates on the delivery are never changed by a receipt
            new Source("Deliveries", "SOLAR", "OUT", "date_arrived|date_shipped", "actual_cost", "carrier", null, "Delivery cost (carrier)"),
            new Source("Work_Orders", "SOLAR", "OUT", "actual_completion|date_issued", "paid_to_technician", "technician", null, "Technician pay (WO)", true),
            new Source("Technician_Bonuses", "SOLAR", "OUT", "date_paid", "amount_paid", "technician", "reference", "Technician bonus"),
            new Source("PDC_Register", "SOLAR", "IN", "cheque_date", "amount", "customer", "cheque_no", "Post-dated cheque"),
            new Source("Loans", "SOLAR", "IN", "date_received", "amount_borrowed", "lender", null, "Loan received"),
            new Source("Auto_Buyer_Payments", "AUTOMOBILE", "IN", "payment_date", "amount_received", "buyer_name", "reference_receipt", "Car buyer payment"),
            new Source("Auto_Vendor_Payments", "AUTOMOBILE", "IN", "date_received", "amount_received", "vendor_operator", "reference", "Fleet operator payment"),
            new Source("Auto_Client_Loan_Repayments", "AUTOMOBILE", "IN", "date_paid", "amount", "client", "reference", "Client repayment"),
            new Source("Auto_Supplier_Payments", "AUTOMOBILE", "OUT", "payment_date", "amount", "supplier_name", "reference_receipt", "Supplier payment"),
            new Source("Auto_Client_Payments", "AUTOMOBILE", "OUT", "date_paid", "amount_paid_to_client", "client_owner", "reference", "Payment to car owner"),
            new Source("Auto_Client_Loans", "AUTOMOBILE", "OUT", "date_given", "amount", "paid_by_company_to", null, "Payment on client's behalf"),
            new Source("Auto_Marketer_Payments", "AUTOMOBILE", "OUT", "date_paid", "amount", "marketer", "reference", "Marketer payment"),
            new Source("Auto_Payroll", "AUTOMOBILE", "OUT", "date_paid", "net_pay", "employee", "reference", "Salary"),
            new Source("Auto_Repayments", "AUTOMOBILE", "OUT", "payment_date", "amount_paid", "loan_id", "reference", "Loan repayment"),
            new Source("Auto_Expenses", "AUTOMOBILE", "OUT", "date", "amount", "description", "receipt_ref", "Expense"),
            new Source("Auto_Vehicles", "AUTOMOBILE", "OUT", "purchase_date", "total_landed_cost", "seller_auction", null, "Car purchase, shipping and landing", true),
            new Source("Auto_Loans", "AUTOMOBILE", "IN", "date_received", "principal", "lender", null, "Loan received"),
            new Source("Company_Fixed_Assets", "COMPANY", "OUT", "date_acquired", "cost", "description", null, "Asset bought"),
            new Source("Company_Entries", "COMPANY", null, "date", "total_incl_vat", "description", "reference", "Other entry"),
            new Source("Company_VAT_Payments", "COMPANY", "OUT", "date_paid", "amount_paid", null, "receipt_ref", "VAT paid to NRS"),
            new Source("Company_Tax_Payments", "COMPANY", "OUT", "date_paid", "amount_paid", null, "receipt_ref", "Income tax paid to NRS"));

    private final PaymentDocRepository repo;
    private final PrivateStorage storage;
    private final OpsService ops;
    private final OpsAccess access;
    private final OpsSchema schema;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    com.empire.investments.notify.Notifier notifier;

    public PaymentDocService(PaymentDocRepository repo, PrivateStorage storage, OpsService ops, OpsAccess access, OpsSchema schema) {
        this.repo = repo;
        this.storage = storage;
        this.ops = ops;
        this.access = access;
        this.schema = schema;
    }

    // ---------------------------------------------------------------- who may see what

    /** Admins: all; Automobile staff: Automobile; other solar staff who can see a solar payment tab: solar. */
    public Set<String> businesses(User u) {
        if (access.isAdmin(u) || access.isAccounts(u)) return new LinkedHashSet<>(List.of("SOLAR", "AUTOMOBILE", "COMPANY"));
        if (u.getRole() != User.Role.STAFF || u.departments().isEmpty()) return Set.of();
        Set<String> out = new LinkedHashSet<>();
        if (!sources(u, "SOLAR").isEmpty()) out.add("SOLAR");
        if (u.inAuto()) out.add("AUTOMOBILE");
        return out;
    }

    /**
     * Admins and Finance see every document of their businesses. Other staff see the ones they uploaded and those
     * linked to a payment tab they can open (so salary slips stay with Finance and admins).
     */
    private boolean canSee(User u, PaymentDoc d) {
        if (access.isAdmin(u) || u.hasDepartment(User.Department.FINANCE)) return true;
        if ("AUTOMOBILE".equals(d.getBusiness()) && u.hasAnyDepartment(User.Department.AUTOMOBILE, User.Department.AUTO_FINANCE)) return true;
        // Accounts and Audit: every document except those on tabs it cannot open (salary slips while payroll is off)
        if (access.isAccounts(u)) return d.getLinkedSheet() == null || access.canView(u, d.getLinkedSheet());
        if (u.getUsername().equals(d.getUploadedBy())) return true;
        return d.getLinkedSheet() != null && access.canView(u, d.getLinkedSheet());
    }

    private Set<String> require(User u) {
        Set<String> b = businesses(u);
        if (b.isEmpty()) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You do not have access to payment documents");
        return b;
    }

    private PaymentDoc doc(User u, Long id) {
        PaymentDoc d = repo.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        if (!require(u).contains(d.getBusiness()) || !canSee(u, d)) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        return d;
    }

    private List<Source> sources(User u, String business) {
        List<Source> out = new ArrayList<>();
        for (Source s : SOURCES)
            if (s.business().equals(business) && schema.exists(s.sheet()) && access.canView(u, s.sheet())) out.add(s);
        return out;
    }

    private static Source source(String sheet) {
        return SOURCES.stream().filter(s -> s.sheet().equals(sheet)).findFirst().orElse(null);
    }

    // ---------------------------------------------------------------- reading rows

    private static String dir(Source s, Map<String, Object> r) {
        if (s.dir() != null) return s.dir();
        return "income".equalsIgnoreCase(str(r, "type")) ? "IN" : "OUT";
    }

    private static String party(Source s, Map<String, Object> r) {
        if (s.partyKey() == null) return s.label().contains("NRS") ? "NRS" : "";
        return str(r, s.partyKey());
    }

    private String title(String sheet) {
        String t = schema.exists(sheet) ? schema.sheet(sheet).path("title").asText("") : "";
        return t.isEmpty() ? sheet : t;
    }

    private Map<String, Object> rowView(Source s, Map<String, Object> r) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("sheet", s.sheet());
        m.put("title", title(s.sheet()));
        m.put("kind", s.label());
        m.put("key", str(r, "_key"));
        LocalDate when = date(r, s.dateKey());
        m.put("date", when == null ? "" : when.toString());
        m.put("amount", num(r, s.amountKey()));
        m.put("party", party(s, r));
        m.put("direction", dir(s, r));
        m.put("reference", s.refKey() == null ? "" : str(r, s.refKey()));
        m.put("multi", s.multi());
        return m;
    }

    // ---------------------------------------------------------------- list, sorted into months

    public Map<String, Object> list(User u, String business, String month, String direction, String status, String q) {
        Set<String> allowed = require(u);
        Set<String> want = business == null || business.isBlank() ? allowed : Set.of(business.toUpperCase(Locale.ROOT));
        if (!allowed.containsAll(want)) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        Map<String, List<Map<String, Object>>> data = ops.computedAll();
        String text = q == null ? "" : q.trim().toLowerCase(Locale.ROOT);
        List<Map<String, Object>> docs = new ArrayList<>();
        Map<String, Integer> months = new TreeMap<>(Comparator.reverseOrder());
        for (PaymentDoc d : repo.findByBusinessInOrderByDocDateDescIdDesc(want)) {
            if (!canSee(u, d)) continue;
            String m = monthOf(d);
            months.merge(m, 1, Integer::sum);
            if (month != null && !month.isBlank() && !month.equals(m)) continue;
            if (direction != null && !direction.isBlank() && !direction.equalsIgnoreCase(String.valueOf(d.getDirection()))) continue;
            boolean linked = d.getLinkedSheet() != null;
            if ("matched".equalsIgnoreCase(status) && !linked) continue;
            if ("unmatched".equalsIgnoreCase(status) && linked) continue;
            if ("portal".equalsIgnoreCase(status) && !"PORTAL".equals(d.getOrigin())) continue;
            if ("claims".equalsIgnoreCase(status) && !"CLAIM".equals(d.getOrigin())) continue;
            if (!text.isEmpty() && !(String.join(" ", Objects.toString(d.getParty(), ""), Objects.toString(d.getTransactionRef(), ""),
                    Objects.toString(d.getNotes(), ""), Objects.toString(d.getFileName(), ""), Objects.toString(d.getLinkedKey(), ""),
                    d.getAmount() == null ? "" : String.format("%.0f", d.getAmount()))).toLowerCase(Locale.ROOT).contains(text)) continue;
            docs.add(view(d, data));
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("docs", docs);
        out.put("months", months);
        out.put("businesses", allowed);
        return out;
    }

    static String monthOf(PaymentDoc d) {
        LocalDate x = d.getDocDate() != null ? d.getDocDate() : d.getUploadedAt().toLocalDate();
        return YearMonth.from(x).toString();
    }

    Map<String, Object> view(PaymentDoc d, Map<String, List<Map<String, Object>>> data) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", d.getId());
        m.put("business", d.getBusiness());
        m.put("direction", d.getDirection());
        m.put("date", d.getDocDate() == null ? null : d.getDocDate().toString());
        m.put("month", monthOf(d));
        m.put("amount", d.getAmount());
        m.put("party", d.getParty());
        m.put("transactionRef", d.getTransactionRef());
        m.put("notes", d.getNotes());
        m.put("fileName", d.getFileName());
        m.put("contentType", d.getContentType());
        m.put("size", d.getSizeBytes());
        m.put("readFrom", d.getReadFrom());
        m.put("uploadedBy", d.getUploadedBy());
        m.put("uploadedAt", d.getUploadedAt().toString());
        m.put("linkedSheet", d.getLinkedSheet());
        m.put("linkedKey", d.getLinkedKey());
        m.put("linkedBy", d.getLinkedBy());
        m.put("filled", d.getFilled());
        m.put("origin", d.getOrigin());
        m.put("submitterRole", d.getSubmitterRole());
        m.put("claimStatus", d.getClaimStatus());
        m.put("decidedBy", d.getDecidedBy());
        m.put("decisionNote", d.getDecisionNote());
        m.put("paidRef", d.getPaidRef());
        m.put("paidOn", d.getPaidOn() == null ? null : d.getPaidOn().toString());
        if (d.getLinkedSheet() != null && data != null) {
            Source s = source(d.getLinkedSheet());
            Map<String, Object> r = s == null ? null : data.getOrDefault(s.sheet(), List.of()).stream()
                    .filter(x -> d.getLinkedKey().equals(x.get("_key"))).findFirst().orElse(null);
            m.put("linked", r == null ? null : rowView(s, r));
        }
        return m;
    }

    // ---------------------------------------------------------------- upload and read

    @Transactional
    public Map<String, Object> upload(User u, String business, MultipartFile file) throws IOException {
        Set<String> allowed = require(u);
        String b = business == null || business.isBlank() ? allowed.iterator().next() : business.toUpperCase(Locale.ROOT);
        if (!allowed.contains(b)) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You cannot file documents for " + b);
        Stored st = store(u.getUsername(), b, file, null);
        PaymentDoc d = st.doc();
        ReceiptReader.Parsed p = st.parsed();
        repo.save(d);
        Audit.note("Uploaded a payment document", "Payment document #" + d.getId() + " (" + b + ")",
                d.getFileName() + (p == null ? "" : "; read: date " + d.getDocDate() + ", amount " + d.getAmount() + ", ref " + d.getTransactionRef()
                        + ", party " + d.getParty()));
        Map<String, Object> out = new LinkedHashMap<>(view(d, null));
        out.put("read", p != null);
        if (p != null) {
            out.put("sender", p.sender());
            out.put("beneficiary", p.beneficiary());
        }
        out.put("warnings", warnings(d));
        out.put("suggestions", suggestions(u, d));
        return out;
    }

    record Stored(PaymentDoc doc, ReceiptReader.Parsed parsed) {}

    /** Checks and stores the file and reads a PDF receipt; the document is not saved yet. */
    Stored store(String uploader, String b, MultipartFile file, String origin) throws IOException {
        if (file == null || file.isEmpty()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose a file");
        if (file.getSize() > MAX_BYTES) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Files must be 10 MB or smaller");
        String ct = file.getContentType() == null ? "" : file.getContentType().toLowerCase(Locale.ROOT);
        if (!TYPES.contains(ct)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Upload a PDF or a photo (JPG, PNG, WEBP, HEIC)");
        byte[] bytes = file.getBytes();
        String sha = sha256(bytes);
        Optional<PaymentDoc> same = repo.findFirstBySha256(sha);
        if (same.isPresent())
            throw new ResponseStatusException(HttpStatus.CONFLICT, "This file is already filed (document #" + same.get().getId() + ")");

        String original = Optional.ofNullable(file.getOriginalFilename()).orElse("receipt").replaceAll("[^A-Za-z0-9._-]", "_");
        if (original.length() > 120) original = original.substring(original.length() - 120);
        LocalDateTime now = LocalDateTime.now(LAGOS);
        String key = "payment-docs/" + b.toLowerCase(Locale.ROOT) + "/" + (origin == null ? "" : origin.toLowerCase(Locale.ROOT) + "/")
                + now.getYear() + "/" + UUID.randomUUID() + "-" + original;
        storage.put(key, bytes, ct);

        PaymentDoc d = new PaymentDoc();
        d.setUploadedAt(now);
        d.setUploadedBy(uploader);
        d.setBusiness(b);
        d.setOrigin(origin);
        d.setFileName(original);
        d.setContentType(ct);
        d.setSizeBytes(bytes.length);
        d.setStorageKey(key);
        d.setSha256(sha);
        ReceiptReader.Parsed p = null;
        if (ct.equals("application/pdf")) {
            String text = ReceiptReader.pdfText(bytes);
            if (!text.isBlank()) {
                p = ReceiptReader.parse(text);
                d.setExtractedText(text.length() > 20000 ? text.substring(0, 20000) : text);
            }
        }
        d.setReadFrom(p == null ? "Typed in" : "PDF text");
        if (p != null) {
            d.setDocDate(p.date());
            d.setAmount(p.amount());
            d.setTransactionRef(p.reference());
            d.setDirection(p.direction());
            d.setParty(p.party() == null ? null : p.party().length() > 150 ? p.party().substring(0, 150) : p.party());
        }
        return new Stored(d, p);
    }

    List<String> warnings(PaymentDoc d) {
        List<String> w = new ArrayList<>();
        if (d.getTransactionRef() != null && !d.getTransactionRef().isBlank())
            for (PaymentDoc o : repo.findByTransactionRefIgnoreCase(d.getTransactionRef()))
                if (!o.getId().equals(d.getId())) w.add("Transaction ID " + d.getTransactionRef() + " is also on document #" + o.getId() + ": it may be the same payment.");
        return w;
    }

    private static String sha256(byte[] b) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(b));
        } catch (Exception e) {
            return null;
        }
    }

    // ---------------------------------------------------------------- edit the details

    @Transactional
    public Map<String, Object> update(User u, Long id, Map<String, Object> body) {
        PaymentDoc d = doc(u, id);
        Map<String, Object> before = Map.of("business", s(d.getBusiness()), "direction", s(d.getDirection()), "date", s(d.getDocDate()),
                "amount", s(d.getAmount()), "party", s(d.getParty()), "transactionRef", s(d.getTransactionRef()), "notes", s(d.getNotes()));
        if (body.containsKey("business")) {
            String b = String.valueOf(body.get("business")).toUpperCase(Locale.ROOT);
            if (!require(u).contains(b)) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
            if (!b.equals(d.getBusiness()) && d.getLinkedSheet() != null)
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Unlink it from its payment record before moving it to another business");
            d.setBusiness(b);
        }
        if (body.containsKey("direction")) {
            String v = blank(body.get("direction"));
            d.setDirection(v == null ? null : v.toUpperCase(Locale.ROOT).equals("IN") ? "IN" : "OUT");
        }
        if (body.containsKey("date")) {
            String v = blank(body.get("date"));
            try { d.setDocDate(v == null ? null : LocalDate.parse(v.substring(0, Math.min(10, v.length())))); }
            catch (Exception e) { throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Give the date as YYYY-MM-DD"); }
        }
        if (body.containsKey("amount")) {
            String v = blank(body.get("amount"));
            try { d.setAmount(v == null ? null : Double.parseDouble(v.replace(",", ""))); }
            catch (Exception e) { throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The amount must be a number"); }
        }
        if (body.containsKey("party")) d.setParty(cut(blank(body.get("party")), 150));
        if (body.containsKey("transactionRef")) d.setTransactionRef(cut(blank(body.get("transactionRef")), 80));
        if (body.containsKey("notes")) d.setNotes(cut(blank(body.get("notes")), 500));
        repo.save(d);
        Map<String, Object> after = Map.of("business", s(d.getBusiness()), "direction", s(d.getDirection()), "date", s(d.getDocDate()),
                "amount", s(d.getAmount()), "party", s(d.getParty()), "transactionRef", s(d.getTransactionRef()), "notes", s(d.getNotes()));
        Audit.note("Changed a payment document's details", "Payment document #" + d.getId(), Audit.diff(before, after));
        Map<String, Object> out = new LinkedHashMap<>(view(d, ops.computedAll()));
        out.put("warnings", warnings(d));
        return out;
    }

    static String str(Map<String, Object> m, String k) {
        Object v = k == null ? null : m.get(k);
        return v == null ? "" : String.valueOf(v).trim();
    }

    static double num(Map<String, Object> m, String k) {
        if (k != null && k.contains("+")) {
            double t = 0;
            for (String part : k.split("\\+")) t += num(m, part);
            return t;
        }
        Object v = k == null ? null : m.get(k);
        if (v == null) return 0;
        if (v instanceof Number n) return n.doubleValue();
        String t = String.valueOf(v).replace(",", "").replace("\u20a6", "").trim();
        if (t.isEmpty()) return 0;
        try { return Double.parseDouble(t); } catch (NumberFormatException e) { return 0; }
    }

    static LocalDate date(Map<String, Object> m, String k) {
        if (k != null && k.contains("|")) {
            for (String part : k.split("\\|")) { LocalDate d = date(m, part); if (d != null) return d; }
            return null;
        }
        String t = str(m, k);
        if (t.length() < 10) return null;
        try { return LocalDate.parse(t.substring(0, 10)); } catch (Exception e) { return null; }
    }

    private static String s(Object o) { return o == null ? "" : String.valueOf(o); }

    private static String blank(Object o) {
        if (o == null) return null;
        String v = String.valueOf(o).trim();
        return v.isEmpty() ? null : v;
    }

    private static String cut(String v, int n) { return v == null ? null : v.length() > n ? v.substring(0, n) : v; }

    // ---------------------------------------------------------------- matching to a payment record

    public List<Map<String, Object>> suggestions(User u, Long id) {
        return suggestions(u, doc(u, id));
    }

    List<Map<String, Object>> suggestions(User u, PaymentDoc d) {
        Map<String, List<Map<String, Object>>> data = ops.computedAll();
        Map<String, Long> linkedTo = new HashMap<>();
        for (PaymentDoc o : repo.findByLinkedSheetNotNull())
            if (!o.getId().equals(d.getId())) linkedTo.put(o.getLinkedSheet() + "|" + o.getLinkedKey(), o.getId());
        List<Map<String, Object>> out = new ArrayList<>();
        for (Source s : sources(u, d.getBusiness())) {
            for (Map<String, Object> r : data.getOrDefault(s.sheet(), List.of())) {
                if (str(r, "_key").isEmpty()) continue;
                double score = score(d, s, r);
                if (score < 40) continue;
                Map<String, Object> m = rowView(s, r);
                m.put("score", Math.round(score));
                m.put("why", why(d, s, r));
                Long other = linkedTo.get(s.sheet() + "|" + str(r, "_key"));
                if (other != null) m.put("linkedToDoc", other);
                out.add(m);
            }
        }
        out.sort((a, b) -> Long.compare((Long) b.get("score"), (Long) a.get("score")));
        return out.size() > 8 ? new ArrayList<>(out.subList(0, 8)) : out;
    }

    /**
     * The new customer payment a document is for, filled in from it: date, amount, transaction ID, and when the payer
     * has one open sale, that sale and the payment type (full payment, deposit + VAT, VAT, deposit or instalment).
     */
    public Map<String, Object> newPayment(User u, Long id) {
        PaymentDoc d = doc(u, id);
        Map<String, Object> pf = new LinkedHashMap<>();
        if (d.getDocDate() != null) pf.put("date", d.getDocDate().toString());
        if (d.getAmount() != null) pf.put("amount", d.getAmount());
        if (d.getTransactionRef() != null) pf.put("reference_receipt_no", d.getTransactionRef());
        pf.put("method", "Bank transfer");
        pf.put("notes", "Proof: payment document #" + d.getId() + (d.getParty() == null ? "" : " (from " + d.getParty() + ")"));
        if (d.getParty() != null && access.canView(u, "Sales")) {
            List<Map<String, Object>> open = new ArrayList<>();
            for (Map<String, Object> s : ops.computedAll().getOrDefault("Sales", List.of())) {
                String st = str(s, "status");
                if (st.equalsIgnoreCase("Cancelled") || st.equalsIgnoreCase("Closed") || num(s, "balance_outstanding") <= 0) continue;
                if (nameMatch(d.getParty(), str(s, "customer")) >= 0.99) open.add(s);
            }
            if (open.size() == 1) {
                pf.put("sale_id", str(open.get(0), "sale_id"));
                if (d.getAmount() != null) pf.put("payment_type", com.empire.investments.ops.PaymentKind.guess(open.get(0), d.getAmount()));
            }
        }
        return pf;
    }

    /** A score for a sure match: the same transaction ID, or the same amount and payer with the dates close. */
    static final double SURE = 100;

    /**
     * Matches every unmatched document this user can see that has one sure payment record (same transaction ID, or same
     * amount and payer within a few days, with no close second). Expense claims are left to their own steps.
     */
    @Transactional
    public Map<String, Object> autoMatch(User u, String business) {
        Set<String> allowed = require(u);
        Set<String> want = business == null || business.isBlank() ? allowed : Set.of(business.toUpperCase(Locale.ROOT));
        if (!allowed.containsAll(want)) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        List<Map<String, Object>> linked = new ArrayList<>();
        int unsure = 0, left = 0;
        Set<String> taken = new HashSet<>();
        for (PaymentDoc d : repo.findByBusinessInOrderByDocDateDescIdDesc(want)) {
            if (d.getLinkedSheet() != null || "CLAIM".equals(d.getOrigin()) || !canSee(u, d)) continue;
            List<Map<String, Object>> sug = suggestions(u, d);
            Map<String, Object> best = sug.stream().filter(m -> m.get("linkedToDoc") == null
                    && !taken.contains(m.get("sheet") + "|" + m.get("key"))).findFirst().orElse(null);
            if (best == null) { left++; continue; }
            long top = (Long) best.get("score");
            boolean close = sug.stream().anyMatch(m -> m != best && (Long) m.get("score") > top - 30);
            String why = String.valueOf(best.get("why"));
            boolean sure = top >= 200 || (top >= SURE && why.contains("same amount") && why.contains("name matches"));
            if (!sure || close) { unsure++; continue; }
            try {
                link(u, d.getId(), String.valueOf(best.get("sheet")), String.valueOf(best.get("key")), true);
                taken.add(best.get("sheet") + "|" + best.get("key"));
                linked.add(Map.of("doc", d.getId(), "key", best.get("key"), "why", why));
            } catch (ResponseStatusException e) {
                unsure++;
            }
        }
        Audit.note("Matched payment documents", "Payment documents", linked.size() + " matched by the app; " + unsure + " need a person; " + left + " have no record yet");
        return Map.of("linked", linked, "unsure", unsure, "noRecord", left);
    }

    static double score(PaymentDoc d, Source s, Map<String, Object> r) {
        String ref = s.refKey() == null ? "" : str(r, s.refKey());
        if (d.getTransactionRef() != null && !ref.isEmpty() && ref.equalsIgnoreCase(d.getTransactionRef())) return 200;
        if (d.getDirection() != null && !d.getDirection().equals(dir(s, r))) return 0;
        double amount = num(r, s.amountKey()), score = 0;
        if (amount <= 0) return 0;
        if (d.getAmount() != null && s.multi()) {
            // one of several payments on the record: the receipt is for the whole or a part of it
            if (Math.abs(d.getAmount() - amount) <= 1) score += 50;
            else if (d.getAmount() < amount) score += 20;
            else return 0;
        } else if (d.getAmount() != null) {
            double diff = Math.abs(d.getAmount() - amount);
            if (diff <= 1) score += 50;
            else if (diff <= amount * 0.01) score += 25;
            else return 0; // a receipt for a different amount is not this payment
        }
        LocalDate rd = date(r, s.dateKey());
        if (d.getDocDate() != null && rd != null) {
            long days = Math.abs(ChronoUnit.DAYS.between(d.getDocDate(), rd));
            score += days == 0 ? 30 : days <= 3 ? 20 : days <= 10 ? 10 : days > 45 ? -20 : 0;
        } else if (d.getDocDate() != null && rd == null) {
            score += 5; // the record has no date yet: linking will fill it in
        }
        score += 30 * nameMatch(d.getParty(), party(s, r));
        return score;
    }

    private static String why(PaymentDoc d, Source s, Map<String, Object> r) {
        List<String> w = new ArrayList<>();
        String ref = s.refKey() == null ? "" : str(r, s.refKey());
        if (d.getTransactionRef() != null && ref.equalsIgnoreCase(d.getTransactionRef())) w.add("same transaction ID");
        if (d.getAmount() != null && Math.abs(d.getAmount() - num(r, s.amountKey())) <= 1) w.add("same amount");
        LocalDate rd = date(r, s.dateKey());
        if (d.getDocDate() != null && rd != null) {
            long days = Math.abs(ChronoUnit.DAYS.between(d.getDocDate(), rd));
            w.add(days == 0 ? "same date" : days + " day" + (days == 1 ? "" : "s") + " apart");
        }
        double n = nameMatch(d.getParty(), party(s, r));
        if (n >= 0.99) w.add("name matches");
        else if (n > 0) w.add("name partly matches");
        return String.join(", ", w);
    }

    private static final Set<String> NAME_NOISE = Set.of("ltd", "limited", "nig", "nigeria", "enterprise", "enterprises", "services", "service",
            "and", "the", "co", "company", "mr", "mrs", "ms", "dr", "chief", "intl", "international", "global", "ventures", "plc");

    /** Share of the shorter name's words found in the other (0 to 1). */
    static double nameMatch(String a, String b) {
        Set<String> x = words(a), y = words(b);
        if (x.isEmpty() || y.isEmpty()) return 0;
        Set<String> small = x.size() <= y.size() ? x : y, big = small == x ? y : x;
        int hit = 0;
        for (String w : small) if (big.contains(w) || big.stream().anyMatch(v -> v.length() >= 4 && w.length() >= 4 && (v.startsWith(w) || w.startsWith(v)))) hit++;
        return (double) hit / small.size();
    }

    private static Set<String> words(String s) {
        Set<String> out = new LinkedHashSet<>();
        if (s == null) return out;
        for (String w : s.toLowerCase(Locale.ROOT).replaceAll("[^a-z ]", " ").split("\\s+"))
            if (w.length() >= 2 && !NAME_NOISE.contains(w)) out.add(w);
        return out;
    }

    /** Links the document to a payment record; fills in the record's transaction ID and date where they are blank. */
    @Transactional
    public Map<String, Object> link(User u, Long id, String sheet, String key, boolean fill) {
        PaymentDoc d = doc(u, id);
        Source s = source(sheet);
        if (s == null || !s.business().equals(d.getBusiness()) || !access.canView(u, sheet))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "That tab does not hold " + d.getBusiness().toLowerCase(Locale.ROOT) + " payments you can see");
        Map<String, Object> row = ops.computedAll().getOrDefault(sheet, List.of()).stream()
                .filter(r -> key.equals(r.get("_key"))).findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, key + " not found"));
        if (!s.multi()) for (PaymentDoc o : repo.findByLinkedSheetNotNull())
            if (!o.getId().equals(d.getId()) && sheet.equals(o.getLinkedSheet()) && key.equals(o.getLinkedKey()))
                throw new ResponseStatusException(HttpStatus.CONFLICT, key + " already has document #" + o.getId() + " linked to it");

        List<String> filled = new ArrayList<>(), notes = new ArrayList<>();
        if (fill && access.canEdit(u, sheet)) {
            Set<String> inputs = schema.inputKeys(sheet);
            Map<String, Object> v = new LinkedHashMap<>();
            if (s.refKey() != null && d.getTransactionRef() != null && inputs.contains(s.refKey())) {
                String cur = str(row, s.refKey());
                if (cur.isEmpty()) { v.put(s.refKey(), d.getTransactionRef()); filled.add("transaction ID"); }
                else if (!cur.equalsIgnoreCase(d.getTransactionRef())) notes.add("The record already has reference " + cur + "; it was left as it is.");
            }
            if (d.getDocDate() != null && inputs.contains(s.dateKey())) {
                LocalDate cur = date(row, s.dateKey());
                if (cur == null) { v.put(s.dateKey(), d.getDocDate().toString()); filled.add("date"); }
                else if (!cur.equals(d.getDocDate())) notes.add("The record's date is " + cur + " and the receipt's is " + d.getDocDate() + "; the record was left as it is.");
            }
            if (!v.isEmpty()) ops.systemUpdate(sheet, key, v, u.getUsername());
        } else if (fill) {
            notes.add("You can view but not change " + title(sheet) + ", so nothing was filled in.");
        }
        double amt = num(row, s.amountKey());
        if (s.multi() && d.getAmount() != null && d.getAmount() > amt + 1)
            notes.add(String.format("The receipt is for ₦%,.2f, more than the ₦%,.2f on the record.", d.getAmount(), amt));
        else if (!s.multi() && d.getAmount() != null && Math.abs(d.getAmount() - amt) > 1)
            notes.add(String.format("The receipt is for ₦%,.2f and the record for ₦%,.2f.", d.getAmount(), amt));
        if (d.getDirection() == null) d.setDirection(dir(s, row));
        if (d.getParty() == null || d.getParty().isBlank()) d.setParty(cut(party(s, row), 150));
        if (d.getAmount() == null && amt > 0 && !s.multi()) d.setAmount(amt);
        d.setLinkedSheet(sheet);
        d.setLinkedKey(key);
        d.setLinkedBy(u.getUsername());
        d.setLinkedAt(LocalDateTime.now(LAGOS));
        d.setFilled(filled.isEmpty() ? null : String.join(", ", filled));
        repo.save(d);
        Audit.note("Linked a payment document to a payment", "Payment document #" + d.getId() + " → " + sheet + " " + key,
                (filled.isEmpty() ? "Nothing filled in" : "Filled in on the record: " + String.join(", ", filled))
                        + (notes.isEmpty() ? "" : "\n" + String.join("\n", notes)));
        tellMarketer(sheet, key, row, amt, u.getUsername());
        Map<String, Object> out = new LinkedHashMap<>(view(d, ops.computedAll()));
        out.put("filledNow", filled);
        out.put("linkNotes", notes);
        return out;
    }

    /** A marketer's commission paid with its proof attached: the marketer is told it is in their portal. */
    private void tellMarketer(String sheet, String key, Map<String, Object> row, double amt, String by) {
        boolean tech = "Technician_Bonuses".equals(sheet);
        User.Role role = tech ? User.Role.TECHNICIAN : "Referral_Payments".equals(sheet) ? User.Role.MARKETER : "Auto_Marketer_Payments".equals(sheet) ? User.Role.AUTO_MARKETER : null;
        String marketer = str(row, tech ? "technician" : "marketer");
        if (role == null || notifier == null || marketer.isEmpty()) return;
        try {
            notifier.send(notifier.portalOf(role, marketer), null, "Empire paid you" + (amt > 0 ? " " + com.empire.investments.ops.OpsReports.naira(amt) : ""),
                    (tech ? "Your performance bonus " : "Your commission payment ") + key + " is on its way. The proof of payment is in your portal.",
                    tech ? "/portal/?as=TECHNICIAN" : "/portal/");
        } catch (RuntimeException e) {
            // the proof is linked either way; a notification that cannot be sent is not an error
        }
    }

    /** The proof of payment on one record's form: its business (where an upload is filed), whether it takes several
     *  receipts, whether this user can add one, and the documents linked to it. */
    public Map<String, Object> forRecord(User u, String sheet, String key) {
        Set<String> mine = require(u);
        Source s = source(sheet);
        if (s == null || !access.canView(u, sheet)) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        List<Map<String, Object>> docs = new ArrayList<>();
        for (PaymentDoc d : repo.findByLinkedSheetAndLinkedKey(sheet, key))
            if (canSee(u, d)) docs.add(view(d, null));
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("business", s.business());
        out.put("multi", s.multi());
        out.put("canUpload", mine.contains(s.business()));
        out.put("docs", docs);
        return out;
    }

    @Transactional
    public Map<String, Object> unlink(User u, Long id) {
        PaymentDoc d = doc(u, id);
        String was = d.getLinkedSheet() + " " + d.getLinkedKey();
        d.setLinkedSheet(null);
        d.setLinkedKey(null);
        d.setLinkedBy(null);
        d.setLinkedAt(null);
        d.setFilled(null);
        repo.save(d);
        Audit.note("Unlinked a payment document", "Payment document #" + d.getId(), "Was linked to " + was + " (anything filled in on the record stays)");
        return view(d, null);
    }

    @Transactional
    public void delete(User u, Long id) {
        if (!access.isAdmin(u)) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only an admin can delete payment documents");
        PaymentDoc d = doc(u, id);
        Audit.note("Deleted a payment document", "Payment document #" + d.getId(),
                d.getFileName() + "; " + d.getBusiness() + "; " + d.getDocDate() + "; " + d.getAmount() + "; " + d.getParty());
        repo.delete(d); // the stored file is kept for the audit trail
    }

    public PaymentDoc file(User u, Long id) {
        PaymentDoc d = doc(u, id);
        Audit.note("Opened a payment document", "Payment document #" + d.getId(), d.getFileName());
        return d;
    }

    public byte[] bytes(PaymentDoc d) throws IOException {
        return storage.get(d.getStorageKey());
    }

    // ---------------------------------------------------------------- payments with no receipt yet

    public List<Map<String, Object>> missing(User u, String month, String business) {
        Set<String> allowed = require(u);
        YearMonth ym;
        try { ym = YearMonth.parse(month); } catch (Exception e) { throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Give the month as YYYY-MM"); }
        Set<String> want = business == null || business.isBlank() ? allowed : Set.of(business.toUpperCase(Locale.ROOT));
        if (!allowed.containsAll(want)) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        Set<String> linked = new HashSet<>();
        for (PaymentDoc d : repo.findByLinkedSheetNotNull()) linked.add(d.getLinkedSheet() + "|" + d.getLinkedKey());
        Map<String, List<Map<String, Object>>> data = ops.computedAll();
        List<Map<String, Object>> out = new ArrayList<>();
        for (String b : want)
            for (Source s : sources(u, b))
                for (Map<String, Object> r : data.getOrDefault(s.sheet(), List.of())) {
                    LocalDate dt = date(r, s.dateKey());
                    if (dt == null || !YearMonth.from(dt).equals(ym) || num(r, s.amountKey()) <= 0) continue;
                    if (linked.contains(s.sheet() + "|" + str(r, "_key"))) continue;
                    Map<String, Object> m = rowView(s, r);
                    m.put("business", b);
                    out.add(m);
                }
        out.sort(Comparator.comparing(m -> String.valueOf(m.get("date"))));
        return out;
    }

    // ---------------------------------------------------------------- a month's documents as one zip, in folders

    public byte[] zip(User u, String month, String business) throws IOException {
        Set<String> allowed = require(u);
        Set<String> want = business == null || business.isBlank() ? allowed : Set.of(business.toUpperCase(Locale.ROOT));
        if (!allowed.containsAll(want)) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        int n = 0;
        try (ZipOutputStream z = new ZipOutputStream(bos)) {
            Set<String> names = new HashSet<>();
            for (PaymentDoc d : repo.findByBusinessInOrderByDocDateDescIdDesc(want)) {
                if (!monthOf(d).equals(month) || !canSee(u, d)) continue;
                String folder = label(d.getBusiness()) + "/" + ("IN".equals(d.getDirection()) ? "Money in" : "OUT".equals(d.getDirection()) ? "Money out" : "Not sorted");
                String ext = d.getFileName() != null && d.getFileName().contains(".") ? d.getFileName().substring(d.getFileName().lastIndexOf('.')) : "";
                String base = (d.getDocDate() == null ? "no-date" : d.getDocDate().toString()) + "_"
                        + (d.getParty() == null ? "unknown" : d.getParty().replaceAll("[^A-Za-z0-9]+", "-")) + "_"
                        + (d.getAmount() == null ? "" : String.format("%.0f", d.getAmount())) + "_doc" + d.getId();
                String name = folder + "/" + cut(base, 120) + ext;
                if (!names.add(name)) continue;
                z.putNextEntry(new ZipEntry(name));
                z.write(storage.get(d.getStorageKey()));
                z.closeEntry();
                n++;
            }
        }
        Audit.note("Downloaded payment documents", "Payment documents " + month + " (" + String.join(", ", want) + ")", n + " files");
        return bos.toByteArray();
    }

    static String label(String business) {
        return switch (business) {
            case "SOLAR" -> "Solar (Green Energy)";
            case "AUTOMOBILE" -> "Automobile";
            default -> "Company";
        };
    }
}
