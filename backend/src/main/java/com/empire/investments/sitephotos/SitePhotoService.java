package com.empire.investments.sitephotos;

import com.empire.investments.assistant.GeoTag;
import com.empire.investments.audit.Audit;
import com.empire.investments.model.User;
import com.empire.investments.ops.OpsAccess;
import com.empire.investments.ops.OpsSchema;
import com.empire.investments.ops.OpsService;
import com.empire.investments.ops.WorkOrderStock;
import com.empire.investments.portal.PrivateStorage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.*;

/**
 * Guided before and after installation photos on a work order. Operations and Sales staff, admins and the work
 * order's own technician take them, step by step; each is compressed on the phone, stamped and geotagged (EXIF GPS),
 * and kept forever: only a super admin deletes one, and that is in the audit log. A work order cannot be marked
 * Completed, QC passed or Closed until the required photos are in (work orders issued from the start date on).
 */
@Service
public class SitePhotoService {

    private static final Logger log = LoggerFactory.getLogger(SitePhotoService.class);
    static final ZoneId LAGOS = ZoneId.of("Africa/Lagos");
    static final int MAX_IMAGE_CHARS = 3_000_000;
    /** Work orders issued before this day were started before the photos existed: they are not held up. */
    static final LocalDate FROM = LocalDate.of(2026, 12, 24);
    public static final Set<String> DONE = Set.of("completed", "qc passed", "closed");

    private final SitePhotoRepository repo;
    private final OpsService ops;
    private final OpsAccess access;
    private final PrivateStorage storage;
    private final OpsSchema schema;

    public SitePhotoService(SitePhotoRepository repo, OpsService ops, OpsAccess access, PrivateStorage storage, OpsSchema schema) {
        this.repo = repo;
        this.ops = ops;
        this.access = access;
        this.storage = storage;
        this.schema = schema;
    }

    /** uploaded: chosen from the phone's gallery, not taken in the app; takenAt: when the photo says it was taken. */
    public record Gps(Double lat, Double lng, Double accuracyM, String noGps, boolean uploaded, String takenAt) {
        public Gps(Double lat, Double lng, Double accuracyM, String noGps) { this(lat, lng, accuracyM, noGps, false, null); }
        boolean has() { return lat != null && lng != null && Math.abs(lat) <= 90 && Math.abs(lng) <= 180 && !(lat == 0 && lng == 0); }
    }

    static String s(Map<String, Object> r, String k) {
        Object v = r == null ? null : r.get(k);
        return v == null ? "" : String.valueOf(v).trim();
    }

    Map<String, Object> workOrder(String wo) {
        String w = wo == null ? "" : wo.trim();
        for (Map<String, Object> r : ops.computedAll().getOrDefault("Work_Orders", List.of()))
            if (w.equalsIgnoreCase(s(r, "wo_no"))) return r;
        throw new ResponseStatusException(HttpStatus.NOT_FOUND, w + " not found");
    }

    /** What the job installs: panels and/or storage (inverter, batteries). Unknown: every step is asked for. */
    public record Kit(boolean panels, boolean storage, boolean known, String what, String from) {
        static final Kit UNKNOWN = new Kit(true, true, false, "", "");
    }

    /** From the work order's parts, else the sale's quotation or package list, by item category. */
    Kit kit(Map<String, Object> wo) {
        return kitOf(ops.computedAll(), schema.packages(), wo);
    }

