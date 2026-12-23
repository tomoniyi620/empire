package com.empire.investments.docview;

import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;

/** Documents sent to customers as a "view online" link, and the public page that opens them. */
@RestController
public class DocViewController {

    private final DocViewService service;

    public DocViewController(DocViewService service) {
        this.service = service;
    }

    /** Staff: keep the PDF being sent and get its link. */
    @PostMapping(value = "/api/doc-links", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Map<String, Object> create(@RequestParam("file") MultipartFile file, @RequestParam String doc, @RequestParam String id,
                                      @RequestParam(required = false) String name, @AuthenticationPrincipal UserDetails p) throws IOException {
        return service.create(p.getUsername(), doc, id, name, file);
    }

    /** Anyone with the link. preview=1: a staff member checking it (not counted). */
    @GetMapping("/api/public/doc/{token}")
    public Map<String, Object> open(@PathVariable String token, @RequestParam(required = false, defaultValue = "0") String preview) {
        return service.open(token, "1".equals(preview));
    }

    @GetMapping("/api/public/doc/{token}/file")
    public ResponseEntity<byte[]> file(@PathVariable String token, @RequestParam(required = false, defaultValue = "0") String download) throws IOException {
        DocLink d = service.find(token);
        byte[] bytes = service.file(token);
        ContentDisposition cd = ("1".equals(download) ? ContentDisposition.attachment() : ContentDisposition.inline())
                .filename(d.getFileName() == null ? d.getRecordKey() + ".pdf" : d.getFileName(), StandardCharsets.UTF_8).build();
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_PDF)
                .header(HttpHeaders.CONTENT_DISPOSITION, cd.toString())
                .header(HttpHeaders.CACHE_CONTROL, "private, no-store")
                .header("X-Robots-Tag", "noindex")
                .body(bytes);
    }
}
