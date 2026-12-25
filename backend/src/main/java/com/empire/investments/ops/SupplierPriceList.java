package com.empire.investments.ops;

import com.empire.investments.audit.Audit;
import com.empire.investments.model.User;
import com.empire.investments.paydocs.ReceiptReader;
import com.empire.investments.portal.PrivateStorage;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static com.empire.investments.ops.OpsCalculator.num;
import static com.empire.investments.ops.OpsCalculator.str;

/**
 * A supplier's price list (PDF): read line by line, each line matched to our item (the match made for this supplier
 * before is remembered), checked by a person, then saved to Supplier price lists. Those prices are used only on that
 * supplier's purchase orders, including the parts work orders are waiting for; Items costs, and so packages, quotes
 * and the price floor, are never changed.
 */
@RestController
@RequestMapping("/api/supplier-prices")
public class SupplierPriceList {
    static final String SHEET = "Supplier_Prices";
    static final long MAX_BYTES = 15L * 1024 * 1024;
    static final Pattern MONEY = Pattern.compile("(?<![\\d.])(?:₦|NGN|N)?\\s?(\\d{1,3}(?:,\\d{3})+(?:\\.\\d{1,2})?|\\d{3,}(?:\\.\\d{1,2})?)(?![\\d%])");
    static final Pattern SKIP = Pattern.compile("(?i)\\b(sub ?total|grand total|total|vat|page \\d|account (no|number)|bank|tel|phone|email|www\\.|date|street|road|bus stop|address|showroom|price on request)\\b");
    private final OpsService ops;
    private final OpsAccess access;
    private final PrivateStorage storage;

    public SupplierPriceList(OpsService ops, OpsAccess access, PrivateStorage storage) {
        this.ops = ops;
        this.access = access;
        this.storage = storage;
    }

    /** One priced line read from the list. */
    record Line(String description, List<Double> prices) {}

    /** The priced lines of a price list's text: a description and the amounts on the line (the last is usually the price). */
    static List<Line> lines(String text) {
        List<Line> out = new ArrayList<>();
        for (String raw : text.split("\\r?\\n")) {
            String l = raw.replace('\u00a0', ' ').trim();
            if (l.length() < 4 || SKIP.matcher(l).find()) continue;
            List<Double> prices = new ArrayList<>();
            Matcher m = MONEY.matcher(l);
            StringBuilder desc = new StringBuilder();
            int last = 0;
            while (m.find()) {
                double v = Double.parseDouble(m.group(1).replace(",", ""));
                // a model number or a size (e.g. 620W, 5kVA) is not a price: only amounts of ₦100 or more that are not followed by a unit
                String after = l.substring(m.end()).trim().toLowerCase(Locale.ROOT);
                if (v < 100 || after.matches("^(w|kw|kva|kwh|ah|v|a|mm|m|way|pcs|pieces)\\b.*")) continue;
                prices.add(v);
                desc.append(l, last, m.start());
                last = m.end();
            }
            if (prices.isEmpty()) continue;
            desc.append(l.substring(last));
            // the naira sign often comes out as a box or a replacement character: anything that is not text goes
            String d = desc.toString().replaceAll("^\\s*\\d{1,3}[.)]?\\s+", "").replaceAll("[^\\p{L}\\p{N}\\s.,()/&+%'\\-–]", " ")
                    .replaceAll("\\s{2,}", " ").replaceAll("[\\s–-]+$", "").trim();
            if (d.replaceAll("[^A-Za-z]", "").length() < 3) continue;
            out.add(new Line(d, prices));
        }
        return out;
    }

    static Set<String> tokens(String s) {
        Set<String> out = new LinkedHashSet<>();
        if (s == null) return out;
        String t = s.toLowerCase(Locale.ROOT).replaceAll("(\\d)\\s+(w|kw|kva|kwh|ah|v)\\b", "$1$2");
        for (String w : t.split("[^a-z0-9.]+")) if (w.length() >= 2 && !w.matches("the|and|for|with|of|pcs|pc|unit|units|each")) out.add(w.replaceAll("\\.$", ""));
        return out;
    }

    static String category(String s) {
        String t = s.toLowerCase(Locale.ROOT);
        if (t.matches(".*\\b(panel|module|pv|mono|bifacial)\\b.*")) return "Panel";
        if (t.matches(".*\\binverter\\b.*")) return "Inverter";
        if (t.matches(".*\\b(battery|lithium|lifepo4?|gel)\\b.*")) return "Battery";
        return "";
    }

