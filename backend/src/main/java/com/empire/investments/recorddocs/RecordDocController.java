package com.empire.investments.recorddocs;

import com.empire.investments.model.User;
import com.empire.investments.ops.OpsAccess;
import com.empire.investments.ops.OpsService;
import com.empire.investments.portal.PrivateStorage;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.*;

/**
 * Documents attached to a record on the Legal and HR tabs (contracts, licences, permits, certificates, letters).
 * Anyone who can see the tab can open them; anyone who can edit the tab can add or remove them. Never public.
 */
@RestController
@RequestMapping("/api/record-docs")
public class RecordDocController {

    /** The tabs whose forms take documents. */
    static final Set<String> SHEETS = Set.of("Compliance_Register", "Legal_Contracts", "Legal_Matters", "HR_Leave",
            "HR_Discipline", "HR_Training", "HSE_Incidents", "Data_Protection_Log", "RFQs", "Customers");

    /** PDF, pictures, Word, Excel and plain text. */
    static final Set<String> EXTENSIONS = Set.of("pdf", "jpg", "jpeg", "png", "webp", "heic", "doc", "docx", "xls", "xlsx", "txt");
    static final long MAX = 10L * 1024 * 1024;

    private final RecordDocRepository docs;
    private final PrivateStorage storage;
    private final OpsService ops;
    private final OpsAccess access;

    public RecordDocController(RecordDocRepository docs, PrivateStorage storage, OpsService ops, OpsAccess access) {
        this.docs = docs;
        this.storage = storage;
        this.ops = ops;
        this.access = access;
    }

    private User view(UserDetails p, String sheet) {
        User u = ops.user(p.getUsername());
        if (!SHEETS.contains(sheet)) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "This tab does not take documents");
        if (!access.canView(u, sheet)) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "No access to " + sheet);
        return u;
    }

    private User edit(UserDetails p, String sheet) {
        User u = view(p, sheet);
        if (!access.canEdit(u, sheet)) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You can only view " + sheet);
        return u;
    }

    static Map<String, Object> out(RecordDoc d) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", d.getId());
        m.put("fileName", d.getFileName());
        m.put("contentType", d.getContentType());
        m.put("size", d.getSizeBytes());
        m.put("uploadedBy", d.getUploadedBy());
        m.put("uploadedAt", d.getUploadedAt() == null ? null : d.getUploadedAt().toString());
        return m;
    }

    @GetMapping
    public Map<String, Object> list(@RequestParam String sheet, @RequestParam String key, @AuthenticationPrincipal UserDetails p) {
        User u = view(p, sheet);
        List<Map<String, Object>> list = docs.findBySheetAndRecordKeyOrderByUploadedAtAsc(sheet, key).stream().map(RecordDocController::out).toList();
        return Map.of("docs", list, "canUpload", access.canEdit(u, sheet));
    }

    /** Lower-case extension of a file name, or "". */
    static String extension(String name) {
        int dot = name == null ? -1 : name.lastIndexOf('.');
        return dot < 0 ? "" : name.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    /** A file name safe to keep: no folders, no odd characters, at most 120 characters. */
    static String safeName(String name) {
        String n = name == null ? "document" : name.replace('\\', '/');
        n = n.substring(n.lastIndexOf('/') + 1).replaceAll("[^A-Za-z0-9._ ()-]", "_").trim();
        if (n.isEmpty() || n.startsWith(".")) n = "document" + n;
        return n.length() > 120 ? n.substring(n.length() - 120) : n;
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Map<String, Object> upload(@RequestParam("file") MultipartFile file, @RequestParam String sheet, @RequestParam String key,
                                      @AuthenticationPrincipal UserDetails p) throws IOException {
        User u = edit(p, sheet);
        if (key == null || key.isBlank() || key.length() > 60) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Save the record first");
        if (file.isEmpty()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The file is empty");
        if (file.getSize() > MAX) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "That file is over 10 MB");
        String name = safeName(file.getOriginalFilename());
        if (!EXTENSIONS.contains(extension(name)))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Use a PDF, a picture, or a Word or Excel file");
        String type = file.getContentType() == null || file.getContentType().isBlank() ? "application/octet-stream" : file.getContentType();
        String storageKey = "record-docs/" + sheet + "/" + key.replaceAll("[^A-Za-z0-9_-]", "_") + "/" + UUID.randomUUID() + "-" + name;
        storage.put(storageKey, file.getBytes(), type);
        RecordDoc d = new RecordDoc();
        d.setSheet(sheet);
        d.setRecordKey(key);
        d.setFileName(name);
        d.setContentType(type.length() > 100 ? "application/octet-stream" : type);
        d.setSizeBytes(file.getSize());
        d.setStorageKey(storageKey);
        d.setUploadedBy(u.getUsername());
        d.setUploadedAt(LocalDateTime.now(ZoneId.of("Africa/Lagos")));
        return out(docs.save(d));
    }

    @GetMapping("/{id}/file")
    public ResponseEntity<byte[]> file(@PathVariable Long id, @RequestParam(defaultValue = "false") boolean download,
                                       @AuthenticationPrincipal UserDetails p) throws IOException {
        RecordDoc d = docs.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Document not found"));
        view(p, d.getSheet());
        MediaType type;
        try { type = MediaType.parseMediaType(d.getContentType()); } catch (Exception e) { type = MediaType.APPLICATION_OCTET_STREAM; }
        // only PDFs and pictures open in the browser; anything else is downloaded
        boolean inline = !download && (type.getType().equals("image") || MediaType.APPLICATION_PDF.isCompatibleWith(type));
        return ResponseEntity.ok().contentType(inline ? type : MediaType.APPLICATION_OCTET_STREAM)
                .header(HttpHeaders.CONTENT_DISPOSITION, (inline ? ContentDisposition.inline() : ContentDisposition.attachment())
                        .filename(d.getFileName() == null ? "document" : d.getFileName(), StandardCharsets.UTF_8).build().toString())
                .header("X-Content-Type-Options", "nosniff")
                .body(storage.get(d.getStorageKey()));
    }

    @DeleteMapping("/{id}")
    public Map<String, Object> delete(@PathVariable Long id, @AuthenticationPrincipal UserDetails p) {
        RecordDoc d = docs.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Document not found"));
        edit(p, d.getSheet());
        docs.delete(d);
        return Map.of("ok", true);
    }
}
