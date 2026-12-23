package com.empire.investments.marketing;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.MediaTypeFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

@RestController
public class MarketingController {

    private final MarketingService service;

    public MarketingController(MarketingService service) {
        this.service = service;
    }

    /* ---------- staff ---------- */

    @PostMapping("/api/marketing/uploads")
    public Map<String, Object> start(@RequestBody Map<String, Object> body, @AuthenticationPrincipal UserDetails p) throws IOException {
        long size = body.get("size") instanceof Number n ? n.longValue() : -1;
        return service.start(p.getUsername(), str(body.get("fileName")), size, str(body.get("contentType")));
    }

    @PutMapping(value = "/api/marketing/uploads/{id}/{index}", consumes = MediaType.APPLICATION_OCTET_STREAM_VALUE)
    public Map<String, Object> chunk(@PathVariable String id, @PathVariable int index, @RequestBody byte[] data,
                                     @AuthenticationPrincipal UserDetails p) throws IOException {
        return service.chunk(p.getUsername(), id, index, data);
    }

    @PostMapping("/api/marketing/uploads/{id}/finish")
    public Map<String, Object> finish(@PathVariable String id, @RequestBody Map<String, Object> body,
                                      @AuthenticationPrincipal UserDetails p) throws IOException {
        return service.finish(p.getUsername(), id, str(body.get("title")), str(body.get("caption")), str(body.get("audience")),
                !Boolean.FALSE.equals(body.get("notify")));
    }

    @DeleteMapping("/api/marketing/uploads/{id}")
    public void cancel(@PathVariable String id, @AuthenticationPrincipal UserDetails p) {
        service.cancel(p.getUsername(), id);
    }

    @GetMapping("/api/marketing/materials")
    public List<Map<String, Object>> list(@AuthenticationPrincipal UserDetails p) {
        return service.list(p.getUsername());
    }

    @PutMapping("/api/marketing/materials/{id}")
    public Map<String, Object> update(@PathVariable long id, @RequestBody Map<String, Object> body, @AuthenticationPrincipal UserDetails p) {
        return service.update(p.getUsername(), id, (String) body.get("title"), (String) body.get("caption"), (String) body.get("audience"));
    }

    @DeleteMapping("/api/marketing/materials/{id}")
    public void delete(@PathVariable long id, @AuthenticationPrincipal UserDetails p) {
        service.delete(p.getUsername(), id);
    }

    /* ---------- marketers ---------- */

    @GetMapping("/api/portal/marketing")
    public List<Map<String, Object>> mine(@RequestParam(defaultValue = "SOLAR") String business, @AuthenticationPrincipal UserDetails p) {
        return service.forMarketer(p.getUsername(), business);
    }

    /** The file itself, through the app, so the portal can save it or hand it to the phone's share sheet. */
    @GetMapping("/api/portal/marketing/{id}/file")
    public ResponseEntity<StreamingResponseBody> file(@PathVariable long id, @AuthenticationPrincipal UserDetails p) throws IOException {
        MarketingMaterial m = service.forDownload(p.getUsername(), id);
        InputStream in = service.open(m);
        StreamingResponseBody body = out -> {
            try (in) { in.transferTo(out); }
        };
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(m.getContentType()))
                .contentLength(m.getSizeBytes())
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(m.getFileName(), StandardCharsets.UTF_8).build().toString())
                .header(HttpHeaders.CACHE_CONTROL, "private, max-age=3600")
                .body(body);
    }

    /** Preview server only: files kept on disk instead of public storage. */
    @GetMapping("/api/public/marketing/file/**")
    public ResponseEntity<Resource> localFile(HttpServletRequest req) {
        String key = req.getRequestURI().substring(req.getRequestURI().indexOf("/api/public/marketing/file/") + "/api/public/marketing/file/".length());
        Path p = service.localFile(key);
        FileSystemResource r = new FileSystemResource(p);
        return ResponseEntity.ok().contentType(MediaTypeFactory.getMediaType(r).orElse(MediaType.APPLICATION_OCTET_STREAM)).body(r);
    }

    private static String str(Object o) {
        return o == null ? null : o.toString();
    }
}
