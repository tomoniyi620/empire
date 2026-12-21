package com.empire.investments.ops;

import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The Automobile business's public contact email (Automobile settings), for the Automobile and Construction pages.
 * Only the email is published.
 */
@RestController
public class PublicContactController {

    private final OpsService service;

    public PublicContactController(OpsService service) {
        this.service = service;
    }

    @GetMapping("/api/public/automobile-contact")
    public Map<String, Object> automobile() {
        ObjectNode st = service.settings();
        Map<String, Object> out = new LinkedHashMap<>();
        String email = st.path("autoEmail").asText("").trim();
        out.put("email", email.isEmpty() ? null : email);
        return out;
    }
}
