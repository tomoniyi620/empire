package com.empire.investments.portal;

import com.empire.investments.audit.Audit;
import com.empire.investments.ops.OpsService;
import com.empire.investments.recorddocs.RecordDoc;
import com.empire.investments.recorddocs.RecordDocRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * When Finance approves a customer's finance application (the portal form: Agreement clauses 5.3 and 5.7, Schedule D for
 * each of the 2 guarantors), a Word copy of what the customer sent, on Empire's letterhead with the watermark, is kept on
 * the customer's row in the Customers tab (Documents), to file in OneDrive under Finance Application Forms\Application.
 */
@Service
public class FinanceApplicationCopy {

    private static final Logger log = LoggerFactory.getLogger(FinanceApplicationCopy.class);
    private static final ZoneId LAGOS = ZoneId.of("Africa/Lagos");
    static final String SHEET = "Customers";

    private final OpsService ops;
    private final PrivateStorage storage;
    private final RecordDocRepository docs;
    private final byte[] shell;

    public FinanceApplicationCopy(OpsService ops, PrivateStorage storage, RecordDocRepository docs) {
        this.ops = ops;
        this.storage = storage;
        this.docs = docs;
        byte[] b;
        try (InputStream in = new ClassPathResource("legal/agreement-shell.docx").getInputStream()) { b = in.readAllBytes(); }
        catch (IOException e) { b = null; }
        this.shell = b;
    }

    static final List<String[]> ABOUT = List.of(
            new String[]{"full_name", "Full name / company"}, new String[]{"phone", "Phone"}, new String[]{"whatsapp", "WhatsApp"},
            new String[]{"email", "Email"}, new String[]{"dob", "Date of birth"}, new String[]{"id_type", "ID type"},
            new String[]{"id_number", "ID number"}, new String[]{"nin", "NIN"}, new String[]{"bvn", "BVN"},
            new String[]{"address", "Address where the system will be installed"}, new String[]{"tenure", "Own or rent"},
            new String[]{"landlord_consent", "Landlord name and consent (if rented)"});
    static final List<String[]> WORK = List.of(
            new String[]{"occupation", "Occupation / job title"}, new String[]{"employer", "Employer"},
            new String[]{"employment_length", "Length of employment"}, new String[]{"monthly_income", "Monthly net income"},
            new String[]{"salary_bank", "Salary bank"}, new String[]{"hr_name", "HR contact name"}, new String[]{"hr_phone", "HR contact phone"},
            new String[]{"hr_email", "HR email"}, new String[]{"employer_address", "Employer address"});
    static final List<String[]> ORDER = List.of(
            new String[]{"package", "Package"}, new String[]{"payment_method", "Payment method"},
            new String[]{"due_day", "Preferred instalment day (1-28)"}, new String[]{"monitoring", "Monitoring connection"});
    static final List<String[]> GUARANTOR = List.of(
            new String[]{"full_name", "Full name"}, new String[]{"nin", "NIN"}, new String[]{"bvn", "BVN"}, new String[]{"id_type", "ID type"},
            new String[]{"id_number", "ID number"}, new String[]{"phone", "Phone"}, new String[]{"alt_phone", "Alternative phone"},
            new String[]{"whatsapp", "WhatsApp"}, new String[]{"email", "Email"}, new String[]{"address", "Home address"},
            new String[]{"occupation", "Occupation / job title"}, new String[]{"employer", "Employer or business"},
            new String[]{"employment_length", "Length of employment"}, new String[]{"income", "Monthly net income"},
            new String[]{"salary_bank", "Salary bank"}, new String[]{"business_reg", "Business reg. no. (if self-employed)"},
            new String[]{"work_address", "Work address"}, new String[]{"relationship", "Relationship to the applicant"},
            new String[]{"years_known", "Years known the applicant"}, new String[]{"related", "Related by blood, marriage, work or friendship?"},
            new String[]{"confirm_workplace", "Can confirm the applicant's workplace?"}, new String[]{"lived_2yrs", "Applicant at the address 2+ years?"},
            new String[]{"owns_residence", "Owns their residence?"}, new String[]{"nok_name", "Next of kin name"},
            new String[]{"nok_relationship", "Next of kin relationship"}, new String[]{"nok_phone", "Next of kin phone"},
            new String[]{"nok_address", "Next of kin address"});
    static final List<String[]> DOCS = List.of(
            new String[]{"ID", "Valid ID (NIN slip, passport or driver's licence)"}, new String[]{"BVN_SLIP", "BVN printout (optional)"},
            new String[]{"PROOF_OF_ADDRESS", "Proof of address"}, new String[]{"BANK_STATEMENT", "Bank statements, last 6 months"},
            new String[]{"HR_LETTER", "HR letter confirming employment and salary account"},
            new String[]{"G1_ID", "Guarantor 1: government ID and NIN slip"}, new String[]{"G1_ADDRESS", "Guarantor 1: proof of address"},
            new String[]{"G1_STATEMENT", "Guarantor 1: 3 months' bank statement"}, new String[]{"G1_EMPLOYMENT", "Guarantor 1: employment letter or business proof"},
            new String[]{"G2_ID", "Guarantor 2: government ID and NIN slip"}, new String[]{"G2_ADDRESS", "Guarantor 2: proof of address"},
            new String[]{"G2_STATEMENT", "Guarantor 2: 3 months' bank statement"}, new String[]{"G2_EMPLOYMENT", "Guarantor 2: employment letter or business proof"});

    private static String s(Map<String, Object> d, String k) {
        Object v = d.get(k);
        return v == null ? "" : String.valueOf(v).trim();
    }

