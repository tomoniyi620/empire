package com.empire.investments.ops;

import com.empire.investments.model.User;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.util.LinkedHashMap;
import java.util.Map;

/** The print page's "Email to the supplier": sends the purchase order as shown there (PoSender). */
@RestController
@RequestMapping("/api/ops/purchase-orders")
public class PoEmailController {

    private final OpsService service;
    private final OpsAccess access;
    private final PoSender sender;

    public PoEmailController(OpsService service, OpsAccess access, PoSender sender) {
        this.service = service;
        this.access = access;
        this.sender = sender;
    }

    @PostMapping(value = "/{key}/email", consumes = {MediaType.MULTIPART_FORM_DATA_VALUE, MediaType.APPLICATION_JSON_VALUE})
    public Map<String, Object> email(@PathVariable String key, @RequestParam(value = "file", required = false) MultipartFile file,
                                     @AuthenticationPrincipal UserDetails principal) throws Exception {
        User u = service.user(principal.getUsername());
        if (!access.canEdit(u, PoSender.SHEET)) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "No access to purchase orders");
        byte[] pdf = null;
        if (file != null && !file.isEmpty()) {
            if (file.getSize() > 15L * 1024 * 1024) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The PDF is too large to email");
            pdf = file.getBytes();
            if (pdf.length < 5 || !new String(pdf, 0, 5, java.nio.charset.StandardCharsets.US_ASCII).equals("%PDF-"))
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Only a PDF can be emailed");
        }
        PoSender.Result r = sender.send(key, u.getUsername(), pdf, true);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("emailed", r.emailed());
        out.put("message", r.message());
        return out;
    }
}
