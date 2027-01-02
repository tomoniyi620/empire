package com.empire.investments.sitephotos;

import com.empire.investments.ops.OpsService;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/** Before and after installation photos on a work order. */
@RestController
@RequestMapping("/api/site-photos")
public class SitePhotoController {

    private final SitePhotoService service;
    private final OpsService ops;

    public SitePhotoController(SitePhotoService service, OpsService ops) {
        this.service = service;
        this.ops = ops;
    }

    @GetMapping("/{wo}")
    public Map<String, Object> view(@PathVariable String wo, @AuthenticationPrincipal UserDetails p) {
        return service.view(ops.user(p.getUsername()), wo);
    }

    @GetMapping("/{wo}/system")
    public Map<String, Object> system(@PathVariable String wo, @AuthenticationPrincipal UserDetails p) {
        return service.system(ops.user(p.getUsername()), wo);
    }

    public record Shot(String image, Double lat, Double lng, Double accuracyM, String noGps, Boolean uploaded, String takenAt) {}

    @PostMapping("/{wo}/{phase}/{step}")
    public Map<String, Object> add(@PathVariable String wo, @PathVariable String phase, @PathVariable String step,
                                   @RequestBody Shot body, @AuthenticationPrincipal UserDetails p) {
        if (body == null) throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.BAD_REQUEST, "Take the photo first");
        return service.add(ops.user(p.getUsername()), wo, phase, step, body.image(),
                new SitePhotoService.Gps(body.lat(), body.lng(), body.accuracyM(), body.noGps(), Boolean.TRUE.equals(body.uploaded()), body.takenAt()));
    }

    @GetMapping("/photo/{id}")
    public ResponseEntity<byte[]> photo(@PathVariable long id, @AuthenticationPrincipal UserDetails p) {
        Map.Entry<byte[], String> f = service.photo(ops.user(p.getUsername()), id);
        return ResponseEntity.ok().contentType(MediaType.parseMediaType(f.getValue()))
                .header("Cache-Control", "private, max-age=86400")
                .header("Content-Disposition", "inline; filename=\"site-photo-" + id + (f.getValue().endsWith("png") ? ".png" : ".jpg") + "\"")
                .body(f.getKey());
    }

    @DeleteMapping("/photo/{id}")
    public Map<String, Object> delete(@PathVariable long id, @AuthenticationPrincipal UserDetails p) {
        return service.delete(ops.user(p.getUsername()), id);
    }
}
