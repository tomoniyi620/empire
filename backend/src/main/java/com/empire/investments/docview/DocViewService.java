package com.empire.investments.docview;

import com.empire.investments.audit.Audit;
import com.empire.investments.model.User;
import com.empire.investments.notify.Notifier;
import com.empire.investments.ops.OpsAccess;
import com.empire.investments.ops.OpsService;
import com.empire.investments.portal.PrivateStorage;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * "View online" links for documents sent to customers. When staff send a quotation, invoice or receipt, the PDF is
 * kept and the message carries a link to it. When the customer opens the link, the document shows "Opened by the
 * customer" with the date and how many times, and whoever sent it gets a notification (at most once an hour).
 * Opening the link while signed in as staff (checking it) is not counted.
 */
@Service
public class DocViewService {

    static final ZoneId LAGOS = ZoneId.of("Africa/Lagos");
    static final long MAX_BYTES = 15L * 1024 * 1024;
    static final Duration NOTIFY_GAP = Duration.ofHours(1);
    private static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm", Locale.ENGLISH);

    /** Document type (as the print page names it) to the tab it comes from. */
    static final Map<String, String> SHEETS = Map.of(
            "quote", "Quotations", "invoice", "Invoices", "receipt", "Payments", "po", "Purchase_Orders", "wo", "Work_Orders",
            "auto_quote", "Auto_Quotations", "auto_invoice", "Auto_Invoices", "auto_receipt", "Auto_Buyer_Payments");

    /** Whose portal each document goes to: the portal role and the column that names them. */
    record Owner(User.Role role, String column) {}
    static final Map<String, List<Owner>> OWNERS = Map.of(
            "Quotations", List.of(new Owner(User.Role.CUSTOMER, "customer")),
            "Invoices", List.of(new Owner(User.Role.CUSTOMER, "customer")),
            "Payments", List.of(new Owner(User.Role.CUSTOMER, "customer")),
            "Purchase_Orders", List.of(new Owner(User.Role.SUPPLIER, "supplier")),
            "Work_Orders", List.of(new Owner(User.Role.TECHNICIAN, "technician")),
            "Auto_Quotations", List.of(new Owner(User.Role.AUTO_CUSTOMER, "customer_name")),
            "Auto_Invoices", List.of(new Owner(User.Role.AUTO_CUSTOMER, "bill_to"), new Owner(User.Role.AUTO_CLIENT, "bill_to"), new Owner(User.Role.AUTO_VENDOR, "bill_to")),
            "Auto_Buyer_Payments", List.of(new Owner(User.Role.AUTO_CUSTOMER, "buyer_name")));
    /** Tabs that show "Opened by the customer". */
    static final Set<String> TRACKED = Set.of("Quotations", "Invoices", "Auto_Quotations", "Auto_Invoices");

    private final DocLinkRepository repo;
    private final PrivateStorage storage;
    private final OpsService ops;
    private final OpsAccess access;
    private final Notifier notifier;
    private final SecureRandom random = new SecureRandom();

    public DocViewService(DocLinkRepository repo, PrivateStorage storage, OpsService ops, OpsAccess access, Notifier notifier) {
        this.repo = repo;
        this.storage = storage;
        this.ops = ops;
        this.access = access;
        this.notifier = notifier;
    }

    /** Staff: keeps the PDF being sent and returns the token of its view link. A quote still in Draft becomes Sent. */
    @Transactional
    public Map<String, Object> create(String username, String doc, String id, String docName, MultipartFile file) throws IOException {
        return create(username, doc, id, docName, file, false);
    }

