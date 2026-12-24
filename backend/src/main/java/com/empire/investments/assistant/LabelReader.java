package com.empire.investments.assistant;

import com.anthropic.core.JsonValue;
import com.anthropic.errors.AnthropicServiceException;
import com.anthropic.models.messages.*;
import com.empire.investments.model.User;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.util.*;

/**
 * Photo of a label on site: staff or a technician photographs an appliance's rating plate, an inverter, battery, panel,
 * meter or generator label, and Claude reads it into the form's fields (make, model, watts, kVA, volts, Ah, serial ...).
 * Nothing is saved: the page fills the boxes and the person checks them. It is always on, whatever the Ask Empire switch
 * says, but only for a site assessment or audit that is booked or being corrected: each photo names the assessment.
 * Same key and hourly limit as Ask Empire; the picture is not kept.
 */
@Service
public class LabelReader {

    private static final Logger log = LoggerFactory.getLogger(LabelReader.class);
    static final int MAX_IMAGE_CHARS = 2_000_000;
    static final Set<String> KINDS = Set.of("appliance", "inverter", "battery", "panel", "meter", "generator");

    private final StaffAssistant assistant;
    private final com.empire.investments.ops.OpsService ops;
    private final LabelReadRepository reads;
    private final com.empire.investments.portal.PrivateStorage storage;
    private static final com.fasterxml.jackson.databind.ObjectMapper JSON = new com.fasterxml.jackson.databind.ObjectMapper();

    public LabelReader(StaffAssistant assistant, com.empire.investments.ops.OpsService ops, LabelReadRepository reads,
                       com.empire.investments.portal.PrivateStorage storage) {
        this.assistant = assistant;
        this.ops = ops;
        this.reads = reads;
        this.storage = storage;
    }

    /** Where the phone was when the photo was taken; noGps says why there is no position. */
    public record Gps(Double lat, Double lng, Double accuracyM, String noGps) {
        boolean has() { return lat != null && lng != null && Math.abs(lat) <= 90 && Math.abs(lng) <= 180 && !(lat == 0 && lng == 0); }
    }

    /** Every use is kept: who, when, which assessment, where, the photo (geotagged) and what was read. */
    LabelRead track(User user, String assessment, String kind, byte[] photo, String mediaType, Gps gps) {
        LabelRead r = new LabelRead();
        java.time.ZonedDateTime now = java.time.ZonedDateTime.now(java.time.ZoneId.of("Africa/Lagos"));
        r.setAt(now.toLocalDateTime().withNano(0));
        r.setUsername(user.getUsername());
        r.setFullName(user.getFullName());
        r.setAssessmentId(assessment == null ? null : assessment.trim().toUpperCase(Locale.ROOT));
        r.setKind(kind);
        if (gps != null && gps.has()) {
            r.setLat(gps.lat()); r.setLng(gps.lng());
            r.setAccuracyM(gps.accuracyM() == null ? null : (double) Math.round(gps.accuracyM()));
        } else {
            String why = gps == null || gps.noGps() == null || gps.noGps().isBlank() ? "No location from the phone" : gps.noGps().trim();
            r.setNoGpsReason(why.length() > 120 ? why.substring(0, 120) : why);
        }
        r.setOutcome("Sent");
        try {
            byte[] bytes = photo;
            if (r.getLat() != null && "image/jpeg".equals(mediaType)) bytes = GeoTag.withGps(photo, r.getLat(), r.getLng(), r.getAccuracyM(), now);
            String key = "label-reads/" + now.toLocalDate() + "/" + UUID.randomUUID() + ("image/png".equals(mediaType) ? ".png" : ".jpg");
            storage.put(key, bytes, mediaType);
            r.setStorageKey(key);
        } catch (Exception e) {
            log.warn("Label photo for {} not stored: {}", assessment, e.getClass().getSimpleName());
        }
        return reads.save(r);
    }