    private static String yes(String v) {
        return "true".equalsIgnoreCase(v) ? "Yes" : "false".equalsIgnoreCase(v) ? "No" : v;
    }

    private static Map<String, Object> table(String head, List<String[]> fields, Map<String, Object> d, String prefix) {
        List<List<String>> rows = new ArrayList<>();
        rows.add(List.of(head, ""));
        for (String[] f : fields) rows.add(List.of(f[1], yes(s(d, prefix + f[0]))));
        Map<String, Object> t = new LinkedHashMap<>();
        t.put("table", rows);
        return t;
    }

    private static Map<String, Object> h(String text) { return new LinkedHashMap<>(Map.of("h", text)); }

    private static Map<String, Object> x(String text) { return new LinkedHashMap<>(Map.of("n", "", "x", text)); }

    /** The application as letterhead blocks: the customer, employment, order, both guarantors, documents and consent. */
    static List<Map<String, Object>> blocks(Map<String, Object> d, Set<String> docTypes) {
        List<Map<String, Object>> b = new ArrayList<>();
        b.add(h("1. About the applicant"));
        b.add(table("Applicant", ABOUT, d, ""));
        b.add(h("2. Employment"));
        b.add(table("Employment", WORK, d, ""));
        b.add(h("3. The order (Schedule B)"));
        b.add(table("Order", ORDER, d, ""));
        for (int n = 1; n <= 2; n++) {
            b.add(h((3 + n) + ". Guarantor " + n + " (Schedule D)"));
            b.add(table("Guarantor " + n, GUARANTOR, d, "g" + n + "_"));
            b.add(x("Guarantor " + n + " consent given in the portal: " + ("true".equalsIgnoreCase(s(d, "g" + n + "_consent")) ? "Yes" : "No")
                    + ". Guarantor " + n + " knows the applicant, agrees to act as guarantor, and consents to Empire verifying their NIN, BVN,"
                    + " identity and employment and processing their data under the Nigeria Data Protection Act 2023."));
        }
        b.add(h("6. Documents received"));
        List<List<String>> rows = new ArrayList<>();
        rows.add(List.of("Document", "Received"));
        for (String[] f : DOCS) rows.add(List.of(f[1], docTypes.contains(f[0]) ? "Yes" : "No"));
        b.add(new LinkedHashMap<>(Map.of("table", rows)));
        b.add(x("The documents themselves are kept privately in the app with the application (Staff → Portal review)."));
        if (d.get("_checks") instanceof List<?> checks && !checks.isEmpty()) {
            b.add(h("7. Verified by Finance before approval"));
            for (Object c : checks) b.add(x(String.valueOf(c)));
        }
        b.add(h("8. Applicant's consent"));
        b.add(x("Consent given in the portal: " + ("true".equalsIgnoreCase(s(d, "consent")) ? "Yes" : "No")
                + ". The applicant confirmed the information is true, consented to Empire verifying their identity, BVN and employment,"
                + " contacting their employer and bank for this purpose, and processing their data under the Nigeria Data Protection Act 2023,"
                + " and understood that finance is subject to approval."));
        return b;
    }

    static String fileName(String customer, LocalDateTime at) {
        String n = customer.replaceAll("[^A-Za-z0-9]+", "-").replaceAll("(^-|-$)", "");
        return "Finance-Application-" + (n.isEmpty() ? "Customer" : n) + "-" + at.format(DateTimeFormatter.ofPattern("yyyy-MM-dd")) + ".docx";
    }

    public byte[] docx(String customer, Map<String, Object> d, Set<String> docTypes, String approvedBy, LocalDateTime sentAt, LocalDateTime approvedAt) throws IOException {
        DateTimeFormatter f = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.ENGLISH);
        String meta = "Applicant: " + customer + (sentAt == null ? "" : "     Sent: " + sentAt.format(f)) + "     Approved: " + approvedAt.format(f);
        return LetterDoc.docx(shell, ops.settings(), "Finance Application", meta, blocks(d, docTypes),
                "Approved by " + approvedBy + " on " + approvedAt.format(DateTimeFormatter.ofPattern("d MMMM yyyy 'at' HH:mm", Locale.ENGLISH))
                        + " (Lagos time), after checking the documents and the applicant's employment (Agreement clause 5.4).");
    }

    /** Keeps the Word copy on the customer's row. Never stops the approval: a failure is logged. Returns the file name, or null. */
    public String file(String customerKey, String customer, Map<String, Object> d, Set<String> docTypes, String by, LocalDateTime sentAt) {
        try {
            LocalDateTime now = LocalDateTime.now(LAGOS);
            byte[] word = docx(customer, d, docTypes, by, sentAt, now);
            String name = fileName(customer, now);
            String storageKey = "record-docs/" + SHEET + "/" + customerKey.replaceAll("[^A-Za-z0-9_-]", "_") + "/" + UUID.randomUUID() + "-" + name;
            storage.put(storageKey, word, SalesAgreement.DOCX);
            RecordDoc r = new RecordDoc();
            r.setSheet(SHEET);
            r.setRecordKey(customerKey);
            r.setFileName(name);
            r.setContentType(SalesAgreement.DOCX);
            r.setSizeBytes(word.length);
            r.setStorageKey(storageKey);
            r.setUploadedBy(by);
            r.setUploadedAt(now);
            docs.save(r);
            Audit.note("Filed the approved finance application (Word)", SHEET + " " + customerKey, name);
            return name;
        } catch (Exception e) {
            log.warn("Could not file the finance application copy for {}: {}", customer, e.toString());
            return null;
        }
    }
}
