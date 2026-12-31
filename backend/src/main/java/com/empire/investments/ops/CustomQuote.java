package com.empire.investments.ops;

import com.empire.investments.model.User;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;

import static com.empire.investments.ops.OpsCalculator.*;

/**
 * Custom quote builder: the workbook's Custom_Quote tab.
 * Pick the inverter, battery and (optionally) panels; the closest standard package in Package_BOM
 * (same series, battery size at or above yours) is matched, its accessory quantities are scaled to your
 * numbers of inverters, batteries and panels, and its installation cost and yearly maintenance are used.
 * A standard package entered here gives exactly its Package_BOM price. Costs are worked out here on the
 * server, so Sales staff see prices only; admins also see cost, profit and margin.
 */
@Component
public class CustomQuote {

    /** The accessory rows of the workbook's bill of materials, and what each one scales with. */
    static final String[][] TEMPLATE = {
            {"ACC-RAIL", "Panels"}, {"ACC-PVCBL", "Panels"}, {"ACC-MC4", "Panels"},
            {"ACC-DCBRK", "Inverters"}, {"ACC-ACBRK", "Fixed"}, {"ACC-DCSPD", "Inverters"}, {"ACC-ACSPD", "Inverters"},
            {"ACC-DB", "Inverters"}, {"ACC-BATCBL", "Batteries"}, {"ACC-EARTH", "Fixed"}, {"ACC-LIGHT", "Fixed"},
            {"ACC-RACK", "Inverters"}, {"SD-CTRL", "Inverters"}, {"ACC-ATS", "Fixed"}, {"ACC-PARALLEL", "Extra inverters"},
            {"ACC-CONS", "Fixed"}, {"FX-BB", "Inverters"}, {"ACC-BMS", "Batteries"},
            {"ACC-VREGm", "Per inverter"},  // voltage regulator: not in the package BOM; one for each inverter
    };
    static final String INSTALL_CODE = "SVC-INST";

    /**
     * The equipment each accessory is needed for (P panels, B batteries, I inverter; none listed: any system). Every
     * accessory for the equipment Empire supplies goes on the quote, as in a package; equipment the customer already has
     * is installed with its own (rails, PV cable, MC4, surge protection, lightning arrester for their panels, and so on).
     */
    static final Map<String, String> SERVES = Map.ofEntries(
            Map.entry("ACC-RAIL", "P"), Map.entry("ACC-PVCBL", "P"), Map.entry("ACC-MC4", "P"), Map.entry("ACC-DCSPD", "P"), Map.entry("ACC-LIGHT", "P"),
            Map.entry("ACC-BATCBL", "B"), Map.entry("ACC-BMS", "B"), Map.entry("ACC-RACK", "B"), Map.entry("ACC-DCBRK", "BP"),
            Map.entry("ACC-ACBRK", "I"), Map.entry("ACC-ACSPD", "I"), Map.entry("ACC-DB", "I"), Map.entry("SD-CTRL", "I"), Map.entry("ACC-ATS", "I"),
            Map.entry("ACC-PARALLEL", "I"), Map.entry("ACC-VREGm", "I"));

    private final OpsService service;
    private final OpsAccess access;
    private final OpsSchema schema;

    public CustomQuote(OpsService service, OpsAccess access, OpsSchema schema) {
        this.service = service;
        this.access = access;
        this.schema = schema;
    }

    public Map<String, Object> build(Map<String, Object> in, User user) {
        check(user);
        Map<String, Object> out = compute(service.computedAll(), service.settings(), schema.packages(), in);
        if (!access.isAdmin(user)) stripCosts(out);
        return out;
    }