    void finish(LabelRead r, String outcome, Map<String, Object> fields, double usd) {
        try {
            r.setOutcome(outcome);
            r.setCostUsd(usd);
            if (fields != null && !fields.isEmpty()) {
                String j = JSON.writeValueAsString(fields);
                r.setFieldsJson(j.length() > 2000 ? j.substring(0, 2000) : j);
            }
            reads.save(r);
        } catch (Exception e) {
            log.warn("Label read {} not updated: {}", r.getId(), e.getClass().getSimpleName());
        }
    }

    static final Set<String> INSTALL_DONE = Set.of("completed", "qc passed", "closed");

    /** One installation that came from the assessment: its status and the day it was completed. */
    public record Install(String status, java.time.LocalDate completed) {}

    /**
     * The day a label photo is deleted: 30 days after the installation is complete; with no installation (or only a
     * cancelled one), 60 days after the assessment. An installation still under way keeps the photo (null).
     */
    static java.time.LocalDate deleteOn(java.time.LocalDate assessed, List<Install> installs) {
        List<Install> live = installs == null ? List.of() : installs.stream()
                .filter(i -> i != null && !"cancelled".equalsIgnoreCase(String.valueOf(i.status()).trim())).toList();
        if (live.isEmpty()) return assessed == null ? null : assessed.plusDays(60);
        java.time.LocalDate last = null;
        for (Install i : live) {
            if (!INSTALL_DONE.contains(String.valueOf(i.status()).trim().toLowerCase(Locale.ROOT))) return null;
            java.time.LocalDate d = i.completed();
            if (d == null) return null;
            if (last == null || d.isAfter(last)) last = d;
        }
        return last.plusDays(30);
    }

    private static String sv(Map<String, Object> r, String k) {
        Object v = r == null ? null : r.get(k);
        return v == null ? "" : String.valueOf(v).trim();
    }

    private static java.time.LocalDate dv(Map<String, Object> r, String k) {
        String s = sv(r, k);
        try { return s.length() >= 10 ? java.time.LocalDate.parse(s.substring(0, 10)) : null; } catch (Exception e) { return null; }
    }

    /** Nightly: deletes the label photos whose time is up (the log entry stays, marked photo deleted). */
    @org.springframework.scheduling.annotation.Scheduled(cron = "0 40 3 * * *", zone = "Africa/Lagos")
    public void purgePhotos() {
        try {
            java.time.LocalDate today = java.time.LocalDate.now(java.time.ZoneId.of("Africa/Lagos"));
            List<LabelRead> old = reads.findByStorageKeyIsNotNullAndAtBefore(today.minusDays(30).atStartOfDay());
            if (old.isEmpty()) return;
            Map<String, List<Map<String, Object>>> all = ops.computedAll();
            Map<String, Map<String, Object>> assessments = new HashMap<>();
            for (Map<String, Object> a : all.getOrDefault("Site_Assessments", List.of())) assessments.put(sv(a, "assessment_id").toUpperCase(Locale.ROOT), a);
            Map<String, List<String>> quotesFor = new HashMap<>();
            for (Map<String, Object> q : all.getOrDefault("Quotations", List.of()))
                if (!sv(q, "assessment_id").isEmpty()) quotesFor.computeIfAbsent(sv(q, "assessment_id").toUpperCase(Locale.ROOT), x -> new ArrayList<>()).add(sv(q, "quote_no"));
            Map<String, List<String>> salesFor = new HashMap<>();
            for (Map<String, Object> sale : all.getOrDefault("Sales", List.of()))
                if (!sv(sale, "quote_no").isEmpty()) salesFor.computeIfAbsent(sv(sale, "quote_no"), x -> new ArrayList<>()).add(sv(sale, "sale_id"));
            Map<String, List<Install>> woFor = new HashMap<>();
            for (Map<String, Object> wo : all.getOrDefault("Work_Orders", List.of()))
                if (!sv(wo, "sale_id").isEmpty()) woFor.computeIfAbsent(sv(wo, "sale_id"), x -> new ArrayList<>()).add(new Install(sv(wo, "status"), dv(wo, "actual_completion")));
            int n = 0;
            for (LabelRead r : old) {
                if (r.isKept()) continue;
                String id = r.getAssessmentId() == null ? "" : r.getAssessmentId().toUpperCase(Locale.ROOT);
                Map<String, Object> a = assessments.get(id);
                java.time.LocalDate assessed = a == null ? null : dv(a, "date_done");
                if (assessed == null) assessed = r.getAt().toLocalDate();
                List<Install> installs = new ArrayList<>();
                for (String q : quotesFor.getOrDefault(id, List.of()))
                    for (String sale : salesFor.getOrDefault(q, List.of())) installs.addAll(woFor.getOrDefault(sale, List.of()));
                java.time.LocalDate when = deleteOn(assessed, installs);
                if (when == null || today.isBefore(when)) continue;
                try {
                    storage.delete(r.getStorageKey());
                    r.setStorageKey(null);
                    r.setPhotoDeletedAt(java.time.LocalDateTime.now(java.time.ZoneId.of("Africa/Lagos")).withNano(0));
                    reads.save(r);
                    n++;
                } catch (Exception e) {
                    log.warn("Label photo {} not deleted: {}", r.getId(), e.getClass().getSimpleName());
                }
            }
            if (n > 0) log.info("Deleted {} label photos whose time was up", n);
        } catch (Exception e) {
            log.warn("Label photo clean-up failed: {}", e.getClass().getSimpleName());
        }
    }

