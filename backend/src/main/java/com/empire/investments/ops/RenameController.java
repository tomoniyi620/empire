package com.empire.investments.ops;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/** Admins: POST /api/ops/rename {from, to, apply}: without apply, a preview of every place the name is used. */
@RestController
@RequestMapping("/api/ops/rename")
public class RenameController {

    private final RenameService service;
    private final OpsService ops;

    public RenameController(RenameService service, OpsService ops) {
        this.service = service;
        this.ops = ops;
    }

    @PostMapping
    public Map<String, Object> rename(@RequestBody Map<String, Object> body, @AuthenticationPrincipal UserDetails p) {
        return service.rename(ops.user(p.getUsername()), String.valueOf(body.getOrDefault("from", "")),
                String.valueOf(body.getOrDefault("to", "")), Boolean.TRUE.equals(body.get("apply")));
    }
}