    /**
     * keep: staff printed or saved the document, so it is filed for the person's portal (not sent: a draft quote stays a
     * draft and nobody is told). A later keep of the same document replaces the earlier one; a sent link is never replaced.
     */
    @Transactional
    public Map<String, Object> create(String username, String doc, String id, String docName, MultipartFile file, boolean keep) throws IOException {
        User u = ops.user(username);
        String sheet = SHEETS.get(doc == null ? "" : doc);
        if (sheet == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "This document cannot be sent as a link");
        if (!access.canView(u, sheet)) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "No access to " + sheet);
        if (file == null || file.isEmpty()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "No PDF to send");
        if (file.getSize() > MAX_BYTES) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The PDF is too large to send as a link");
        byte[] bytes = file.getBytes();
        if (bytes.length < 5 || !new String(bytes, 0, 5, java.nio.charset.StandardCharsets.US_ASCII).equals("%PDF-"))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Only a PDF can be sent as a link");
        String key = id == null ? "" : id.trim();
        boolean exists = ops.computedAll().getOrDefault(sheet, List.of()).stream().anyMatch(r -> key.equals(r.get("_key")));
        if (!exists) throw new ResponseStatusException(HttpStatus.NOT_FOUND, key + " not found");

        LocalDateTime now = LocalDateTime.now(LAGOS);
        if (keep) {
            Map<String, Object> row = ops.computedAll().getOrDefault(sheet, List.of()).stream().filter(r -> key.equals(r.get("_key"))).findFirst().orElse(Map.of());
            String st = row.get("status") == null ? "" : String.valueOf(row.get("status")).trim();
            // a draft quote is not the customer's yet
            if ("Quotations".equals(sheet) && (st.isEmpty() || "Draft".equalsIgnoreCase(st))) return Map.of("kept", false);
            DocLink last = repo.findBySheetAndRecordKey(sheet, key).stream().max(Comparator.comparing(DocLink::getCreatedAt)).orElse(null);
            if (last != null && "keep".equals(last.getPurpose())) {
                storage.put(last.getStorageKey(), bytes, "application/pdf");
                last.setCreatedAt(now);
                last.setCreatedBy(u.getUsername());
                repo.save(last);
                return Map.of("kept", true);
            }
        }
        String token = token();
        String storageKey = "doc-links/" + now.getYear() + "/" + token + ".pdf";
        storage.put(storageKey, bytes, "application/pdf");
        DocLink d = new DocLink();
        d.setToken(token);
        d.setDocType(doc);
        d.setSheet(sheet);
        d.setRecordKey(key);
        d.setDocName(cut(docName == null || docName.isBlank() ? "Document" : docName.trim(), 60));
        d.setFileName(cut(Optional.ofNullable(file.getOriginalFilename()).orElse(key + ".pdf").replaceAll("[^A-Za-z0-9._-]", "_"), 160));
        d.setStorageKey(storageKey);
        d.setCreatedBy(u.getUsername());
        d.setCreatedAt(now);
        if (keep) d.setPurpose("keep");
        repo.save(d);
        if (keep) return Map.of("kept", true);
        if ("Quotations".equals(sheet)) {
            ops.computedAll().getOrDefault(sheet, List.of()).stream().filter(r -> key.equals(r.get("_key"))).findFirst().ifPresent(q -> {
                String st = q.get("status") == null ? "" : String.valueOf(q.get("status")).trim();
                if (st.isEmpty() || "Draft".equalsIgnoreCase(st)) ops.systemUpdate(sheet, key, Map.of("status", "Sent"), u.getUsername());
                // the customer sees it in their portal, to accept or reject there
                if (!"Accepted".equalsIgnoreCase(st) && !"Rejected".equalsIgnoreCase(st)) {
                    String customer = q.get("customer") == null ? "" : String.valueOf(q.get("customer")).trim();
                    notifier.send(notifier.portalOf(User.Role.CUSTOMER, customer), null, "Your quotation " + key + " is ready",
                            "Open it to read it, then accept or reject it in your portal.", "/portal/quotes/");
                }
            });
        }
        if ("Auto_Quotations".equals(sheet)) {
            // Automobile: the buyer sees the quotation in their portal (Documents); staff record the outcome
            ops.computedAll().getOrDefault(sheet, List.of()).stream().filter(r -> key.equals(r.get("_key"))).findFirst().ifPresent(q -> {
                String out = q.get("outcome") == null ? "" : String.valueOf(q.get("outcome")).trim();
                String customer = q.get("customer_name") == null ? "" : String.valueOf(q.get("customer_name")).trim();
                if (out.isEmpty() && !customer.isEmpty())
                    notifier.send(notifier.portalOf(User.Role.AUTO_CUSTOMER, customer), null, "Your quotation " + key + " is ready",
                            "Open Documents in your portal to read it. To go ahead, message us here or call us.", "/portal/documents/");
            });
        }
        Audit.note("Sent a document as a view link", sheet + " " + key, d.getDocName() + " " + d.getFileName());
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("token", token);
        out.put("path", "/view/?t=" + token);
        return out;
    }

    /**
     * A PDF the app made itself (e.g. a purchase order emailed to the supplier): filed for the person's portal, as when
     * staff print or save it, replacing the copy filed before.
     */
    @Transactional
    public void keepMade(String by, String doc, String key, String docName, String fileName, byte[] bytes) throws IOException {
        String sheet = SHEETS.get(doc);
        if (sheet == null || bytes == null || bytes.length == 0) return;
        LocalDateTime now = LocalDateTime.now(LAGOS);
        DocLink last = repo.findBySheetAndRecordKey(sheet, key).stream().max(Comparator.comparing(DocLink::getCreatedAt)).orElse(null);
        if (last != null && "keep".equals(last.getPurpose())) {
            storage.put(last.getStorageKey(), bytes, "application/pdf");
            last.setCreatedAt(now);
            last.setCreatedBy(by);
            repo.save(last);
            return;
        }
        String token = token();
        String storageKey = "doc-links/" + now.getYear() + "/" + token + ".pdf";
        storage.put(storageKey, bytes, "application/pdf");
        DocLink d = new DocLink();
        d.setToken(token);
        d.setDocType(doc);
        d.setSheet(sheet);
        d.setRecordKey(key);
        d.setDocName(cut(docName, 60));
        d.setFileName(cut(fileName.replaceAll("[^A-Za-z0-9._-]", "_"), 160));
        d.setStorageKey(storageKey);
        d.setCreatedBy(by);
        d.setCreatedAt(now);
        d.setPurpose("keep");
        repo.save(d);
    }

    /** Anyone with the link: what the document is. Counts the opening unless it is a staff check (preview). */
    @Transactional
    public Map<String, Object> open(String token, boolean preview) {
        DocLink d = find(token);
        if (!preview) counted(d, LocalDateTime.now(LAGOS));
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("docName", d.getDocName());
        out.put("number", d.getRecordKey());
        out.put("fileName", d.getFileName());
        out.put("business", d.getDocType().startsWith("auto_") ? "AUTOMOBILE" : "SOLAR");
        return out;
    }

    /** A portal user's documents from Empire: the latest copy of each quote, invoice, receipt, PO or work order made out to them. */
    public List<Map<String, Object>> mine(User u) {
        Map<String, List<Map<String, Object>>> all = ops.computedAll();
        Map<String, DocLink> latest = new LinkedHashMap<>();
        for (DocLink d : repo.findAll()) {
            if (!ownedBy(u, d, all)) continue;
            latest.merge(d.getSheet() + "|" + d.getRecordKey(), d, (a, b) -> a.getCreatedAt().isAfter(b.getCreatedAt()) ? a : b);
        }
        List<Map<String, Object>> out = new ArrayList<>();
        for (DocLink d : latest.values()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", d.getId());
            m.put("docName", d.getDocName());
            m.put("number", d.getRecordKey());
            m.put("date", d.getCreatedAt().toLocalDate().toString());
            m.put("fileName", d.getFileName());
            m.put("business", d.getDocType().startsWith("auto_") ? "AUTOMOBILE" : "SOLAR");
            out.add(m);
        }
        out.sort((a, b) -> String.valueOf(b.get("date")).compareTo(String.valueOf(a.get("date"))));
        return out;
    }

    /** One of the portal user's documents (theirs only); opening it counts as the customer opening it. */
    @Transactional
    public DocLink mineFile(User u, Long id) {
        DocLink d = repo.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        if (!ownedBy(u, d, ops.computedAll())) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        counted(d, LocalDateTime.now(LAGOS));
        return d;
    }

    private boolean ownedBy(User u, DocLink d, Map<String, List<Map<String, Object>>> all) {
        List<Owner> owners = OWNERS.get(d.getSheet());
        if (owners == null) return false;
        Map<String, Object> row = all.getOrDefault(d.getSheet(), List.of()).stream()
                .filter(r -> d.getRecordKey().equals(r.get("_key")) || d.getRecordKey().equals(r.get("receipt_no"))).findFirst().orElse(null);
        if (row == null) return false;
        // a payment that was later rejected or reversed: its receipt is no longer the customer's to keep
        if ("Payments".equals(d.getSheet()) && com.empire.investments.ops.OpsCalculator.voided(row)) return false;
        for (Owner o : owners) {
            Object v = row.get(o.column());
            if (v != null && !String.valueOf(v).isBlank() && u.portalRoles().contains(o.role()) && u.hasNameFor(o.role(), String.valueOf(v).trim())) return true;
        }
        return false;
    }

    public User user(String username) {
        return ops.user(username);
    }

    public byte[] file(String token) throws IOException {
        return storage.get(find(token).getStorageKey());
    }

    public DocLink find(String token) {
        if (token == null || !token.matches("[A-Za-z0-9_-]{20,48}")) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "This link is not valid");
        return repo.findByToken(token).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "This link is not valid or was removed"));
    }

    /** One opening by the customer: counted, written on the document, and the sender told (not more than once an hour). */
    void counted(DocLink d, LocalDateTime now) {
        boolean first = d.getViews() == 0;
        d.setViews(d.getViews() + 1);
        if (d.getFirstViewedAt() == null) d.setFirstViewedAt(now);
        d.setLastViewedAt(now);
        boolean tell = d.getLastNotifiedAt() == null || Duration.between(d.getLastNotifiedAt(), now).compareTo(NOTIFY_GAP) >= 0;
        if (tell) d.setLastNotifiedAt(now);
        repo.save(d);
        if (TRACKED.contains(d.getSheet())) {
            int total = repo.findBySheetAndRecordKey(d.getSheet(), d.getRecordKey()).stream().mapToInt(DocLink::getViews).sum();
            ops.systemSet(d.getSheet(), d.getRecordKey(), Map.of("customer_viewed", viewedText(firstOpened(d), now, total)), "customer link");
        }
        if (tell) {
            String auto = d.getDocType().startsWith("auto_") ? "/auto" : "/staff";
            try {
                notifier.send(Set.of(d.getCreatedBy()), null,
                        (first ? "Opened: " : "Opened again: ") + d.getDocName().toLowerCase(Locale.ROOT) + " " + d.getRecordKey(),
                        "The customer opened the " + d.getDocName().toLowerCase(Locale.ROOT) + " you sent (" + now.format(WHEN) + "). A good time to follow up.",
                        auto + "/sheet/?s=" + d.getSheet() + "&k=" + d.getRecordKey());
            } catch (RuntimeException e) {
                // counted either way
            }
        }
    }

    private LocalDateTime firstOpened(DocLink d) {
        return repo.findBySheetAndRecordKey(d.getSheet(), d.getRecordKey()).stream().map(DocLink::getFirstViewedAt)
                .filter(Objects::nonNull).min(Comparator.naturalOrder()).orElse(d.getFirstViewedAt());
    }

    static String viewedText(LocalDateTime first, LocalDateTime last, int times) {
        String s = "Opened " + first.format(WHEN);
        if (times > 1) s += " · " + times + " times, last " + last.format(WHEN);
        return s;
    }

    private String token() {
        byte[] b = new byte[24];
        random.nextBytes(b);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(b);
    }

    private static String cut(String s, int n) {
        return s == null || s.length() <= n ? s : s.substring(0, n);
    }
}
