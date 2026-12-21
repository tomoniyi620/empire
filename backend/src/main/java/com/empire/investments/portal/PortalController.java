package com.empire.investments.portal;

import com.empire.investments.model.User;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

/** API for the outside portals (solar customers, technicians, suppliers, marketers; Automobile buyers, clients, operators) and password changes. */
@RestController
public class PortalController {

    private final PortalService service;
    private final com.empire.investments.ops.OpsReports reports;

    public PortalController(PortalService service, com.empire.investments.ops.OpsReports reports) {
        this.service = service;
        this.reports = reports;
    }

    // ---------------------------------------------------------------- portal users

    @GetMapping("/api/portal/me")
    public Map<String, Object> me(@AuthenticationPrincipal UserDetails p) {
        return service.me(p.getUsername());
    }

    /** A fleet client's monthly statement (Automobile), once Empire has sent it. ?month=YYYY-MM */
    @GetMapping("/api/portal/statement")
    public Map<String, Object> statement(@RequestParam String month, @AuthenticationPrincipal UserDetails p) {
        return service.autoStatement(service.portalUser(p.getUsername()), month, reports);
    }

    /** A fleet operator's odometer reading for one of their cars. Body: {fleet_car_id, odometer_km} */
    @PostMapping("/api/portal/odometer")
    public Map<String, Object> odometer(@RequestBody Map<String, Object> body, @AuthenticationPrincipal UserDetails p) {
        return service.recordOdometer(service.portalUser(p.getUsername()), String.valueOf(body.get("fleet_car_id")), body.get("odometer_km"));
    }

    /** Save a form as a draft, or send it to Empire with ?submit=true. Body: {id?, type, refKey?, data} */
    @PostMapping("/api/portal/forms")
    public Map<String, Object> save(@RequestBody Map<String, Object> body,
                                    @RequestParam(defaultValue = "false") boolean submit,
                                    @AuthenticationPrincipal UserDetails p) {
        Object id = body.get("id");
        @SuppressWarnings("unchecked")
        Map<String, Object> data = body.get("data") instanceof Map<?, ?> m ? (Map<String, Object>) m : Map.of();
        return service.save(service.formUser(p.getUsername()),
                id == null || String.valueOf(id).isBlank() ? null : Long.valueOf(String.valueOf(id)),
                String.valueOf(body.get("type")),
                body.get("refKey") == null ? null : String.valueOf(body.get("refKey")),
                data, submit);
    }

    /** Operations staff: a work order for the QA/QC checklist. ?wo=WO-0001 */
    @GetMapping("/api/portal/field/qaqc")
    public Map<String, Object> fieldQaqc(@RequestParam String wo, @AuthenticationPrincipal UserDetails p) {
        return service.fieldQaqc(service.user(p.getUsername()), wo);
    }

    /** Technician: change the quantities and notes on their work order's parts list. Body: {lines: [{key, qty, note}]} */
    @PostMapping("/api/portal/work-orders/{wo}/parts")
    public Map<String, Object> woParts(@PathVariable String wo, @RequestBody Map<String, Object> body, @AuthenticationPrincipal UserDetails p) {
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> lines = body.get("lines") instanceof List<?> l ? (List<Map<String, Object>>) l : List.of();
        return service.saveWoParts(service.portalUser(p.getUsername()), wo, lines);
    }

    /** Sales and Operations staff: a site assessment to fill in on site. ?id=SA-0001 */
    @GetMapping("/api/portal/field/assessment")
    public Map<String, Object> fieldAssessment(@RequestParam String id, @AuthenticationPrincipal UserDetails p) {
        return service.fieldAssessment(service.user(p.getUsername()), id);
    }

    @GetMapping("/api/portal/documents")
    public List<Map<String, Object>> myDocs(@AuthenticationPrincipal UserDetails p) {
        return service.myDocs(service.formUser(p.getUsername()));
    }

