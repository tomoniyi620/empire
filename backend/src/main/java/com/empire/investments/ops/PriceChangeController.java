package com.empire.investments.ops;

import com.empire.investments.audit.Audit;
import com.empire.investments.model.User;
import com.empire.investments.notify.Notifier;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;

import static com.empire.investments.ops.OpsCalculator.*;

/**
 * Price changes: an admin types a rise or cut (or a promotion with an end date), sees what every package would cost
 * and earn, and approves it. From its date on, every price the app shows (packages on the website, quotes, custom
 * quotes) moves by it; quotes and sales already made keep their prices. A change may not leave any package under
 * the markup in Settings on its real cost.
 */
@RestController
@RequestMapping("/api/ops/price-changes")
public class PriceChangeController {
    private static final ZoneId LAGOS = ZoneId.of("Africa/Lagos");

    private final OpsService service;
    private final OpsAccess access;
    private final Notifier notifier;

    public PriceChangeController(OpsService service, OpsAccess access, Notifier notifier) {
        this.service = service;
        this.access = access;
        this.notifier = notifier;
    }

    private User admin(UserDetails p) {
        User u = service.user(p.getUsername());
        if (!access.isAdmin(u)) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only an admin can change prices");
        return u;
    }

    private OpsReports.Ctx ctx() {
        OpsReports.Ctx c = new OpsReports.Ctx(service.computedAll(), service.settings(), LocalDate.now(LAGOS));
        c.packages = service.packages();
        return c;
    }