    /** The same, from data already read (for jobs that go through many work orders at once). */
    public static Kit kitOf(Map<String, List<Map<String, Object>>> all, com.fasterxml.jackson.databind.JsonNode packages, Map<String, Object> wo) {
        try {
            Map<String, String> cat = new HashMap<>();
            for (Map<String, Object> it : all.getOrDefault("Items", List.of())) cat.putIfAbsent(s(it, "item_code").toLowerCase(Locale.ROOT), s(it, "category").toLowerCase(Locale.ROOT));
            String woNo = s(wo, "wo_no");
            List<String> codes = new ArrayList<>();
            for (Map<String, Object> l : all.getOrDefault("WO_Lines", List.of()))
                if (!woNo.isEmpty() && woNo.equalsIgnoreCase(s(l, "wo_no"))) codes.add(s(l, "item_code"));
            String from = "the work order's parts";
            if (codes.isEmpty() && !s(wo, "sale_id").isEmpty()) {
                Map<String, Object> parts = WorkOrderStock.partsFor(all, packages, s(wo, "sale_id"));
                Object lines = parts.get("lines");
                if (lines instanceof List<?> ls) for (Object o : ls) if (o instanceof Map<?, ?> m && m.get("item_code") != null) codes.add(String.valueOf(m.get("item_code")));
                from = String.valueOf(parts.getOrDefault("source", "the sale"));
            }
            boolean panels = false, storage = false;
            for (String c : codes) {
                String k = cat.getOrDefault(c.toLowerCase(Locale.ROOT), "");
                if (k.equals("panel")) panels = true;
                if (k.equals("inverter") || k.equals("battery")) storage = true;
            }
            if (!panels && !storage) return Kit.UNKNOWN;
            String what = panels && storage ? "Solar panels with inverter and batteries" : panels ? "Solar panels only" : "Backup only: inverter and batteries, no panels";
            return new Kit(panels, storage, true, what, from);
        } catch (Exception e) {
            log.warn("Could not tell what {} installs: {}", s(wo, "wo_no"), e.getClass().getSimpleName());
            return Kit.UNKNOWN;
        }
    }

    static List<SitePhotoSteps.Step> stepsFor(Kit k) {
        return SitePhotoSteps.ALL.stream().filter(st -> st.appliesTo(k.panels(), k.storage())).toList();
    }

    static boolean admin(User u) { return u.getRole() == User.Role.ADMIN || u.getRole() == User.Role.SUPER_ADMIN; }

    /** Takes photos: admins, Operations and Sales staff, and the technician on this work order. */
    boolean canTake(User u, Map<String, Object> wo) {
        if (u == null || !u.isActive()) return false;
        if (admin(u)) return true;
        if (u.getRole() == User.Role.STAFF)
            return u.hasDepartment(User.Department.OPERATIONS) || u.hasDepartment(User.Department.SALES);
        String tech = s(wo, "technician");
        return !tech.isEmpty() && (u.getRole() == User.Role.TECHNICIAN || u.portalRoles().contains(User.Role.TECHNICIAN))
                && u.hasNameFor(User.Role.TECHNICIAN, tech);
    }

    /** Sees them: those who take them, and staff who can open the Work Orders tab. */
    boolean canSee(User u, Map<String, Object> wo) {
        if (canTake(u, wo)) return true;
        return u != null && u.getRole() == User.Role.STAFF && access.canView(u, "Work_Orders");
    }

    /** What a work order installs, for the check-in message (backup-only customers are not told about panels). */
    public Map<String, Object> system(User u, String woNo) {
        Map<String, Object> wo = workOrder(woNo);
        if (!canSee(u, wo)) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You cannot see this work order");
        Kit k = kit(wo);
        return Map.of("panels", k.panels(), "storage", k.storage(), "known", k.known(), "what", k.what());
    }

    public Map<String, Object> view(User u, String woNo) {
        Map<String, Object> wo = workOrder(woNo);
        if (!canSee(u, wo)) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Not for your account");
        List<SitePhoto> photos = photosOf(s(wo, "wo_no"), s(wo, "_key"));
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("wo", s(wo, "wo_no"));
        out.put("customer", s(wo, "customer"));
        out.put("site", s(wo, "site_address"));
        out.put("technician", s(wo, "technician"));
        out.put("status", s(wo, "status"));
        out.put("canTake", canTake(u, wo) && !"cancelled".equalsIgnoreCase(s(wo, "status")));
        out.put("canDelete", u.getRole() == User.Role.SUPER_ADMIN);
        out.put("required", needsPhotos(wo));
        Kit kit = kit(wo);
        out.put("system", kit.what());
        out.put("systemFrom", kit.from());
        List<Map<String, Object>> phases = new ArrayList<>();
        for (String phase : List.of("BEFORE", "AFTER")) {
            List<Map<String, Object>> steps = new ArrayList<>();
            int need = 0, have = 0;
            for (SitePhotoSteps.Step st : stepsFor(kit)) {
                if (!st.phase().equals(phase)) continue;
                List<Map<String, Object>> list = new ArrayList<>();
                for (SitePhoto p : photos) if (p.getPhase().equals(phase) && p.getStep().equals(st.key())) list.add(item(p));
                if (st.required()) { need++; if (!list.isEmpty()) have++; }
                steps.add(Map.of("key", st.key(), "title", st.title(), "hint", st.hintFor(kit.panels()), "required", st.required(), "photos", list));
            }
            phases.add(Map.of("phase", phase, "steps", steps, "need", need, "have", have));
        }
        out.put("phases", phases);
        out.put("missing", missing(wo, s(wo, "_key"), kit));
        return out;
    }