    @PostMapping(value = "/api/portal/documents", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Map<String, Object> upload(@RequestParam("file") MultipartFile file,
                                      @RequestParam("docType") String docType,
                                      @RequestParam(value = "submissionId", required = false) Long submissionId,
                                      @AuthenticationPrincipal UserDetails p) throws IOException {
        return service.upload(service.formUser(p.getUsername()), docType, submissionId, file);
    }

    @DeleteMapping("/api/portal/documents/{id}")
    public ResponseEntity<Void> deleteDoc(@PathVariable Long id, @AuthenticationPrincipal UserDetails p) {
        User me = service.user(p.getUsername());
        service.deleteMyDoc(me.getRole() == User.Role.SUPER_ADMIN ? me : service.formUser(p.getUsername()), id);
        return ResponseEntity.noContent().build();
    }

    /** Opens a document for its owner or for the staff department allowed to see it. */
    @GetMapping("/api/portal/documents/{id}/file")
    public ResponseEntity<byte[]> file(@PathVariable Long id, @AuthenticationPrincipal UserDetails p) throws IOException {
        User viewer = service.user(p.getUsername());
        PortalDocument d = service.docFor(viewer, id);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.inline().filename(d.getFileName(), StandardCharsets.UTF_8).build().toString())
                .header(HttpHeaders.CACHE_CONTROL, "private, no-store")
                .header("X-Content-Type-Options", "nosniff")
                .contentType(MediaType.parseMediaType(d.getContentType()))
                .body(service.bytes(d));
    }

