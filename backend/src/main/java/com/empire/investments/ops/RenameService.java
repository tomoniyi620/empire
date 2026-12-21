package com.empire.investments.ops;

import com.empire.investments.audit.Audit;
import com.empire.investments.model.User;
import com.empire.investments.paydocs.PaymentDoc;
import com.empire.investments.paydocs.PaymentDocRepository;
import com.empire.investments.portal.PortalDocument;
import com.empire.investments.portal.PortalDocumentRepository;
import com.empire.investments.portal.PortalMessage;
import com.empire.investments.portal.PortalMessageRepository;
import com.empire.investments.portal.PortalSubmission;
import com.empire.investments.portal.PortalSubmissionRepository;
import com.empire.investments.repository.UserRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.*;

/**
 * Admins: rename a person (customer, marketer, technician, supplier, Automobile client ...) everywhere at once. Names
 * link the records (a sale's customer, a work order's technician, a portal login's party), so a name is changed in
 * every tab of every business, on the portal logins and their per-role names, and on portal forms, messages,
 * documents and payment documents. First a preview of every place; nothing changes until the admin applies it.
 */
@Service
public class RenameService {

    private final OpsService ops;
    private final OpsAccess access;
    private final OpsSchema schema;
    private final UserRepository users;
    private final PortalSubmissionRepository submissions;
    private final PortalMessageRepository messages;
    private final PortalDocumentRepository documents;
    private final PaymentDocRepository paymentDocs;

    public RenameService(OpsService ops, OpsAccess access, OpsSchema schema, UserRepository users, PortalSubmissionRepository submissions,
                         PortalMessageRepository messages, PortalDocumentRepository documents, PaymentDocRepository paymentDocs) {
        this.ops = ops;
        this.access = access;
        this.schema = schema;
        this.users = users;
        this.submissions = submissions;
        this.messages = messages;
        this.documents = documents;
        this.paymentDocs = paymentDocs;
    }

    private static boolean same(String a, String b) { return a != null && a.trim().equalsIgnoreCase(b.trim()); }

    @Transactional
    public Map<String, Object> rename(User u, String from, String to, boolean apply) {
        if (!access.isAdmin(u)) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only an admin can rename a person everywhere");
        String f = from == null ? "" : from.trim(), t = to == null ? "" : to.trim().replaceAll("\\s+", " ");
        if (f.isEmpty() || t.isEmpty()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Give the current name and the new name");
        if (f.equals(t)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The new name is the same as the current one");
        if (t.length() > 150) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The new name is too long");

        // a change of capitals only ("omotoye omoniyi" -> "Omotoye Omoniyi") is not a merge
        int already = same(f, t) ? 0 : ops.cellsNamed(t);
        List<Map<String, Object>> cells = ops.renameCells(f, t, apply, u.getUsername());
        Map<String, Integer> bySheet = new LinkedHashMap<>();
        for (Map<String, Object> c : cells) {
            String sheet = String.valueOf(c.get("sheet"));
            String title = schema.sheet(sheet).path("title").asText(sheet);
            c.put("title", title);
            c.put("label", label(sheet, String.valueOf(c.get("column"))));
            bySheet.merge(title, 1, Integer::sum);
        }

        List<String> logins = new ArrayList<>();
        for (User x : users.findAll()) {
            boolean has = same(x.getPartyName(), f) || x.rolePartyNameMap().values().stream().anyMatch(n -> same(n, f))
                    || Arrays.stream(User.Role.values()).anyMatch(r -> x.extraNamesFor(r).stream().anyMatch(n -> same(n, f)));
            if (!has) continue;
            logins.add(x.getUsername());
            if (apply && x.renameParty(f, t)) users.save(x);
        }
        int forms = 0, msgs = 0, docs = 0, pay = 0;
        for (PortalSubmission s : submissions.findAll())
            if (same(s.getPartyName(), f)) { forms++; if (apply) { s.setPartyName(t); submissions.save(s); } }
        for (PortalMessage m : messages.findAll())
            if (same(m.getPartyName(), f)) { msgs++; if (apply) { m.setPartyName(t); messages.save(m); } }
        for (PortalDocument d : documents.findAll())
            if (same(d.getPartyName(), f)) { docs++; if (apply) { d.setPartyName(t); documents.save(d); } }
        for (PaymentDoc d : paymentDocs.findAll())
            if (same(d.getParty(), f)) { pay++; if (apply) { d.setParty(t); paymentDocs.save(d); } }

        if (apply)
            Audit.note("Renamed a person everywhere", f + " → " + t, cells.size() + " records (" + bySheet + "), logins " + logins
                    + ", " + forms + " portal forms, " + msgs + " messages, " + docs + " documents, " + pay + " payment documents");

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("from", f);
        out.put("to", t);
        out.put("applied", apply);
        out.put("records", cells);
        out.put("bySheet", bySheet);
        out.put("logins", logins);
        out.put("portalForms", forms);
        out.put("messages", msgs);
        out.put("documents", docs);
        out.put("paymentDocs", pay);
        out.put("newNameAlreadyUsed", already);
        return out;
    }

    private String label(String sheet, String key) {
        for (var c : schema.sheet(sheet).path("columns"))
            if (key.equals(c.path("key").asText())) return c.path("label").asText(key);
        return key;
    }
}