    /** What each package costs and earns now and with the change; pct is a fraction (0.05 = +5%). */
    @GetMapping("/preview")
    public Map<String, Object> preview(@RequestParam double pct, @RequestParam(required = false) String from,
                                       @AuthenticationPrincipal UserDetails principal) {
        admin(principal);
        check(pct);
        OpsReports.Ctx c = ctx();
        LocalDate day = from == null || from.isBlank() ? c.today : LocalDate.parse(from);
        double now = PriceChanges.factor(c.rows(PriceChanges.SHEET), day);
        List<PricingAdvisor.Pkg> a = PricingAdvisor.packages(c, now), b = PricingAdvisor.packages(c, now * (1 + pct));
        List<Map<String, Object>> rows = new ArrayList<>();
        for (int i = 0; i < a.size() && i < b.size(); i++) {
            PricingAdvisor.Pkg x = a.get(i), y = b.get(i);
            rows.add(OpsReports.row("package", x.name(), "price", x.price(), "cost", Math.round(x.cost()), "markup", x.markup(), "profit", Math.round(x.profit()),
                    "new_price", y.price(), "new_markup", y.markup(), "new_profit", Math.round(y.profit()), "price_change", y.price() - x.price()));
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("rows", rows);
        out.put("factorNow", now);
        out.put("minMarkup", c.set("markup", 0.2));
        out.put("belowFloor", PricingAdvisor.belowFloor(c, now * (1 + pct)));
        return out;
    }

    /** Body: {pct (fraction, + or -), reason, from (date, default today), ends (date, for a promotion), notes}. */
    @PostMapping("/approve")
    public Map<String, Object> approve(@RequestBody Map<String, Object> b, @AuthenticationPrincipal UserDetails principal) {
        User u = admin(principal);
        double pct = num(b, "pct");
        check(pct);
        LocalDate today = LocalDate.now(LAGOS);
        LocalDate from = blank(b, "from") ? today : LocalDate.parse(str(b, "from"));
        LocalDate ends = blank(b, "ends") ? null : LocalDate.parse(str(b, "ends"));
        if (from.isBefore(today)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A price change cannot start in the past");
        if (ends != null && ends.isBefore(from)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The end date is before the start date");
        if (ends != null && pct > 0) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "An end date is for a promotion (a reduction)");
        String reason = str(b, "reason");
        if (reason.length() < 3) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Say why (dollar rate, inflation, supplier costs, competitors, promotion…)");
        OpsReports.Ctx c = ctx();
        double now = PriceChanges.factor(c.rows(PriceChanges.SHEET), from);
        List<String> low = PricingAdvisor.belowFloor(c, now * (1 + pct));
        if (!low.isEmpty() && pct < 0)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "This would take " + String.join("; ", low) + " under the "
                    + Math.round(c.set("markup", 0.2) * 100) + "% markup on real cost. Choose a smaller reduction.");
        double rate = 0;
        for (Map<String, Object> x : c.rows("Market_Indicators")) if (has(x, "usd_rate") && date(x, "month") != null) rate = num(x, "usd_rate");
        StringBuilder after = new StringBuilder();
        for (PricingAdvisor.Pkg p : PricingAdvisor.packages(c, now * (1 + pct)))
            after.append(after.length() == 0 ? "" : "; ").append(p.name()).append(" ").append(PricingAdvisor.money(p.price()));

        Map<String, Object> notes = new LinkedHashMap<>();
        if (!blank(b, "notes")) notes.put("notes", str(b, "notes"));
        String key = service.systemCreate(PriceChanges.SHEET, notes, u.getUsername());
        Map<String, Object> v = new LinkedHashMap<>();
        v.put("date_entered", today.toString());
        v.put("kind", ends != null ? "Promotion" : pct > 0 ? "Price increase" : "Price reduction");
        v.put("change_pct", pct);
        v.put("reason", reason.length() > 200 ? reason.substring(0, 200) : reason);
        v.put("effective_from", from.toString());
        if (ends != null) v.put("ends_on", ends.toString());
        v.put("status", "Approved");
        v.put("approved_by", u.getFullName() == null || u.getFullName().isBlank() ? u.getUsername() : u.getFullName());
        if (rate > 0) v.put("usd_rate_at", rate);
        v.put("prices_after", after.toString());
        service.systemSet(PriceChanges.SHEET, key, v, u.getUsername());
        String what = PricingAdvisor.signed(pct) + " from " + from + (ends != null ? " to " + ends : "");
        Audit.note("Approved a price change", PriceChanges.SHEET + " " + key, what + ": " + reason);
        notifier.send(notifier.staffOf(List.of(User.Department.SALES, User.Department.FINANCE), true), u.getUsername(),
                (ends != null ? "Promotion: prices " : "Prices change ") + what,
                "Approved by " + v.get("approved_by") + " (" + reason + "). New prices: " + after + ". Quotes and sales already made keep their prices.",
                "/admin/insights/?v=pricing");
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("key", key);
        out.put("pricesAfter", after.toString());
        if (!low.isEmpty()) out.put("warning", "Still under the markup on real cost: " + String.join("; ", low));
        return out;
    }

    /** Ends a change early: a promotion or change in force stops after today; one not started yet is cancelled. */
    @PostMapping("/{key}/end")
    public Map<String, Object> end(@PathVariable String key, @AuthenticationPrincipal UserDetails principal) {
        User u = admin(principal);
        LocalDate today = LocalDate.now(LAGOS);
        Map<String, Object> row = null;
        for (Map<String, Object> r : service.computedAll().getOrDefault(PriceChanges.SHEET, List.of()))
            if (key.equalsIgnoreCase(str(r, "change_no"))) row = r;
        if (row == null || !"Approved".equalsIgnoreCase(str(row, "status"))) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "No approved change " + key);
        LocalDate from = date(row, "effective_from");
        Map<String, Object> v = new LinkedHashMap<>();
        if (from != null && from.isAfter(today)) v.put("status", "Cancelled");
        else {
            // stops after today: records dated today keep the price they were made at
            v.put("ends_on", today.toString());
            v.put("status", "Approved");
        }
        service.systemSet(PriceChanges.SHEET, key, v, u.getUsername());
        Audit.note(v.get("status").equals("Cancelled") ? "Cancelled a price change" : "Ended a price change", PriceChanges.SHEET + " " + key, "");
        return Map.of("ok", true, "status", v.get("status"));
    }

    private static void check(double pct) {
        if (Double.isNaN(pct) || pct == 0 || pct < -0.3 || pct > 0.5)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Type a change between -30% and +50% (not 0)");
    }

    private static boolean blank(Map<String, Object> b, String k) { return b.get(k) == null || String.valueOf(b.get(k)).isBlank(); }
}
