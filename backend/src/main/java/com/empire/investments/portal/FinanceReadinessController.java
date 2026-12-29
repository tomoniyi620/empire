package com.empire.investments.portal;

import com.empire.investments.model.User;
import com.empire.investments.ops.OpsAccess;
import com.empire.investments.ops.OpsService;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.*;

/** Staff who can see customers: what a finance customer still needs before the manager's approval (the checklist on their form). */
@RestController
@RequestMapping("/api/finance")
public class FinanceReadinessController {

    private final OpsService ops;
    private final OpsAccess access;
    private final FinanceApproval finance;
    private final com.empire.investments.notify.Notifier notifier;

    public FinanceReadinessController(OpsService ops, OpsAccess access, FinanceApproval finance, com.empire.investments.notify.Notifier notifier) {
        this.ops = ops;
        this.access = access;
        this.finance = finance;
        this.notifier = notifier;
    }

    @GetMapping("/readiness")
    public Map<String, Object> readiness(@RequestParam String customer, @AuthenticationPrincipal UserDetails p) {
        User u = ops.user(p.getUsername());
        if (u == null || !access.canView(u, "Customers")) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You cannot see customers");
        FinanceApproval.Readiness r = finance.check(customer);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("ready", r.ready());
        out.put("missing", r.missing());
        Object checks = r.data().get("_checks");
        out.put("done", checks instanceof List<?> l ? l : List.of());
        out.put("verifiedBy", r.verifiers());
        out.put("approved", finance.approved(customer));
        out.put("canRecordStandingOrder", mayRecordStandingOrder(u));
        out.put("standingOrder", ops.computedAll().getOrDefault("Customers", List.of()).stream()
                .filter(c -> customer.trim().equalsIgnoreCase(String.valueOf(c.getOrDefault("full_name", "")).trim())).findFirst()
                .map(c -> Map.<String, Object>of("details", c.get("standing_order") == null ? "" : String.valueOf(c.get("standing_order")),
                        "verified", "Yes".equalsIgnoreCase(String.valueOf(c.get("standing_order_verified")))))
                .orElse(Map.of("details", "", "verified", false)));
        return out;
    }

    /** Finance checks the standing order with the bank; Customers is otherwise Sales' tab, so Finance records it here. */
    private boolean mayRecordStandingOrder(User u) {
        return access.isAdmin(u) || (u.getRole() == User.Role.STAFF && u.hasDepartment(User.Department.FINANCE));
    }

    public record StandingOrder(String customer, String details, Boolean verified) {}

    /** Finance (or an admin): the customer's standing order, and whether the bank confirmed it. Body: {customer, details, verified} */
    @PostMapping("/standing-order")
    public Map<String, Object> standingOrder(@RequestBody StandingOrder body, @AuthenticationPrincipal UserDetails p) {
        User u = ops.user(p.getUsername());
        if (u == null || !mayRecordStandingOrder(u)) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only Finance records the standing order");
        String customer = body == null || body.customer() == null ? "" : body.customer().trim();
        String details = body.details() == null ? "" : body.details().trim();
        boolean verified = Boolean.TRUE.equals(body.verified());
        if (details.length() > 300) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Keep the standing order details short (bank, amount, day, reference)");
        if (verified && details.isEmpty()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Type the standing order details before marking it verified");
        String key = ops.findKey("Customers", "full_name", customer)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Customer not found"));
        if (finance.approved(customer)) throw new ResponseStatusException(HttpStatus.CONFLICT, "The finance is already approved: the standing order is locked");
        Map<String, Object> v = new LinkedHashMap<>();
        v.put("standing_order", details);
        v.put("standing_order_verified", verified ? "Yes" : "No");
        ops.systemUpdate("Customers", key, v, u.getUsername());
        com.empire.investments.audit.Audit.note(verified ? "Verified a standing order with the bank" : "Recorded a standing order", "Customers " + key, details);
        finance.notifyIfReady(customer, notifier);
        return readiness(customer, p);
    }
}
