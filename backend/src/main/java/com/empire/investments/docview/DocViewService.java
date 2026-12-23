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
            "quote", "Quotations", "invoice", "Invoices", "receipt", "Payments",
            "auto_quote", "Auto_Quotations", "auto_invoice", "Auto_Invoices", "auto_receipt", "Auto_Buyer_Payments");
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
        repo.save(d);
        if ("Quotations".equals(sheet)) {
            ops.computedAll().getOrDefault(sheet, List.of()).stream().filter(r -> key.equals(r.get("_key"))).findFirst().ifPresent(q -> {
                String st = q.get("status") == null ? "" : String.valueOf(q.get("status")).trim();
                if (st.isEmpty() || "Draft".equalsIgnoreCase(st)) ops.systemUpdate(sheet, key, Map.of("status", "Sent"), u.getUsername());
            });
        }
        Audit.note("Sent a document as a view link", sheet + " " + key, d.getDocName() + " " + d.getFileName());
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("token", token);
        out.put("path", "/view/?t=" + token);
        return out;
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
