package com.empire.investments.shutdown;

import com.empire.investments.ops.OpsService;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/** The shutdown boxes' Simbase link: whether it is set up, the setup steps, sending the power code, reading replies. */
@RestController
@RequestMapping("/api/shutdown-boxes")
public class ShutdownController {

    private final ShutdownService service;
    private final OpsService ops;
    private final com.empire.investments.ops.OpsAccess access;
    private final com.empire.investments.portal.PortalService portal;

    public ShutdownController(ShutdownService service, OpsService ops, com.empire.investments.ops.OpsAccess access,
                              com.empire.investments.portal.PortalService portal) {
        this.service = service;
        this.ops = ops;
        this.access = access;
        this.portal = portal;
    }

    @GetMapping("/status")
    public Map<String, Object> status(@AuthenticationPrincipal UserDetails p) {
        return service.status(ops.user(p.getUsername()));
    }

    /** Technicians in the field: POST /api/shutdown-boxes/field/{key}/{action} (setup, replies, check, factory, on, off, done). */
    @PostMapping("/field/{key}/{action}")
    public Map<String, Object> field(@PathVariable String key, @PathVariable String action, @RequestParam(required = false) Integer step,
                                     @AuthenticationPrincipal UserDetails p) {
        return service.fieldAct(portal.portalUser(p.getUsername()), key, action, step);
    }

    /** Admins: run the 15-minute job now (read replies, daily state checks, codes due). */
    @PostMapping("/sync")
    public Map<String, Object> sync(@AuthenticationPrincipal UserDetails p) {
        if (!access.isAdmin(ops.user(p.getUsername())))
            throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.FORBIDDEN, "Admins only");
        return service.sync();
    }

    /** action: setup (optionally ?step=1..3), send, replies, check (ask the box its state) or factory (the box kept password 1234). */
    @PostMapping("/{key}/{action}")
    public Map<String, Object> act(@PathVariable String key, @PathVariable String action, @RequestParam(required = false) Integer step,
                                   @RequestParam(required = false) String old, @AuthenticationPrincipal UserDetails p) {
        return service.act(ops.user(p.getUsername()), key, action, step, old);
    }
}
