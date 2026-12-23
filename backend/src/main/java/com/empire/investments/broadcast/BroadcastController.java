package com.empire.investments.broadcast;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
public class BroadcastController {

    private final BroadcastService service;

    public BroadcastController(BroadcastService service) {
        this.service = service;
    }

    /** Everyone: messages showing for me now, addressed to me. */
    @GetMapping("/api/broadcasts/mine")
    public List<Map<String, Object>> mine(@AuthenticationPrincipal UserDetails p) {
        return service.mine(p.getUsername());
    }

    /* ---------- admins (the /api/admin/** paths are admin-only) ---------- */

    @GetMapping("/api/admin/broadcasts")
    public Map<String, Object> overview() {
        return service.overview();
    }

    @PostMapping("/api/admin/broadcasts")
    public Map<String, Object> create(@RequestBody Map<String, Object> body, @AuthenticationPrincipal UserDetails p) {
        return service.save(p.getUsername(), null, body);
    }

    @PutMapping("/api/admin/broadcasts/{id}")
    public Map<String, Object> update(@PathVariable long id, @RequestBody Map<String, Object> body, @AuthenticationPrincipal UserDetails p) {
        return service.save(p.getUsername(), id, body);
    }

    @PostMapping("/api/admin/broadcasts/preview")
    public List<Map<String, Object>> preview(@RequestBody Map<String, Object> body) {
        return service.preview((String) body.get("message"), body.get("audiences"));
    }

    @PostMapping("/api/admin/broadcasts/{id}/send")
    public Map<String, Object> send(@PathVariable long id, @AuthenticationPrincipal UserDetails p) {
        return service.approveAndSend(p.getUsername(), id);
    }

    @PostMapping("/api/admin/broadcasts/{id}/cancel")
    public Map<String, Object> cancel(@PathVariable long id) {
        return service.cancel(id);
    }

    @PostMapping("/api/admin/holidays")
    public Map<String, Object> addHoliday(@RequestBody Map<String, Object> body) {
        return service.saveHoliday(null, body);
    }

    @PutMapping("/api/admin/holidays/{id}")
    public Map<String, Object> editHoliday(@PathVariable long id, @RequestBody Map<String, Object> body) {
        return service.saveHoliday(id, body);
    }

    @DeleteMapping("/api/admin/holidays/{id}")
    public void deleteHoliday(@PathVariable long id) {
        service.deleteHoliday(id);
    }

    @PostMapping("/api/admin/holidays/{id}/draft")
    public Map<String, Object> draft(@PathVariable long id, @AuthenticationPrincipal UserDetails p) {
        return service.draftFor(p.getUsername(), id);
    }
}
