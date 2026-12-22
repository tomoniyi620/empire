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

    public AssistantController(StaffAssistant assistant, OpsService ops) {
        this.assistant = assistant;
        this.ops = ops;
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
