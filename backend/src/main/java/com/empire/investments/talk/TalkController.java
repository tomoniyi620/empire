package com.empire.investments.talk;

import com.empire.investments.model.User;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/** Walkie-talkie: channels, voice clips, the log for admins, and deleting (super admins). */
@RestController
@RequestMapping("/api/talk")
public class TalkController {

    private final TalkService talk;

    public TalkController(TalkService talk) {
        this.talk = talk;
    }

    private User me(UserDetails p) {
        return talk.me(p.getUsername());
    }

    @GetMapping("/channels")
    public List<Map<String, Object>> channels(@AuthenticationPrincipal UserDetails p) {
        return talk.channels(me(p));
    }

    @GetMapping("/people")
    public Map<String, Object> people(@AuthenticationPrincipal UserDetails p) {
        return talk.people(me(p));
    }

    @GetMapping("/clips")
    public Map<String, Object> clips(@RequestParam String channel, @RequestParam(defaultValue = "0") long after, @AuthenticationPrincipal UserDetails p) {
        return talk.clips(me(p), channel, after);
    }

    @PostMapping(value = "/clips", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Map<String, Object> send(@RequestParam String channel, @RequestParam("file") MultipartFile file,
                                    @RequestParam(defaultValue = "0") int durationMs, @AuthenticationPrincipal UserDetails p) throws IOException {
        return talk.send(me(p), channel, file.getBytes(), file.getContentType(), durationMs);
    }

    @GetMapping("/clips/{id}/audio")
    public ResponseEntity<byte[]> audio(@PathVariable long id, @AuthenticationPrincipal UserDetails p) throws IOException {
        User u = me(p);
        TalkClip c = talk.clipFor(u, id);
        byte[] b = talk.audio(u, id);
        return ResponseEntity.ok().contentType(MediaType.parseMediaType(c.getContentType()))
                .header(HttpHeaders.CACHE_CONTROL, "private, max-age=3600").body(b);
    }

    @PostMapping("/clips/{id}/heard")
    public Map<String, Object> heard(@PathVariable long id, @AuthenticationPrincipal UserDetails p) {
        talk.markHeard(me(p), id);
        return Map.of("ok", true);
    }

    @GetMapping("/log")
    public Map<String, Object> log(@RequestParam(defaultValue = "") String from, @RequestParam(defaultValue = "") String to,
                                   @RequestParam(defaultValue = "false") boolean kept, @AuthenticationPrincipal UserDetails p) {
        LocalDate t = to.isBlank() ? TalkService.now().toLocalDate() : LocalDate.parse(to);
        LocalDate f = from.isBlank() ? t.minusDays(TalkService.KEEP_DAYS) : LocalDate.parse(from);
        return talk.log(me(p), f.atStartOfDay(), t.plusDays(1).atStartOfDay(), kept);
    }

    @PostMapping("/clips/{id}/keep")
    public Map<String, Object> keep(@PathVariable long id, @RequestBody Map<String, Object> body, @AuthenticationPrincipal UserDetails p) {
        return talk.keep(me(p), id, !Boolean.FALSE.equals(body.get("keep")), body.get("reason") == null ? "" : body.get("reason").toString());
    }

    @DeleteMapping("/clips/{id}")
    public Map<String, Object> delete(@PathVariable long id, @AuthenticationPrincipal UserDetails p) {
        talk.delete(me(p), id);
        return Map.of("ok", true);
    }
}