    /** How well a line's description fits an item (0 to about 1.5). */
    static double fit(String desc, Map<String, Object> item) {
        Set<String> d = tokens(desc);
        if (d.isEmpty()) return 0;
        Set<String> it = tokens(String.join(" ", str(item, "item_code"), str(item, "description"), str(item, "make"), str(item, "model_spec")));
        int hit = 0;
        for (String w : d) if (it.contains(w)) hit++;
        double score = (double) hit / d.size();
        double cap = num(item, "capacity_w_kva_kwh");
        if (cap > 0) {
            String c = (cap == Math.floor(cap) ? String.valueOf((long) cap) : String.valueOf(cap));
            if (d.stream().anyMatch(w -> w.equals(c) || w.startsWith(c) && w.substring(c.length()).matches("w|kw|kva|kwh|ah"))) score += 0.35;
        }
        // sizes must agree: a 9-way box is not a 12-way one, a 200A switch not a 100A one, 4mm wire not 2.5mm
        Map<String, Set<String>> ds = sizes(desc), is = sizes(String.join(" ", str(item, "description"), str(item, "model_spec")));
        for (Map.Entry<String, Set<String>> e : ds.entrySet()) {
            Set<String> mine = is.get(e.getKey());
            if (mine == null) continue;
            score += Collections.disjoint(mine, e.getValue()) ? -0.8 : 0.4;
        }
        String cd = category(desc), ci = str(item, "category");
        if (!cd.isEmpty() && !ci.isEmpty()) score += cd.equalsIgnoreCase(ci) ? 0.15 : -0.5;
        if (desc.toUpperCase(Locale.ROOT).contains(str(item, "item_code").toUpperCase(Locale.ROOT)) && !str(item, "item_code").isEmpty()) score += 1;
        return score;
    }

    private static final java.util.regex.Pattern WAYS = java.util.regex.Pattern.compile("(?i)(\\d+)\\s*-?\\s*way\\b"),
            AMPS = java.util.regex.Pattern.compile("(?i)(\\d+)\\s*a\\b"),
            MM = java.util.regex.Pattern.compile("(?i)(\\d+(?:\\.\\d+)?)\\s*mm\\b");

    /** The sizes written in a description, by kind: ways (boxes), amps, mm (wire). */
    static Map<String, Set<String>> sizes(String text) {
        Map<String, Set<String>> out = new HashMap<>();
        String t = text == null ? "" : text;
        for (Object[] k : new Object[][]{{"way", WAYS}, {"a", AMPS}, {"mm", MM}}) {
            java.util.regex.Matcher m = ((java.util.regex.Pattern) k[1]).matcher(t);
            while (m.find()) out.computeIfAbsent((String) k[0], x -> new HashSet<>()).add(m.group(1));
        }
        return out;
    }

    static String norm(String s) {
        return s == null ? "" : s.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", " ").trim();
    }

    private User user(UserDetails p) {
        User u = ops.user(p.getUsername());
        if (!access.canEdit(u, SHEET)) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Operations or an admin uploads supplier price lists");
        return u;
    }

