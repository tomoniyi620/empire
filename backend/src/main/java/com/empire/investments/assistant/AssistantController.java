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

    public AssistantController(StaffAssistant assistant, OpsService ops, VideoDirector director, ClaudeMeter meter) {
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

    public record VideoPlanRequest(String command, Map<String, Object> settings, List<VideoDirector.Item> items, List<VideoDirector.Turn> history) {}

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