    /** Any signed-in user (staff or portal) can change their own password. */
    @PostMapping("/api/account/password")
    public ResponseEntity<Void> changePassword(@RequestBody Map<String, String> body, @AuthenticationPrincipal UserDetails p) {
        service.changePassword(service.user(p.getUsername()), body.get("current"), body.get("next"));
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/api/portal/messages")
    public List<Map<String, Object>> myMessages(@AuthenticationPrincipal UserDetails p) {
        return service.myMessages(service.portalUser(p.getUsername()));
    }

    /** Body: {body, documentId?} — upload a photo first with docType MESSAGE_PHOTO. */
    @PostMapping("/api/portal/messages")
    public Map<String, Object> send(@RequestBody Map<String, Object> body, @AuthenticationPrincipal UserDetails p) {
        Object doc = body.get("documentId");
        return service.sendMine(service.portalUser(p.getUsername()), body.get("body") == null ? "" : String.valueOf(body.get("body")),
                doc == null || String.valueOf(doc).isBlank() ? null : Long.valueOf(String.valueOf(doc)));
    }

    // ---------------------------------------------------------------- staff side

    @GetMapping("/api/portal-admin/messages")
    public List<Map<String, Object>> threads(@AuthenticationPrincipal UserDetails p) {
        return service.threads(service.user(p.getUsername()));
    }

    @GetMapping("/api/portal-admin/messages/unread")
    public Map<String, Object> unread(@AuthenticationPrincipal UserDetails p) {
        return service.unreadForStaff(service.user(p.getUsername()));
    }

    @GetMapping("/api/portal-admin/messages/{username}")
    public Map<String, Object> thread(@PathVariable String username, @AuthenticationPrincipal UserDetails p) {
        return service.thread(service.user(p.getUsername()), username);
    }

    @PostMapping("/api/portal-admin/messages/{username}")
    public Map<String, Object> reply(@PathVariable String username, @RequestBody Map<String, String> body,
                                     @AuthenticationPrincipal UserDetails p) {
        return service.reply(service.user(p.getUsername()), username, body.get("body"));
    }

    @GetMapping("/api/portal-admin/inbox")
    public List<Map<String, Object>> inbox(@RequestParam(required = false) String status, @AuthenticationPrincipal UserDetails p) {
        return service.inbox(service.user(p.getUsername()), status);
    }

    @GetMapping("/api/portal-admin/forms/{id}")
    public Map<String, Object> review(@PathVariable Long id, @AuthenticationPrincipal UserDetails p) {
        return service.reviewView(service.user(p.getUsername()), id);
    }

    @DeleteMapping("/api/portal-admin/forms/{id}")
    public ResponseEntity<Void> deleteForm(@PathVariable Long id, @AuthenticationPrincipal UserDetails p) {
        service.deleteSubmission(service.user(p.getUsername()), id);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/api/portal-admin/forms/{id}/approve")
    public Map<String, Object> approve(@PathVariable Long id, @RequestBody(required = false) Map<String, String> body,
                                       @AuthenticationPrincipal UserDetails p) {
        return service.approve(service.user(p.getUsername()), id, body == null ? null : body.get("note"));
    }

    @PostMapping("/api/portal-admin/forms/{id}/reject")
    public Map<String, Object> reject(@PathVariable Long id, @RequestBody Map<String, String> body,
                                      @AuthenticationPrincipal UserDetails p) {
        return service.reject(service.user(p.getUsername()), id, body.get("note"));
    }

    @GetMapping("/api/portal-admin/accounts")
    public Map<String, Object> accounts(@AuthenticationPrincipal UserDetails p) {
        return service.accounts(service.user(p.getUsername()));
    }

    @PostMapping("/api/portal-admin/accounts")
    public Map<String, Object> create(@RequestBody Map<String, String> body, @AuthenticationPrincipal UserDetails p) {
        return service.createAccount(service.user(p.getUsername()), body.get("role"), body.get("partyName"));
    }

    /** Body: {role, add} — give an existing login another portal role, or take one away. */
    @PostMapping("/api/portal-admin/accounts/{id}/roles")
    public Map<String, Object> setRole(@PathVariable Long id, @RequestBody Map<String, Object> body, @AuthenticationPrincipal UserDetails p) {
        return service.setRole(service.user(p.getUsername()), id, String.valueOf(body.get("role")),
                body.get("add") == null || Boolean.parseBoolean(String.valueOf(body.get("add"))),
                body.get("partyName") == null ? null : String.valueOf(body.get("partyName")));
    }

    @PostMapping("/api/portal-admin/accounts/{id}/combine")
    public Map<String, Object> combine(@PathVariable Long id, @RequestBody Map<String, Object> body, @AuthenticationPrincipal UserDetails p) {
        Object other = body.get("otherId");
        Long otherId;
        try { otherId = other == null ? null : Long.valueOf(String.valueOf(other)); } catch (NumberFormatException e) { otherId = null; }
        return service.combine(service.user(p.getUsername()), id, otherId, Boolean.parseBoolean(String.valueOf(body.get("samePerson"))));
    }

    /** Super admin: a finished site assessment back to a draft for correcting. Body: {reason} */
    @PostMapping("/api/portal-admin/assessments/{id}/reopen")
    public Map<String, Object> reopenAssessment(@PathVariable String id, @RequestBody Map<String, Object> body, @AuthenticationPrincipal UserDetails p) {
        return service.reopenAssessment(service.user(p.getUsername()), id, body.get("reason") == null ? null : String.valueOf(body.get("reason")));
    }

    /** Super admin. Body: {role} — that role leaves this login and gets its own login again. */
    @PostMapping("/api/portal-admin/accounts/{id}/separate")
    public Map<String, Object> separate(@PathVariable Long id, @RequestBody Map<String, Object> body, @AuthenticationPrincipal UserDetails p) {
        return service.separate(service.user(p.getUsername()), id, String.valueOf(body.get("role")),
                body.get("name") == null ? null : String.valueOf(body.get("name")));
    }

    @PostMapping("/api/portal-admin/accounts/{id}/reset")
    public Map<String, Object> reset(@PathVariable Long id, @AuthenticationPrincipal UserDetails p) {
        return service.resetPassword(service.user(p.getUsername()), id);
    }

    @PostMapping("/api/portal-admin/accounts/{id}/app-link")
    public Map<String, Object> appLink(@PathVariable Long id, @AuthenticationPrincipal UserDetails p) {
        return service.appLink(service.user(p.getUsername()), id);
    }

    @PostMapping("/api/portal-admin/accounts/{id}/active")
    public Map<String, Object> active(@PathVariable Long id, @RequestBody Map<String, Boolean> body, @AuthenticationPrincipal UserDetails p) {
        return service.setActive(service.user(p.getUsername()), id, Boolean.TRUE.equals(body.get("active")));
    }
}
