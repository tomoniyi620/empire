package com.empire.investments.training;

import com.empire.investments.ops.OpsService;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;

import org.springframework.web.server.ResponseStatusException;

import java.io.InputStream;
import java.time.Duration;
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

    /** One slide of a slides item, as a picture: staff and admins only (the slides are not on the public website). */
    @GetMapping("/slides/{key}/{page}")
    public ResponseEntity<byte[]> slide(@PathVariable String key, @PathVariable int page,
                                        @AuthenticationPrincipal UserDetails principal) {
        if (!TrainingTracker.staffOrAdmin(ops.user(principal.getUsername())))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Staff only");
        TrainingTracker.Video v = TrainingTracker.find(key).filter(TrainingTracker.Video::slides)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown slides"));
        if (page < 1 || page > v.pages()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "No such slide");
        ClassPathResource r = new ClassPathResource(String.format("training-private/%s/page-%02d.jpg", key, page));
        if (!r.exists()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Slide not in this build");
        try (InputStream in = r.getInputStream()) {
            return ResponseEntity.ok().contentType(MediaType.IMAGE_JPEG)
                    .cacheControl(CacheControl.maxAge(Duration.ofDays(7)).cachePrivate()).body(in.readAllBytes());
        } catch (java.io.IOException e) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Could not read the slide");
        }
    }

    private static double num(Object o) {
        try { return o == null ? 0 : Double.parseDouble(String.valueOf(o)); } catch (NumberFormatException e) { return 0; }
    }
}
