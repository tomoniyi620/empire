package com.empire.investments.training;

import com.empire.investments.ops.OpsService;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/** Training videos: my list with my progress, and reporting what I just played. */
@RestController
@RequestMapping("/api/training")
public class TrainingController {

    private final TrainingTracker tracker;
    private final OpsService ops;

    public TrainingController(TrainingTracker tracker, OpsService ops) {
        this.tracker = tracker;
        this.ops = ops;
    }

    @GetMapping("/videos")
    public List<Map<String, Object>> mine(@AuthenticationPrincipal UserDetails principal) {
        return tracker.mine(ops.user(principal.getUsername()));
    }

    @PostMapping("/videos/{key}/progress")
    public Map<String, Object> progress(@PathVariable String key, @RequestBody Map<String, Object> body,
                                        @AuthenticationPrincipal UserDetails principal) {
        return tracker.progress(ops.user(principal.getUsername()), key, num(body.get("seconds")), num(body.get("duration")));
    }

    private static double num(Object o) {
        try { return o == null ? 0 : Double.parseDouble(String.valueOf(o)); } catch (NumberFormatException e) { return 0; }
    }
}