    static Map<String, Object> item(SitePhoto p) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", p.getId());
        m.put("at", p.getAt().toString());
        m.put("name", p.getFullName() == null || p.getFullName().isBlank() ? p.getUsername() : p.getFullName());
        if (p.getLat() != null) { m.put("lat", p.getLat()); m.put("lng", p.getLng()); m.put("accuracyM", p.getAccuracyM()); }
        else m.put("noGps", p.getNoGpsReason());
        m.put("photo", p.getStorageKey() != null);
        if ("upload".equals(p.getSource())) m.put("uploaded", true);
        if (p.getTakenAt() != null) m.put("takenAt", p.getTakenAt().toString());
        return m;
    }

    public Map<String, Object> add(User u, String woNo, String phase, String step, String image, Gps gps) {
        Map<String, Object> wo = workOrder(woNo);
        if (!canTake(u, wo)) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only Operations, Sales, admins and this job's technician take these photos");
        if ("cancelled".equalsIgnoreCase(s(wo, "status"))) throw new ResponseStatusException(HttpStatus.CONFLICT, s(wo, "wo_no") + " is cancelled");
        SitePhotoSteps.Step st = SitePhotoSteps.find(phase, step);
        if (st == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown photo step");
        String raw = image == null ? "" : image.trim();
        String type = "image/jpeg";
        java.util.regex.Matcher mm = java.util.regex.Pattern.compile("^data:(image/[a-z]+);base64,").matcher(raw);
        if (mm.find()) { type = mm.group(1); raw = raw.substring(mm.end()); }
        if (!type.equals("image/jpeg") && !type.equals("image/png")) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Send a photo");
        if (raw.isEmpty()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Take or choose the photo first");
        if (raw.length() > MAX_IMAGE_CHARS) throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE, "That photo is too big. Please take it again.");
        byte[] bytes;
        try { bytes = Base64.getDecoder().decode(raw); } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "That photo could not be read. Please take it again.");
        }
        if (bytes.length < 4 || !(type.equals("image/png") || ((bytes[0] & 0xFF) == 0xFF && (bytes[1] & 0xFF) == 0xD8)))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "That is not a photo");
        ZonedDateTime now = ZonedDateTime.now(LAGOS);
        SitePhoto p = new SitePhoto();
        p.setWoNo(s(wo, "wo_no"));
        p.setWoKey(s(wo, "_key").isEmpty() ? null : s(wo, "_key"));
        p.setPhase(st.phase());
        p.setStep(st.key());
        p.setAt(now.toLocalDateTime().withNano(0));
        p.setUsername(u.getUsername());
        p.setFullName(u.getFullName());
        boolean uploaded = gps != null && gps.uploaded();
        p.setSource(uploaded ? "upload" : "camera");
        LocalDateTime taken = uploaded ? takenAt(gps.takenAt(), now.toLocalDateTime()) : null;
        p.setTakenAt(taken);
        if (gps != null && gps.has()) {
            p.setLat(gps.lat()); p.setLng(gps.lng());
            p.setAccuracyM(gps.accuracyM() == null ? null : (double) Math.round(gps.accuracyM()));
            if (type.equals("image/jpeg")) bytes = GeoTag.withGps(bytes, p.getLat(), p.getLng(), p.getAccuracyM(), taken == null ? now : taken.atZone(LAGOS));
        } else {
            String why = gps == null || gps.noGps() == null || gps.noGps().isBlank() ? (uploaded ? "The uploaded photo has no location in it" : "No location from the phone") : gps.noGps().trim();
            p.setNoGpsReason(why.length() > 120 ? why.substring(0, 120) : why);
        }
        String key = "site-photos/" + p.getWoNo().replaceAll("[^A-Za-z0-9-]", "") + "/" + st.phase().toLowerCase(Locale.ROOT) + "-" + st.key() + "-" + UUID.randomUUID() + (type.equals("image/png") ? ".png" : ".jpg");
        try {
            storage.put(key, bytes, type);
        } catch (Exception e) {
            log.warn("Site photo for {} not stored: {}", p.getWoNo(), e.getClass().getSimpleName());
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "The photo could not be saved just now. Please try again.");
        }
        p.setStorageKey(key);
        p.setSizeBytes(bytes.length);
        repo.save(p);
        log.info("{} {} the {} photo '{}' on {} ({} KB, {})", u.getUsername(), uploaded ? "uploaded" : "took", st.phase(), st.key(), p.getWoNo(), bytes.length / 1024,
                p.getLat() == null ? "no GPS" : "GPS");
        return view(u, p.getWoNo());
    }

    /** When an uploaded photo says it was taken (from its own data, Lagos time); none if missing, unreadable or in the future. */
    static LocalDateTime takenAt(String iso, LocalDateTime now) {
        if (iso == null || iso.isBlank()) return null;
        try {
            LocalDateTime t = LocalDateTime.parse(iso.trim().length() > 19 ? iso.trim().substring(0, 19) : iso.trim());
            return t.isAfter(now.plusMinutes(10)) || t.getYear() < 2000 ? null : t;
        } catch (Exception e) { return null; }
    }

    public Map.Entry<byte[], String> photo(User u, long id) {
        SitePhoto p = repo.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Not found"));
        if (!canSee(u, workOrder(p.getWoNo()))) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Not for your account");
        try {
            return Map.entry(storage.get(p.getStorageKey()), p.getStorageKey().endsWith(".png") ? "image/png" : "image/jpeg");
        } catch (Exception e) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "The photo could not be found");
        }
    }

    /** Only a super admin deletes a site photo; it goes in the audit log. */
    public Map<String, Object> delete(User u, long id) {
        if (u == null || u.getRole() != User.Role.SUPER_ADMIN) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only a super admin can delete an installation photo");
        SitePhoto p = repo.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        try { if (p.getStorageKey() != null) storage.delete(p.getStorageKey()); }
        catch (Exception e) { log.warn("Site photo {} not deleted from storage: {}", id, e.getClass().getSimpleName()); }
        repo.delete(p);
        SitePhotoSteps.Step st = SitePhotoSteps.find(p.getPhase(), p.getStep());
        Audit.note("Deleted an installation photo", p.getWoNo() + " photo #" + id,
                (p.getPhase().equals("BEFORE") ? "Before" : "After") + ": " + (st == null ? p.getStep() : st.title()) + ", taken by " + p.getUsername() + " on " + p.getAt().toLocalDate());
        return view(u, p.getWoNo());
    }

    /** Work orders issued on or after the start day must have the required photos before they are finished. */
    static boolean needsPhotos(Map<String, Object> wo) {
        String d = s(wo, "date_issued");
        try { return d.length() >= 10 && !LocalDate.parse(d.substring(0, 10)).isBefore(FROM); } catch (Exception e) { return false; }
    }

    /** This work order's photos: same number and same row (a reused number does not inherit them). */
    List<SitePhoto> photosOf(String woNo, String key) {
        List<SitePhoto> all = repo.findByWoNoIgnoreCaseOrderByAtAsc(woNo);
        if (key == null || key.isBlank()) return all.stream().filter(p -> p.getWoKey() == null).toList();
        return all.stream().filter(p -> key.equals(p.getWoKey())).toList();
    }

    /** The required steps for this job's system with no photo yet, as "Before: Front of the property". */
    List<String> missing(Map<String, Object> wo, String key, Kit kit) {
        Set<String> have = new HashSet<>();
        for (SitePhoto p : photosOf(s(wo, "wo_no"), key)) have.add(p.getPhase() + "/" + p.getStep());
        List<String> out = new ArrayList<>();
        for (SitePhotoSteps.Step st : stepsFor(kit))
            if (st.required() && !have.contains(st.phase() + "/" + st.key()))
                out.add((st.phase().equals("BEFORE") ? "Before: " : "After: ") + st.title());
        return out;
    }

    /** Null when the work order may be finished; otherwise what is missing. */
    public String blockFinish(Map<String, Object> wo, String key) {
        if (!needsPhotos(wo)) return null;
        List<String> m = missing(wo, key == null || key.isBlank() ? s(wo, "_key") : key, kit(wo));
        if (m.isEmpty()) return null;
        return "Take the installation photos first (" + m.size() + " missing: " + String.join("; ", m.subList(0, Math.min(4, m.size())))
                + (m.size() > 4 ? "; …" : "") + "). Open Before and after photos on the work order.";
    }
}