    /** Reads the PDF and suggests our item for each priced line. Nothing is saved but the file. */
    @PostMapping(value = "/read", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Map<String, Object> read(@RequestParam("file") MultipartFile file, @RequestParam String supplier, @AuthenticationPrincipal UserDetails p) throws IOException {
        User u = user(p);
        if (file == null || file.isEmpty() || file.getSize() > MAX_BYTES) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose the price list (a PDF up to 15 MB)");
        byte[] bytes = file.getBytes();
        if (bytes.length < 5 || !new String(bytes, 0, 5, java.nio.charset.StandardCharsets.US_ASCII).equals("%PDF-"))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The price list must be a PDF");
        Map<String, List<Map<String, Object>>> all = ops.computedAll();
        if (all.getOrDefault("Suppliers", List.of()).stream().noneMatch(s -> supplier.trim().equalsIgnoreCase(str(s, "supplier_name"))))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose the supplier from Suppliers first");
        String text = ReceiptReader.pdfText(bytes, 40);
        if (text.isBlank())
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "No text could be read from this PDF (it may be a scan or a photo). Ask the supplier for the PDF they printed from, or type the prices into Supplier price lists.");
        String name = Optional.ofNullable(file.getOriginalFilename()).orElse("price-list.pdf").replaceAll("[^A-Za-z0-9._-]", "_");
        if (name.length() > 100) name = name.substring(name.length() - 100);
        LocalDate today = LocalDate.now(ZoneId.of("Africa/Lagos"));
        String key = "supplier-price-lists/" + today.getYear() + "/" + UUID.randomUUID() + "-" + name;
        storage.put(key, bytes, "application/pdf");

        // what this supplier's lines were matched to before
        Map<String, String> remembered = new HashMap<>();
        for (Map<String, Object> r : all.getOrDefault(SHEET, List.of()))
            if (supplier.trim().equalsIgnoreCase(str(r, "supplier")) && !str(r, "item_code").isEmpty())
                remembered.put(norm(str(r, "supplier_description")), str(r, "item_code"));
        List<Map<String, Object>> items = all.getOrDefault("Items", List.of()).stream().filter(i -> !"No".equalsIgnoreCase(str(i, "active"))).toList();
        Map<String, Map<String, Object>> byCode = new HashMap<>();
        for (Map<String, Object> i : items) byCode.put(str(i, "item_code").toUpperCase(Locale.ROOT), i);

        List<Map<String, Object>> out = new ArrayList<>();
        for (Line l : lines(text)) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("description", l.description());
            m.put("prices", l.prices());
            m.put("price", l.prices().get(l.prices().size() - 1));
            String code = remembered.get(norm(l.description()));
            String how = "";
            double best = 0;
            if (code != null) how = "matched before";
            else {
                for (Map<String, Object> i : items) {
                    double f = fit(l.description(), i);
                    if (f > best) { best = f; code = str(i, "item_code"); }
                }
                if (best >= 0.6) how = best >= 1 ? "good match" : "check this match";
                else code = null;
            }
            m.put("itemCode", code);
            m.put("match", how);
            Map<String, Object> it = code == null ? null : byCode.get(code.toUpperCase(Locale.ROOT));
            if (it != null) { m.put("itemDescription", str(it, "description")); m.put("itemsCost", num(it, "standard_unit_cost")); }
            out.add(m);
        }
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("sourceFile", name);
        res.put("storageKey", key);
        res.put("lines", out);
        res.put("pagesRead", Math.min(40, text.split("\f").length));
        Audit.note("Read a supplier price list", SHEET, supplier + ": " + name + ", " + out.size() + " priced line(s)");
        return res;
    }

    /** Saves the checked lines: one row per item, dated, for that supplier's purchase orders only. */
    @PostMapping("/save")
    @Transactional
    public Map<String, Object> save(@RequestBody Map<String, Object> body, @AuthenticationPrincipal UserDetails p) {
        User u = user(p);
        String supplier = str(body, "supplier"), date = str(body, "date"), file = str(body, "sourceFile");
        boolean inclVat = "Yes".equalsIgnoreCase(str(body, "inclVat")) || Boolean.TRUE.equals(body.get("inclVat"));
        if (supplier.isEmpty()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose the supplier");
        if (date.isEmpty()) date = LocalDate.now(ZoneId.of("Africa/Lagos")).toString();
        List<String> keys = new ArrayList<>();
        if (!(body.get("lines") instanceof List<?> lines)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "No lines to save");
        for (Object o : lines) {
            if (!(o instanceof Map<?, ?> l)) continue;
            String code = l.get("itemCode") == null ? "" : String.valueOf(l.get("itemCode")).trim();
            double price = l.get("price") == null ? 0 : Double.parseDouble(String.valueOf(l.get("price")).replace(",", ""));
            if (code.isEmpty() || price <= 0) continue;
            Map<String, Object> v = new LinkedHashMap<>();
            v.put("price_list_date", date);
            v.put("supplier", supplier);
            v.put("item_code", code);
            v.put("supplier_description", l.get("description") == null ? "" : String.valueOf(l.get("description")));
            v.put("price_as_listed", price);
            v.put("listed_incl_vat", inclVat ? "Yes" : "No");
            v.put("source_file", file);
            keys.add(String.valueOf(ops.create(SHEET, v, u).get("key")));
        }
        Audit.note("Saved a supplier price list", SHEET, supplier + " " + date + ": " + keys.size() + " price(s) from " + file + ". Items costs not changed.");
        return Map.of("saved", keys.size(), "keys", keys);
    }
}
