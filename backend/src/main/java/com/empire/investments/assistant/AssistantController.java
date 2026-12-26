package com.empire.investments.assistant;

import com.empire.investments.model.User;
import com.empire.investments.ops.OpsService;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/** The staff assistant ("Ask Empire"): is it on, and one turn of a conversation. Staff and admins only. */
@RestController
@RequestMapping("/api/assistant")
public class AssistantController {

    private final StaffAssistant assistant;
    private final OpsService ops;
    private final VideoDirector director;
    private final ClaudeMeter meter;
    private final LabelReader labels;
    private final CompetitorScout scout;

    public AssistantController(StaffAssistant assistant, OpsService ops, VideoDirector director, ClaudeMeter meter, LabelReader labels,
                               CompetitorScout scout) {
        this.labels = labels;
        this.scout = scout;
        this.assistant = assistant;
        this.ops = ops;
        this.director = director;
        this.meter = meter;
    }

    /** What Claude has cost today and this month, and the estimated balance left (admins). */
    @GetMapping("/meter")
    public Map<String, Object> meter(@AuthenticationPrincipal UserDetails principal) {
        User u = ops.user(principal.getUsername());
        if (u == null || (u.getRole() != User.Role.ADMIN && u.getRole() != User.Role.SUPER_ADMIN))
            throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.FORBIDDEN, "Admins only");
        return meter.summary();
    }

    /** Competitor prices found by themselves: on or off, running, and the last search (admins). */
    @GetMapping("/competitor-prices")
    public Map<String, Object> competitorPrices(@AuthenticationPrincipal UserDetails principal) {
        User u = ops.user(principal.getUsername());
        if (u == null || (u.getRole() != User.Role.ADMIN && u.getRole() != User.Role.SUPER_ADMIN))
            throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.FORBIDDEN, "Admins only");
        return scout.status();
    }

    /** "Find prices now": the search runs in the background and a notice says what was added. */
    @PostMapping("/competitor-prices/find")
    public Map<String, Object> findCompetitorPrices(@AuthenticationPrincipal UserDetails principal) {
        return scout.start(ops.user(principal.getUsername()));
    }

    /** An admin enters the Claude balance from the billing page, and the naira rate. */
    @PutMapping("/meter")
    public Map<String, Object> setMeter(@RequestBody Map<String, Object> body, @AuthenticationPrincipal UserDetails principal) {
        return meter.setBalance(ops.user(principal.getUsername()), num(body.get("balanceUsd")), num(body.get("ngnPerUsd")),
                num(body.get("reloadAtUsd")), num(body.get("reloadToUsd")));
    }

    private static Double num(Object o) {
        if (o == null || String.valueOf(o).isBlank()) return null;
        try { return Double.parseDouble(String.valueOf(o).replace(",", "")); } catch (NumberFormatException e) {
            throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.BAD_REQUEST, "Enter a number");
        }
    }

    /** Social Video Maker (admins): a plain-words command and small copies of the pictures in, a plan for the video out. */
    @PostMapping("/video-plan")
    public Map<String, Object> videoPlan(@RequestBody VideoPlanRequest req, @AuthenticationPrincipal UserDetails principal) {
        return director.plan(ops.user(principal.getUsername()), req.command(), req.settings(), req.items(), req.history());
    }

    /** Social Video Maker (admins): trending Nigerian music for the video's mood, and royalty-free tracks. */
    @PostMapping("/video-music")
    public Map<String, Object> videoMusic(@RequestBody VideoPlanRequest req, @AuthenticationPrincipal UserDetails principal) {
        return director.musicIdeas(ops.user(principal.getUsername()), req.command(), req.items());
    }

    public record LabelRequest(String assessment, String kind, String image, Double lat, Double lng, Double accuracyM, String noGps) {}

    /** Site visit: a photo of a label (appliance, inverter, battery, panel, meter, generator) read into the assessment's form fields. Always on, for open site assessments only. Nothing is saved. */
    @PostMapping("/read-label")
    public Map<String, Object> readLabel(@RequestBody LabelRequest req, @AuthenticationPrincipal UserDetails principal) {
        if (req == null) throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.BAD_REQUEST, "Take a photo of the label first");
        return labels.read(ops.user(principal.getUsername()), req.assessment(), req.kind(), req.image(),
                new LabelReader.Gps(req.lat(), req.lng(), req.accuracyM(), req.noGps()));
    }

    /** Is the label reader on (for the photo buttons), and may this person switch it (super admin). */
    @GetMapping("/label-reader")
    public Map<String, Object> labelReaderStatus(@AuthenticationPrincipal UserDetails principal) {
        return labels.status(ops.user(principal.getUsername()));
    }

    /** Super admin only: turn the label reader (Claude in the solar audit) on or off. */
    @PutMapping("/label-reader")
    public Map<String, Object> setLabelReader(@RequestBody Switch body, @AuthenticationPrincipal UserDetails principal) {
        return labels.setEnabled(ops.user(principal.getUsername()), body != null && body.enabled());
    }

    /** The label reader log: who used it, when, where (GPS) and for which assessment. */
    @GetMapping("/label-reads")
    public List<Map<String, Object>> labelReads(@RequestParam(required = false) String assessment,
                                                @RequestParam(required = false) String from, @RequestParam(required = false) String to,
                                                @AuthenticationPrincipal UserDetails principal) {
        return labels.list(ops.user(principal.getUsername()), assessment, day(from), day(to));
    }

    private static java.time.LocalDate day(String s) {
        try { return s == null || s.isBlank() ? null : java.time.LocalDate.parse(s.trim()); } catch (Exception e) { return null; }
    }

    public record KeepRequest(boolean keep, String reason) {}

    /** Admins: save a label photo with a reason, so it is not deleted automatically. */
    @PostMapping("/label-reads/{id}/keep")
    public Map<String, Object> keepLabel(@PathVariable long id, @RequestBody KeepRequest body, @AuthenticationPrincipal UserDetails principal) {
        return labels.keep(ops.user(principal.getUsername()), id, body != null && body.keep(), body == null ? null : body.reason());
    }

    /** Super admin only: delete a label photo and its log entry. */
    @DeleteMapping("/label-reads/{id}")
    public Map<String, Object> deleteLabel(@PathVariable long id, @AuthenticationPrincipal UserDetails principal) {
        labels.delete(ops.user(principal.getUsername()), id);
        return Map.of("deleted", true);
    }

    /** The geotagged photo of one label read. */
    @GetMapping("/label-reads/{id}/photo")
    public org.springframework.http.ResponseEntity<byte[]> labelPhoto(@PathVariable long id, @AuthenticationPrincipal UserDetails principal) {
        Map.Entry<byte[], String> p = labels.photo(ops.user(principal.getUsername()), id);
        return org.springframework.http.ResponseEntity.ok()
                .contentType(org.springframework.http.MediaType.parseMediaType(p.getValue()))
                .header("Cache-Control", "private, max-age=3600")
                .header("Content-Disposition", "inline; filename=\"label-" + id + (p.getValue().endsWith("png") ? ".png" : ".jpg") + "\"")
                .body(p.getKey());
    }

    public record VideoPlanRequest(String command, Map<String, Object> settings, List<VideoDirector.Item> items, List<VideoDirector.Turn> history) {}

    /** Anyone signed in: their own "Super intelligence use" (label reader, Ask Empire) today and this month, in naira. */
    @GetMapping("/my-use")
    public Map<String, Object> myUse(@AuthenticationPrincipal UserDetails principal) {
        return meter.mine(ops.user(principal.getUsername()));
    }

    @GetMapping("/status")
    public Map<String, Object> status(@AuthenticationPrincipal UserDetails principal) {
        User u = ops.user(principal.getUsername());
        return Map.of("available", StaffAssistant.allowed(u), "configured", assistant.configured(), "enabled", assistant.enabled(),
                "admin", u != null && (u.getRole() == User.Role.ADMIN || u.getRole() == User.Role.SUPER_ADMIN));
    }

    public record Switch(boolean enabled) {}

    /** An admin turns the assistant on or off for everyone. */
    @PutMapping("/enabled")
    public Map<String, Object> setEnabled(@RequestBody Switch body, @AuthenticationPrincipal UserDetails principal) {
        assistant.setEnabled(ops.user(principal.getUsername()), body != null && body.enabled());
        return Map.of("enabled", assistant.enabled());
    }

    public record ChatRequest(List<StaffAssistant.Turn> messages) {}

    @PostMapping("/chat")
    public StaffAssistant.Reply chat(@RequestBody ChatRequest req, @AuthenticationPrincipal UserDetails principal) {
        return assistant.chat(ops.user(principal.getUsername()), req == null ? List.of() : req.messages());
    }
}