    /** Builds the system and saves it as a quotation (a new one, or an existing Custom quote that has no lines yet). */
    @Transactional
    public Map<String, Object> save(Map<String, Object> in, User user) {
        check(user);
        Map<String, Object> r = compute(service.computedAll(), service.settings(), schema.packages(), in);
        @SuppressWarnings("unchecked") List<Map<String, Object>> lines = (List<Map<String, Object>>) r.get("quoteLines");
        if (lines.isEmpty()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose an inverter and a battery first");
        @SuppressWarnings("unchecked") Map<String, Object> q = in.get("quote") instanceof Map<?, ?> m ? (Map<String, Object>) m : Map.of();

        String quoteNo = str(q, "quote_no");
        if (quoteNo.isEmpty()) {
            Map<String, Object> head = new LinkedHashMap<>();
            for (String k : List.of("customer", "lead_id", "assessment_id", "sale_type", "quote_date", "valid_until", "prepared_by", "status", "running_costs")) head.put(k, q.get(k));
            head.put("package", "Custom");
            // yearly maintenance: always in a finance deal, optional for cash (the quote adds year 1 at this fee)
            @SuppressWarnings("unchecked") Map<String, Object> pr = (Map<String, Object>) r.get("pricing");
            boolean fin = "Financed".equalsIgnoreCase(str(q, "sale_type"));
            head.put("yearly_maintenance", fin || Boolean.TRUE.equals(pr.get("maintChosen")) ? "Yes" : "No");
            if (num(pr, "maintFee") > 0) head.put("maintenance_fee_override", pr.get("maintFee"));
            if (num(pr, "maintYears") > 1 && "Yes".equals(head.get("yearly_maintenance"))) head.put("maintenance_years", (int) num(pr, "maintYears"));
            if (!has(head, "quote_date")) head.put("quote_date", LocalDate.now(ZoneId.of("Africa/Lagos")).toString());
            if (!has(head, "status")) head.put("status", "Draft");
            head.put("notes", (has(q, "notes") ? str(q, "notes") + "\n" : "") + r.get("summary"));
            quoteNo = String.valueOf(service.create("Quotations", head, user).get("key"));
        } else {
            String no = quoteNo;
            Map<String, List<Map<String, Object>>> all = service.computedAll();
            Map<String, Object> existing = all.get("Quotations").stream().filter(x -> no.equalsIgnoreCase(str(x, "quote_no"))).findFirst()
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, no + " not found"));
            if (!"Custom".equalsIgnoreCase(str(existing, "package")))
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, no + " is not a Custom quote. Set its package to Custom first.");
            if (all.get("Quotation_Lines").stream().anyMatch(x -> no.equalsIgnoreCase(str(x, "quote_no"))))
                throw new ResponseStatusException(HttpStatus.CONFLICT, no + " already has lines. Start a new quote, or delete its lines first.");
            quoteNo = str(existing, "quote_no");
        }
        for (Map<String, Object> l : lines) {
            Map<String, Object> row = new LinkedHashMap<>(l);
            row.put("quote_no", quoteNo);
            service.create("Quotation_Lines", row, user);
        }
        return Map.of("quote_no", quoteNo, "lines", lines.size());
    }

    private void check(User user) {
        if (!access.canEdit(user, "Quotations") || !access.canEdit(user, "Quotation_Lines"))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only Sales and admins can build quotes");
    }

    @SuppressWarnings("unchecked")
    static void stripCosts(Map<String, Object> out) {
        for (Map<String, Object> l : (List<Map<String, Object>>) out.get("lines")) {
            l.remove("unitCost");
            l.remove("lineCost");
        }
        Map<String, Object> p = (Map<String, Object>) out.get("pricing");
        for (String k : List.of("totalCost", "markup", "grossProfit", "margin")) p.remove(k);
        out.put("showsCosts", false);
    }

    // ------------------------------------------------------------------ the calculation

    static Map<String, Object> compute(Map<String, List<Map<String, Object>>> d, JsonNode settings, JsonNode packages, Map<String, Object> in) {
        Map<String, Map<String, Object>> items = new HashMap<>();
        for (Map<String, Object> it : d.getOrDefault("Items", List.of())) items.putIfAbsent(str(it, "item_code"), it);
        List<Map<String, Object>> bom = d.getOrDefault("Package_BOM", List.of());

        double vatRate = set(settings, "vatRate", 0.075), rounding = set(settings, "priceRounding", 1000);
        boolean typedMarkup = in.get("markup") != null && !String.valueOf(in.get("markup")).isBlank();
        // the markup in Settings, raised or lowered by the price changes the owner approved (a markup typed here is kept)
        double markup = typedMarkup ? num(in, "markup")
                : (1 + set(settings, "markup", 0.2)) * PriceChanges.factor(d.get(PriceChanges.SHEET), LocalDate.now(ZoneId.of("Africa/Lagos"))) - 1;
        double sun = opt(in, "sunHours", 5), eff = opt(in, "chargeEfficiency", 0.8), minKwp = opt(in, "minKwpPerKva", 0.6), maxKwp = opt(in, "maxKwpPerKva", 1.3);

        String inv = str(in, "inverter"), bat = str(in, "battery"), panel = str(in, "panel");
        int nInv = inv.isEmpty() ? 0 : (int) num(in, "inverters"), nBat = bat.isEmpty() ? 0 : (int) num(in, "batteries");
        boolean solar = !"No".equalsIgnoreCase(str(in, "solar"));
        boolean withPanels = solar && !panel.isEmpty();
        boolean vatYes = !"No".equalsIgnoreCase(str(in, "vat"));
        // integration jobs: equipment the customer already has sizes the system but is not sold; all the accessories still are
        boolean ownInv = yes(in, "ownInverter"), ownBat = yes(in, "ownBattery"), ownPanels = yes(in, "ownPanels");

        double invKva = cap(items, inv) * nInv, batKwh = cap(items, bat) * nBat, panelW = cap(items, panel);

        // packages: battery kWh and counts, from the bill of materials
        List<Map<String, Object>> pk = new ArrayList<>();
        for (JsonNode p : packages) {
            String key = p.path("bomKey").asText();
            double kwh = 0, panels = 0, invs = 0, bats = 0;
            for (Map<String, Object> b : bom) {
                Map<String, Object> it = items.getOrDefault(str(b, "item_code"), Map.of());
                double q = num(b, key);
                switch (str(it, "category")) {
                    case "Panel" -> panels += q;
                    case "Inverter" -> invs += q;
                    case "Battery" -> { bats += q; kwh += q * num(it, "capacity_w_kva_kwh"); }
                    default -> { }
                }
            }
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("name", p.path("name").asText());
            m.put("key", key);
            m.put("kwh", kwh); m.put("panels", panels); m.put("inverters", invs); m.put("batteries", bats);
            m.put("installCost", p.path("installCost").asDouble());
            m.put("maintFee", p.path("maintFee").asDouble());
            pk.add(m);
        }
        // same series (with or without panels), smallest battery kWh at or above yours; else the largest
        Map<String, Object> match = null;
        for (Map<String, Object> p : pk) {
            if ((num(p, "panels") > 0) != withPanels) continue;
            if (num(p, "kwh") >= batKwh && (match == null || num(p, "kwh") < num(match, "kwh"))) match = p;
        }
        if (match == null) for (Map<String, Object> p : pk) {
            if ((num(p, "panels") > 0) != withPanels) continue;
            if (match == null || num(p, "kwh") > num(match, "kwh")) match = p;
        }
        double mKwh = match == null ? 0 : num(match, "kwh");
        double scale = mKwh > 0 ? Math.max(1, batKwh / mKwh) : 1;

        // panels: the matched package's count when the battery size is the same, else enough to recharge in a day
        int suggested = 0;
        if (withPanels && invKva > 0 && panelW > 0) {
            if (match != null && batKwh == mKwh && num(match, "panels") > 0) suggested = (int) num(match, "panels");
            else suggested = (int) Math.ceil(round2(Math.min(Math.max(batKwh / (sun * eff), invKva * minKwp), invKva * maxKwp) * 1000 / panelW));
        }
        int panelsUsed = withPanels ? (has(in, "panels") ? (int) num(in, "panels") : suggested) : 0;

        @SuppressWarnings("unchecked") Map<String, Object> overrides = in.get("overrides") instanceof Map<?, ?> o ? (Map<String, Object>) o : Map.of();
        // the equipment Empire supplies (not the customer's own): its accessories all go on the quote, and installation
        String present = (panelsUsed > 0 && !ownPanels ? "P" : "") + (nBat > 0 && !ownBat ? "B" : "") + (nInv > 0 && !ownInv ? "I" : "");
        boolean anything = !present.isEmpty();
        List<Map<String, Object>> lines = new ArrayList<>();
        owned(addLine(lines, items, inv, "Inverters", null, nInv, markup, false), ownInv);
        owned(addLine(lines, items, bat, "Batteries", null, nBat, markup, false), ownBat);
        if (withPanels) owned(addLine(lines, items, panel, "Panels", null, panelsUsed, markup, false), ownPanels);
        for (String[] t : TEMPLATE) {
            String code = t[0], with = t[1];
            double inPkg = 0;
            if (match != null) for (Map<String, Object> b : bom) if (code.equals(str(b, "item_code"))) { inPkg = num(b, str(match, "key")); break; }
            double g = match == null ? 1 : switch (with) {
                case "Panels" -> num(match, "panels");
                case "Inverters", "Extra inverters" -> num(match, "inverters");
                case "Batteries" -> num(match, "batteries");
                default -> 1;
            };
            double h = switch (with) {
                case "Panels" -> panelsUsed;
                case "Inverters", "Extra inverters", "Per inverter" -> nInv;
                case "Batteries" -> nBat;
                default -> scale;
            };
            double qty;
            boolean over = overrides.containsKey(code) && !String.valueOf(overrides.get(code)).isBlank();
            String serves = SERVES.getOrDefault(code, "");
            boolean needed = anything && (serves.isEmpty() || serves.chars().anyMatch(c -> present.indexOf(c) >= 0));
            if (over) qty = num(overrides, code);
            else if (!needed) qty = 0;
            // no inverter on the quote (e.g. batteries or panels only): what the matched package has
            else if (nInv == 0 && List.of("Inverters", "Extra inverters", "Per inverter").contains(with)) qty = "Inverters".equals(with) ? inPkg : 0;
            else if ("Extra inverters".equals(with)) qty = Math.max(0, h - 1);
            else if ("Per inverter".equals(with)) qty = h;
            else if (inPkg == 0 || g == 0) qty = inPkg;
            else qty = Math.ceil(round2(inPkg * h / g));
            Map<String, Object> l = addLine(lines, items, code, with, inPkg, qty, markup, over);
            if (l != null) l.put("matchedCount", g);
        }
        // installation: the matched package's cost, scaled for systems above the largest package
        double instCost = !anything || match == null ? 0 : round0(num(match, "installCost") * scale / rounding) * rounding;
        // a typed installation fee (the price, excl. VAT) replaces the package's, e.g. a smaller integration job
        boolean instOver = has(in, "installFee");
        if (instOver && anything) instCost = num(in, "installFee") / (1 + markup);
        Map<String, Object> inst = addLine(lines, items, INSTALL_CODE, "From matched package", null, anything ? 1 : 0, markup, false);
        if (inst != null) { inst.put("unitCost", instCost); inst.put("lineCost", instCost * num(inst, "qty")); inst.put("unitPrice", round0(instCost * (1 + markup))); inst.put("linePrice", round0(instCost * (1 + markup)) * num(inst, "qty")); inst.put("overridden", instOver); }
        // extra items typed by the user
        if (in.get("extras") instanceof List<?> ex) for (Object o : ex) {
            if (!(o instanceof Map<?, ?> e)) continue;
            @SuppressWarnings("unchecked") Map<String, Object> em = (Map<String, Object>) e;
            if (!str(em, "code").isEmpty() && num(em, "qty") > 0) addLine(lines, items, str(em, "code"), "Extra", null, num(em, "qty"), markup, true);
        }

        double totalCost = 0, linesPrice = 0;
        for (Map<String, Object> l : lines) { totalCost += num(l, "lineCost"); linesPrice += num(l, "linePrice"); }
        double cash = totalCost == 0 ? 0 : round0(totalCost * (1 + markup) / rounding) * rounding;
        // renewable energy equipment is VAT-suspended when Settings says so (maintenance and warranty still carry VAT)
        // (by the quote's date when one is given, as the saved quotation is worked out; else today)
        LocalDate quoteDay = LocalDate.now(ZoneId.of("Africa/Lagos"));
        if (in.get("quote") instanceof Map<?, ?> qm && qm.get("quote_date") != null)
            try { quoteDay = LocalDate.parse(String.valueOf(qm.get("quote_date")).trim().substring(0, 10)); } catch (Exception ignored) { }
        boolean vatSuspended = OpsCalculator.vatSuspendedOn(settings, quoteDay);
        double vat = vatYes && !vatSuspended ? round0(cash * vatRate) : 0;
        double roundingAdj = round0(cash - linesPrice);
        double maint = has(in, "maintFee") ? num(in, "maintFee")
                : cash == 0 || match == null ? 0 : round0(num(match, "maintFee") * scale / rounding) * rounding;
        double minDep = cash * set(settings, "minDeposit", 0.6);
        boolean maintInLoan = "yes".equalsIgnoreCase(settings.path("maintInLoan").asText());
        double financed = cash - minDep + (maintInLoan ? maint : 0);
        int term = (int) set(settings, "termMonths", 12);
        double monthly = financed <= 0 ? 0 : round0(pmt(set(settings, "apr", 0.25) / 12, term, financed));

        Map<String, Object> pricing = new LinkedHashMap<>();
        pricing.put("totalCost", totalCost);
        pricing.put("markup", markup);
        pricing.put("cashPrice", cash);
        pricing.put("vat", vat);
        pricing.put("priceInclVat", cash + vat);
        pricing.put("grossProfit", cash - totalCost);
        pricing.put("margin", cash == 0 ? 0 : (cash - totalCost) / cash);
        pricing.put("minDeposit", minDep);
        pricing.put("maintFee", maint);
        pricing.put("maintInLoan", maintInLoan);
        pricing.put("financed", financed);
        pricing.put("monthly", monthly);
        pricing.put("term", term);
        pricing.put("roundingAdjustment", roundingAdj);
        // cash deal: year-1 maintenance only when chosen; a finance deal always has it (in the loan)
        boolean maintChosen = "Yes".equalsIgnoreCase(str(in, "maintenance"));
        double maintVat = round0(maint * vatRate);  // the saved quote always adds VAT on maintenance
        pricing.put("maintChosen", maintChosen);
        pricing.put("maintVat", maintVat);
        // extra years of maintenance prepaid (same fee each year): cash pays them with the sale, finance with the deposit
        int maintYears = Math.max(1, Math.min(10, (int) num(in, "maintenanceYears")));
        pricing.put("maintYears", maintYears);
        pricing.put("maintExtra", maint * (maintYears - 1));
        pricing.put("maintExtraVat", round0(maint * (maintYears - 1) * vatRate));
        pricing.put("vatSuspended", vatSuspended);
        // optional Solarcare extended warranty: a separate quote line, priced on the system's cash price (as a Custom quote)
        String wPlan = str(in, "warrantyPlan");
        int wYears = "Annual".equalsIgnoreCase(wPlan) ? 1 : (int) num(in, "warrantyYears");
        Double wPrice = cash == 0 ? null : warrantyPrice(settings, "", cash, true, wPlan, wYears);
        if (wPrice != null) {
            pricing.put("warrantyPlan", wPlan);
            pricing.put("warrantyYears", wYears);
            pricing.put("warranty", wPrice);
            pricing.put("warrantyVat", vatYes ? round0(wPrice * vatRate) : 0);
        }

        // the lines that go onto Quotation_Lines (unit prices fixed at today's costs, like pasting from the workbook)
        List<Map<String, Object>> qlines = new ArrayList<>();
        for (Map<String, Object> l : lines) {
            if (num(l, "qty") <= 0 || Boolean.TRUE.equals(l.get("owned"))) continue;
            Map<String, Object> q = new LinkedHashMap<>();
            q.put("item_code_optional", l.get("code"));
            q.put("qty", l.get("qty"));
            q.put("unit_price_excl_vat", l.get("unitPrice"));
            q.put("vat_applies", vatYes ? "Yes" : "No");
            qlines.add(q);
        }
        if (!qlines.isEmpty() && roundingAdj != 0) {
            Map<String, Object> q = new LinkedHashMap<>();
            q.put("description_overrides_item_name", "Rounding adjustment");
            q.put("qty", 1);
            q.put("unit_price_excl_vat", roundingAdj);
            q.put("vat_applies", vatYes ? "Yes" : "No");
            qlines.add(q);
        }

        if (!qlines.isEmpty() && wPrice != null) {
            Map<String, Object> q = new LinkedHashMap<>();
            q.put("warranty_plan", wPlan);
            if (!"Annual".equalsIgnoreCase(wPlan)) q.put("warranty_years", wYears);
            q.put("qty", 1);
            q.put("vat_applies", vatYes ? "Yes" : "No");
            qlines.add(q);
        }

        Map<String, Object> system = new LinkedHashMap<>();
        system.put("inverterKva", invKva);
        system.put("batteryKwh", batKwh);
        system.put("panelWatts", panelW);
        system.put("suggestedPanels", suggested);
        system.put("panelsUsed", panelsUsed);
        system.put("arrayKwp", panelsUsed * panelW / 1000);
        system.put("dailyYieldKwh", panelsUsed * panelW / 1000 * sun * eff);
        system.put("matchedPackage", match == null ? "" : match.get("name"));
        system.put("scale", scale);
        system.put("series", withPanels ? "Home Series (solar)" : "Basic Series (inverter and battery only)");

        List<String> warnings = new ArrayList<>();
        for (String c : new String[]{inv, bat, withPanels ? panel : ""})
            if (!c.isEmpty() && !items.containsKey(c)) warnings.add(c + " is not in Items");
        for (Map<String, Object> l : lines)  // the chosen equipment and extras only; some package accessories are free (e.g. built-in BMS)
            if (num(l, "qty") > 0 && num(l, "unitCost") == 0 && !Boolean.TRUE.equals(l.get("owned")) && (l.get("inPackage") == null && !INSTALL_CODE.equals(l.get("code")))) warnings.add(l.get("code") + " (" + l.get("description") + ") has no cost in Items, so it is priced at ₦0");
        if (match == null && anything) warnings.add("No standard package to match: accessories and installation are not added");
        if (anything && nInv == 0 && !instOver) warnings.add("No inverter on this quote: installation is priced as for the whole matched package. Type the installation fee for a smaller job.");
        if ("Prepaid".equalsIgnoreCase(wPlan) && wPrice == null && cash > 0) warnings.add("Extended warranty: enter a prepaid term of 1-10 years");

        List<String> own = new ArrayList<>();
        if (ownInv && nInv > 0) own.add(String.format(Locale.ROOT, "inverter (%s kVA)", fmt(invKva)));
        if (ownBat && nBat > 0) own.add(String.format(Locale.ROOT, "battery (%s kWh)", fmt(batKwh)));
        if (ownPanels && panelsUsed > 0) own.add(String.format(Locale.ROOT, "%d panels", panelsUsed));
        system.put("customerOwns", String.join(", ", own));
        String summary = (own.isEmpty() ? "" : "Integration: customer's own " + String.join(" and ", own) + " (not sold). ") + String.format(Locale.ROOT, "Custom system: %s kVA inverter, %s kWh battery%s. Built from %s. Yearly maintenance and support: ₦%,.0f.",
                fmt(invKva), fmt(batKwh), withPanels ? String.format(Locale.ROOT, ", %d × %s W panels (%s kWp)", panelsUsed, fmt(panelW), fmt(round2(panelsUsed * panelW / 1000))) : ", no panels",
                match == null ? "no matched package" : match.get("name") + (scale > 1 ? String.format(Locale.ROOT, " (scaled x%.2f)", scale) : ""), maint);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("system", system);
        out.put("lines", lines);
        out.put("pricing", pricing);
        out.put("quoteLines", qlines);
        out.put("warnings", warnings);
        out.put("summary", summary);
        out.put("showsCosts", true);
        return out;
    }

    private static Map<String, Object> addLine(List<Map<String, Object>> lines, Map<String, Map<String, Object>> items, String code,
                                               String with, Double inPkg, double qty, double markup, boolean overridden) {
        if (code == null || code.isEmpty()) return null;
        Map<String, Object> it = items.getOrDefault(code, Map.of());
        double cost = num(it, "standard_unit_cost");
        double unitPrice = round0(cost * (1 + markup));
        Map<String, Object> l = new LinkedHashMap<>();
        l.put("code", code);
        l.put("description", it.isEmpty() ? "Item code not found" : str(it, "description"));
        l.put("category", str(it, "category"));
        l.put("scalesWith", with);
        if (inPkg != null) l.put("inPackage", inPkg);
        l.put("qty", qty);
        l.put("overridden", overridden);
        l.put("unitCost", cost);
        l.put("lineCost", qty * cost);
        l.put("unitPrice", unitPrice);
        l.put("linePrice", qty * unitPrice);
        lines.add(l);
        return l;
    }

    private static boolean yes(Map<String, Object> in, String k) {
        Object v = in.get(k);
        return Boolean.TRUE.equals(v) || "yes".equalsIgnoreCase(String.valueOf(v)) || "true".equalsIgnoreCase(String.valueOf(v));
    }

    /** The customer's own equipment: shown and used for sizing, but nothing to pay and no quote line. */
    private static void owned(Map<String, Object> l, boolean own) {
        if (l == null || !own) return;
        l.put("owned", true);
        l.put("unitCost", 0.0); l.put("lineCost", 0.0); l.put("unitPrice", 0.0); l.put("linePrice", 0.0);
    }

    private static double cap(Map<String, Map<String, Object>> items, String code) {
        return code.isEmpty() ? 0 : num(items.getOrDefault(code, Map.of()), "capacity_w_kva_kwh");
    }

    private static double set(JsonNode s, String k, double dflt) {
        JsonNode n = s.get(k);
        if (n == null || n.isNull() || n.asText().isBlank()) return dflt;
        try { return n.isNumber() ? n.asDouble() : Double.parseDouble(n.asText()); } catch (NumberFormatException e) { return dflt; }
    }

    private static double opt(Map<String, Object> in, String k, double dflt) {
        return has(in, k) ? num(in, k) : dflt;
    }

    private static String fmt(double v) {
        return v == Math.rint(v) ? String.valueOf((long) v) : String.valueOf(round2(v));
    }
}