    /** Admins save a photo with a reason (it is then never deleted automatically), as with the walkie-talkie log. */
    public Map<String, Object> keep(User u, long id, boolean keep, String reason) {
        if (u == null || !admin(u)) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only an admin can save a label photo");
        LabelRead r = reads.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "That label photo has been deleted"));
        String why = reason == null ? "" : reason.trim();
        if (keep && why.isEmpty()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Say why this photo is being saved");
        if (why.length() > 300) why = why.substring(0, 300);
        r.setKept(keep);
        r.setKeptBy(keep ? u.getUsername() : null);
        r.setKeptAt(keep ? java.time.LocalDateTime.now(java.time.ZoneId.of("Africa/Lagos")).withNano(0) : null);
        r.setKeptReason(keep ? why : null);
        reads.save(r);
        com.empire.investments.audit.Audit.note(keep ? "Saved a label photo" : "Stopped saving a label photo", "Label photo #" + id,
                r.getKind() + " label on " + r.getAssessmentId() + " by " + r.getUsername() + " on " + r.getAt().toLocalDate() + (keep ? ". Reason: " + why : ""));
        return Map.of("kept", keep);
    }

    /** Only a super admin deletes a label photo and its log entry; the deletion is in the audit log. */
    public void delete(User u, long id) {
        if (u == null || u.getRole() != User.Role.SUPER_ADMIN) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only a super admin can delete a label photo");
        LabelRead r = reads.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        try { if (r.getStorageKey() != null) storage.delete(r.getStorageKey()); }
        catch (Exception e) { log.warn("Label photo {} not deleted from storage: {}", id, e.getClass().getSimpleName()); }
        reads.delete(r);
        com.empire.investments.audit.Audit.note("Deleted a label photo", "Label photo #" + id,
                r.getKind() + " label on " + r.getAssessmentId() + " by " + r.getUsername() + " on " + r.getAt().toLocalDate());
    }

    static boolean admin(User u) { return u.getRole() == User.Role.ADMIN || u.getRole() == User.Role.SUPER_ADMIN; }

    /** The log: admins see every use; staff see the uses on one assessment; a technician sees their own. */
    public List<Map<String, Object>> list(User user, String assessment, java.time.LocalDate from, java.time.LocalDate to) {
        if (!allowed(user)) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Not for your account");
        List<LabelRead> rows;
        java.time.LocalDate t = to == null ? java.time.LocalDate.now(java.time.ZoneId.of("Africa/Lagos")) : to;
        java.time.LocalDate f = from == null ? t.minusDays(30) : from;
        if (assessment != null && !assessment.isBlank()) {
            rows = reads.findByAssessmentIdIgnoreCaseOrderByAtDesc(assessment.trim());
            if (!StaffAssistant.allowed(user)) rows = rows.stream().filter(r -> user.getUsername().equals(r.getUsername())).toList();
        } else if (admin(user)) {
            rows = reads.findByAtBetweenOrderByAtDesc(f.atStartOfDay(), t.plusDays(1).atStartOfDay());
        } else {
            rows = reads.findByUsernameAndAtBetweenOrderByAtDesc(user.getUsername(), f.atStartOfDay(), t.plusDays(1).atStartOfDay());
        }
        double rate = assistant.meter == null ? 1600 : assistant.meter.rate();
        List<Map<String, Object>> out = new ArrayList<>();
        for (LabelRead r : rows) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", r.getId());
            m.put("at", r.getAt().toString());
            m.put("username", r.getUsername());
            m.put("name", r.getFullName() == null || r.getFullName().isBlank() ? r.getUsername() : r.getFullName());
            m.put("assessment", r.getAssessmentId());
            m.put("kind", r.getKind());
            if (r.getLat() != null) { m.put("lat", r.getLat()); m.put("lng", r.getLng()); m.put("accuracyM", r.getAccuracyM()); }
            else m.put("noGps", r.getNoGpsReason());
            m.put("photo", r.getStorageKey() != null);
            if (r.getPhotoDeletedAt() != null) m.put("photoDeletedAt", r.getPhotoDeletedAt().toString());
            m.put("kept", r.isKept());
            if (r.isKept()) { m.put("keptBy", r.getKeptBy()); m.put("keptReason", r.getKeptReason()); }
            m.put("outcome", r.getOutcome());
            m.put("costNgn", Math.round(r.getCostUsd() * rate));
            try { m.put("fields", r.getFieldsJson() == null ? Map.of() : JSON.readValue(r.getFieldsJson(), Map.class)); } catch (Exception e) { m.put("fields", Map.of()); }
            out.add(m);
        }
        return out;
    }

    /** The geotagged photo, for the same people who may see the log entry. */
    public Map.Entry<byte[], String> photo(User user, long id) {
        LabelRead r = reads.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Not found"));
        boolean ok = allowed(user) && (StaffAssistant.allowed(user) || user.getUsername().equals(r.getUsername()));
        if (!ok) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Not for your account");
        if (r.getStorageKey() == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND,
                r.getPhotoDeletedAt() != null ? "The photo was deleted on " + r.getPhotoDeletedAt().toLocalDate() + " (kept 30 days after installation, or 60 days after the assessment)" : "No photo kept");
        try {
            return Map.entry(storage.get(r.getStorageKey()), r.getStorageKey().endsWith(".png") ? "image/png" : "image/jpeg");
        } catch (Exception e) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "The photo could not be found");
        }
    }

    /** The super admin's switch (setting "labelReaderEnabled", on unless turned off): separate from the Ask Empire switch. */
    public boolean enabled() {
        return ops == null || !"No".equalsIgnoreCase(ops.settings().path("labelReaderEnabled").asText("Yes").trim());
    }

    public Map<String, Object> setEnabled(User user, boolean on) {
        if (user == null || user.getRole() != User.Role.SUPER_ADMIN)
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only the super admin turns the label reader on or off");
        ops.saveSettings(Map.of("labelReaderEnabled", on ? "Yes" : "No"), user);
        com.empire.investments.audit.Audit.note(on ? "Turned the label reader on" : "Turned the label reader off", "Label reader (solar audit)", "");
        return status(user);
    }

    public Map<String, Object> status(User user) {
        return Map.of("enabled", enabled(), "configured", assistant.configured(),
                "canSwitch", user != null && user.getRole() == User.Role.SUPER_ADMIN);
    }

    /** The photo must belong to a site assessment that is booked or done (a done one can be corrected). */
    void checkAssessment(String id) {
        String a = id == null ? "" : id.trim();
        if (a.isEmpty()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The label reader works inside a site assessment or audit");
        for (Map<String, Object> r : ops.computedAll().getOrDefault("Site_Assessments", List.of()))
            if (a.equalsIgnoreCase(String.valueOf(r.get("assessment_id")))) {
                String st = String.valueOf(r.getOrDefault("status", ""));
                if (st.isEmpty() || st.equalsIgnoreCase("Booked") || st.equalsIgnoreCase("Done")) return;
                throw new ResponseStatusException(HttpStatus.CONFLICT, a + " is " + st.toLowerCase(Locale.ROOT) + ": the label reader is for open assessments");
            }
        throw new ResponseStatusException(HttpStatus.NOT_FOUND, a + " not found");
    }

    static boolean allowed(User u) {
        if (u == null || !u.isActive()) return false;
        if (StaffAssistant.allowed(u)) return true;
        return u.getRole() == User.Role.TECHNICIAN || u.portalRoles().contains(User.Role.TECHNICIAN);
    }

    static final String GUIDE = """
            You read equipment labels for Empire International Limited, a solar installer in Nigeria. A staff member on a \
            site visit has photographed a label: an appliance rating plate (fridge, freezer, air conditioner, pump, TV, \
            iron, microwave ...), or a solar inverter, battery, solar panel, electricity meter or generator nameplate.

            Read only what is printed on the label and call the fill_label tool once. Leave out any field you cannot read \
            clearly: never guess a number. Numbers are plain numbers without units. Watts are the rated (running) power: \
            for an air conditioner or fridge use the rated input power, not the cooling capacity in BTU. If only volts and \
            amps are printed, give both and leave watts out (the app works it out). For an inverter give kVA (a 5000 VA \
            label is 5 kVA) and the battery voltage it takes. For a battery give its type (Lithium / LiFePO4, Tubular, \
            Gel / AGM, Lead-acid), volts and amp-hours. For a panel give the maximum power (Pmax) in watts. For a meter \
            give the meter number as serial and whether it is prepaid. Do not copy phone numbers, emails or addresses. \
            If the picture is not a readable label, call fill_label with only a note saying what to retake.""";

    private static Map<String, Object> str(String d) { return Map.of("type", "string", "description", d); }
    private static Map<String, Object> num(String d) { return Map.of("type", "number", "description", d); }

    static Tool tool() {
        Map<String, Object> props = new LinkedHashMap<>();
        props.put("item", str("What it is, in a few words, e.g. 'Chest freezer', 'Split air conditioner 1.5 HP', 'Hybrid inverter'"));
        props.put("make", str("Brand"));
        props.put("model", str("Model number or name"));
        props.put("serial", str("Serial number (or the meter number)"));
        props.put("watts", num("Rated power in watts (Pmax for a panel)"));
        props.put("volts", num("Rated voltage (for an inverter: its battery voltage)"));
        props.put("amps", num("Rated current in amps"));
        props.put("kva", num("Inverter or generator size in kVA"));
        props.put("kw", num("Power in kW where the label gives kW"));
        props.put("ah", num("Battery amp-hours"));
        props.put("kwh", num("Battery energy in kWh where printed"));
        props.put("battery_type", str("Lithium / LiFePO4, Tubular, Gel / AGM or Lead-acid"));
        props.put("inverter_type", str("Hybrid, Off-grid, Grid-tie or UPS / inverter only"));
        props.put("phase", str("Single phase or Three phase"));
        props.put("fuel", str("Generator fuel: Petrol, Diesel or Gas"));
        props.put("year", num("Year of manufacture if printed"));
        props.put("prepaid", str("For a meter: Yes or No"));
        props.put("note", str("Anything unclear, or what to photograph again"));
        return Tool.builder()
                .name("fill_label")
                .description("Put what the label says into the site assessment form for the person to check.")
                .inputSchema(Tool.InputSchema.builder()
                        .properties(Tool.InputSchema.Properties.builder()
                                .putAllAdditionalProperties(toJson(props)).build())
                        .build())
                .build();
    }

    private static Map<String, JsonValue> toJson(Map<String, Object> m) {
        Map<String, JsonValue> out = new LinkedHashMap<>();
        m.forEach((k, v) -> out.put(k, JsonValue.from(v)));
        return out;
    }

    MessageCreateParams params(String kind, String img, String mediaType, boolean fallbacks) {
        Base64ImageSource.MediaType mt = switch (mediaType) {
            case "image/png" -> Base64ImageSource.MediaType.IMAGE_PNG;
            case "image/webp" -> Base64ImageSource.MediaType.IMAGE_WEBP;
            default -> Base64ImageSource.MediaType.IMAGE_JPEG;
        };
        MessageCreateParams.Builder b = MessageCreateParams.builder()
                .model(StaffAssistant.MODEL)
                .maxTokens(4000L)
                .systemOfTextBlockParams(List.of(TextBlockParam.builder().text(GUIDE).cacheControl(CacheControlEphemeral.builder().build()).build()))
                .thinking(ThinkingConfigAdaptive.builder().build())
                .outputConfig(OutputConfig.builder().effort(OutputConfig.Effort.LOW).build())
                .addTool(tool());
        if (fallbacks) {
            b.putAdditionalHeader("anthropic-beta", "server-side-fallback-2026-07-01");
            b.putAdditionalBodyProperty("fallbacks", JsonValue.from("default"));
        }
        b.addUserMessageOfContentBlockParams(List.of(
                ContentBlockParam.ofImage(Base64ImageSource.builder().data(img).mediaType(mt).build()),
                ContentBlockParam.ofText("This should be the label of: " + kind + ". Read it and call fill_label.")));
        return b.build();
    }

    public Map<String, Object> read(User user, String assessment, String kind, String image, Gps gps) {
        if (!allowed(user)) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "The label reader is for staff and technicians");
        checkAssessment(assessment);
        if (!enabled()) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "The label reader is turned off just now. Please type the details in.");
        if (!assistant.configured()) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "The label reader is not set up yet: an admin needs to add the super intelligence key");
        String k = kind == null ? "appliance" : kind.trim().toLowerCase(Locale.ROOT);
        if (!KINDS.contains(k)) k = "appliance";
        String raw = image == null ? "" : image.trim();
        String mediaType = "image/jpeg";
        java.util.regex.Matcher mm = java.util.regex.Pattern.compile("^data:(image/[a-z]+);base64,").matcher(raw);
        if (mm.find()) { mediaType = mm.group(1); raw = raw.substring(mm.end()); }
        if (raw.isEmpty()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Take a photo of the label first");
        if (raw.length() > MAX_IMAGE_CHARS) throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE, "That photo is too big. Please take it again.");
        assistant.rateLimit(user);
        byte[] photo;
        try { photo = Base64.getDecoder().decode(raw); } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "That photo could not be read. Please take it again.");
        }
        LabelRead rec = track(user, assessment, k, photo, mediaType, gps);

        Message m;
        try {
            m = assistant.client().messages().create(params(k, raw, mediaType, true));
        } catch (AnthropicServiceException e) {
            if (e.statusCode() == 400 && String.valueOf(e.getMessage()).contains("fallback")) {
                m = assistant.client().messages().create(params(k, raw, mediaType, false));
            } else {
                log.warn("Label reader call failed for {}: HTTP {}", user.getUsername(), e.statusCode());
                finish(rec, "Failed", null, 0);
                throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Could not read the label just now. Please try again or type it in.");
            }
        } catch (ResponseStatusException e) {
            finish(rec, "Failed", null, 0);
            throw e;
        } catch (Exception e) {
            log.warn("Label reader call failed for {}: {}", user.getUsername(), e.getClass().getSimpleName());
            finish(rec, "Failed", null, 0);
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Could not read the label just now. Please try again or type it in.");
        }
        double usd = assistant.meter == null ? 0 : assistant.meter.record(user, "Label reader", m);
        if (StopReason.REFUSAL.equals(m.stopReason().orElse(StopReason.END_TURN))) {
            finish(rec, "Not read", null, usd);
            return Map.of("fields", Map.of(), "note", "Could not read that picture. Please type the details in.");
        }
        Map<?, ?> got = null;
        String text = "";
        for (ContentBlock c : m.content()) {
            if (c.isText()) text += c.asText().text();
            else if (c.isToolUse() && "fill_label".equals(c.asToolUse().name()) && got == null) {
                try { got = c.asToolUse()._input().convert(Map.class); } catch (Exception e) { got = null; }
            }
        }
        Map<String, Object> fields = clean(got);
        String note = fields.containsKey("note") ? String.valueOf(fields.remove("note")) : text.isBlank() ? "" : text.trim();
        if (fields.isEmpty() && note.isEmpty()) note = "Could not read the label. Please take a clearer photo or type it in.";
        finish(rec, fields.isEmpty() ? "Not read" : "Read", fields, usd);
        Map<String, Object> use = assistant.meter == null ? Map.of() : assistant.meter.mine(user);
        long costNgn = assistant.meter == null ? 0 : Math.round(usd * assistant.meter.rate());
        log.info("{} read a {} label for {} at {} ({} fields, ${})", user.getUsername(), k, assessment,
                rec.getLat() == null ? "no GPS" : rec.getLat() + "," + rec.getLng(), fields.size(), Math.round(usd * 10000) / 10000.0);
        return Map.of("fields", fields, "note", note, "costNgn", costNgn, "use", use);
    }

    static final Set<String> NUMBERS = Set.of("watts", "volts", "amps", "kva", "kw", "ah", "kwh", "year");

    /** Only the known fields, numbers as numbers; watts worked out from volts × amps (or kW) when not printed. */
    static Map<String, Object> clean(Map<?, ?> got) {
        Map<String, Object> out = new LinkedHashMap<>();
        if (got == null) return out;
        Set<String> known = new HashSet<>(NUMBERS);
        known.addAll(List.of("item", "make", "model", "serial", "battery_type", "inverter_type", "phase", "fuel", "prepaid", "note"));
        for (Map.Entry<?, ?> e : got.entrySet()) {
            String key = String.valueOf(e.getKey());
            Object v = e.getValue();
            if (!known.contains(key) || v == null) continue;
            if (NUMBERS.contains(key)) {
                try {
                    double d = v instanceof Number n ? n.doubleValue() : Double.parseDouble(String.valueOf(v).replaceAll("[^0-9.]", ""));
                    if (d > 0 && Double.isFinite(d)) out.put(key, d == Math.rint(d) ? (Object) (long) d : (Object) (Math.round(d * 100) / 100.0));
                } catch (NumberFormatException ignored) { }
            } else {
                String s = String.valueOf(v).trim();
                if (!s.isEmpty()) out.put(key, s.length() > 200 ? s.substring(0, 200) : s);
            }
        }
        if (!out.containsKey("watts")) {
            double v = d(out.get("volts")), a = d(out.get("amps")), kw = d(out.get("kw"));
            if (kw > 0) out.put("watts", Math.round(kw * 1000));
            else if (v > 0 && a > 0) out.put("watts", Math.round(v * a));
        }
        if (!out.containsKey("kva") && out.containsKey("kw") && d(out.get("kw")) < 100) {
            // a generator or inverter sized in kW only: kVA at 0.8 power factor
            out.put("kva_from_kw", Math.round(d(out.get("kw")) / 0.8 * 10) / 10.0);
        }
        return out;
    }

    private static double d(Object o) { return o instanceof Number n ? n.doubleValue() : 0; }
}
