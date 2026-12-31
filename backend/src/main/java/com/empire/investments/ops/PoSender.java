package com.empire.investments.ops;

import com.empire.investments.audit.Audit;
import com.empire.investments.docview.DocViewService;
import com.empire.investments.mail.EmailService;
import com.empire.investments.model.User;
import com.empire.investments.notify.Notifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Sends a purchase order to its supplier when it is sent (Order state set to Sent, or staff press "Email to the
 * supplier" on the print page): the PO as a PDF, emailed from support@ to the email on the supplier's record, filed in
 * the supplier's portal, and the supplier's portal login told. The PO's "Emailed to supplier" column says when and to
 * whom, or why it was not emailed. A test order (a test account's) only ever goes to a test supplier.
 */
@Service
public class PoSender {

    private static final Logger log = LoggerFactory.getLogger(PoSender.class);
    private static final ZoneId LAGOS = ZoneId.of("Africa/Lagos");
    private static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm", Locale.ENGLISH);
    static final String SHEET = "Purchase_Orders", COLUMN = "emailed_to_supplier";

    private final OpsService service;
    private final EmailService email;
    private final Notifier notifier;
    private final DocViewService docs;
    private final TransactionTemplate fresh;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "po-sender");
        t.setDaemon(true);
        return t;
    });

    public PoSender(@Lazy OpsService service, EmailService email, Notifier notifier, @Lazy DocViewService docs, PlatformTransactionManager tm) {
        this.service = service;
        this.email = email;
        this.notifier = notifier;
        this.docs = docs;
        this.fresh = new TransactionTemplate(tm);
        this.fresh.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    /** The result of sending: whether the email went, and what the PO now says. */
    public record Result(boolean emailed, String message) { }

    /** After the save that set the order to Sent is committed, sends it in the background; whoever sent it is told how it went. */
    public void sendAfterCommit(String key, String by) {
        Runnable go = () -> worker.submit(() -> {
            try {
                Result r = send(key, by, null, false);
                notifier.send(Set.of(by), null, (r.emailed() ? "Emailed " : "Not emailed: ") + key,
                        r.message(), "/staff/sheet/?s=" + SHEET + "&k=" + key);
            } catch (Exception e) {
                log.warn("Purchase order {} not sent: {}", key, e.toString());
            }
        });
        if (TransactionSynchronizationManager.isSynchronizationActive())
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override public void afterCommit() { go.run(); }
            });
        else go.run();
    }

    /**
     * Sends the purchase order now. pdf: the copy made on the print page, or null to make it here. markSent: a draft
     * becomes Sent (the print page's button).
     */
    public Result send(String id, String by, byte[] pdf, boolean markSent) {
        return send(id, by, pdf, markSent, false);
    }

    /** Orders changed since they were sent (PO number -> who changed it and when): resent once left alone a while. */
    private final Map<String, Object[]> changed = new java.util.concurrent.ConcurrentHashMap<>();
    static final long QUIET_MS = 5 * 60 * 1000L;
    /** What the supplier is sent again for: the order's own details and its lines (not receiving, payments or delivery). */
    static final List<String> PO_FIELDS = List.of("po_date", "expected_delivery", "quote_no", "deliver_to", "delivery_address_typed", "delivery_state", "notes");
    static final List<String> LINE_FIELDS = List.of("po_no", "item_code", "size", "brand_model_ordered", "qty_ordered", "unit_cost_override",
            "supplier_charges_vat", "vat_override", "notes");
    /** The states in which the supplier has the order: a change there is sent to them again. */
    static final Set<String> WITH_SUPPLIER = Set.of("sent", "confirmed", "backlogged");

    /** Whether a save changed what the supplier was sent. */
    static boolean changes(List<String> fields, Map<String, Object> before, Map<String, Object> now) {
        if (before.isEmpty()) return true;
        for (String f : fields) if (!PurchaseOrderPdf.s(before, f).equals(PurchaseOrderPdf.s(now, f))) return true;
        return false;
    }

    /** A sent order (or one of its lines) was changed: the supplier gets the updated order once it is left alone for 5 minutes. */
    public void changed(String poNo, String by) {
        if (poNo == null || poNo.isBlank()) return;
        changed.put(poNo.trim(), new Object[]{by, System.currentTimeMillis()});
    }

    @org.springframework.scheduling.annotation.Scheduled(fixedDelay = 60_000, initialDelay = 60_000)
    public void sendChanged() {
        long now = System.currentTimeMillis();
        for (Map.Entry<String, Object[]> e : new ArrayList<>(changed.entrySet())) {
            if (now - (long) e.getValue()[1] < QUIET_MS || !changed.remove(e.getKey(), e.getValue())) continue;
            String poNo = e.getKey(), by = String.valueOf(e.getValue()[0]);
            worker.submit(() -> {
                try {
                    Map<String, Object> po = service.computedAll().getOrDefault(SHEET, List.of()).stream()
                            .filter(r -> poNo.equalsIgnoreCase(PurchaseOrderPdf.s(r, "po_no")) || poNo.equals(r.get("_key"))).findFirst().orElse(null);
                    if (po == null || !WITH_SUPPLIER.contains(PurchaseOrderPdf.s(po, "order_state").toLowerCase(Locale.ROOT))) return;
                    String key = String.valueOf(po.get("_key"));
                    Result r = fresh.execute(s -> send(key, by, null, false, true));
                    if (r != null) notifier.send(Set.of(by), null, (r.emailed() ? "Updated order emailed: " : "Updated order not emailed: ") + poNo,
                            r.message(), "/staff/sheet/?s=" + SHEET + "&k=" + key);
                } catch (Exception x) {
                    log.warn("Updated purchase order {} not sent: {}", poNo, x.toString());
                }
            });
        }
    }

    /**
     * Tells a supplier something (portal notice, and email when their record has an address), after the save is
     * committed, in the background. A test record (testRecord) only ever reaches a test supplier.
     */
    public void tellSupplier(String supplier, boolean testRecord, String title, String body, String subject, String by) {
        if (supplier == null || supplier.isBlank()) return;
        Runnable go = () -> worker.submit(() -> {
            try {
                if (testRecord && !service.testRow("Suppliers", "supplier_name", supplier)) return;
                Map<String, Object> sup = service.computedAll().getOrDefault("Suppliers", List.of()).stream()
                        .filter(r -> supplier.equalsIgnoreCase(PurchaseOrderPdf.s(r, "supplier_name"))).findFirst().orElse(null);
                if (sup == null) return;
                notifier.send(notifier.portalOf(User.Role.SUPPLIER, supplier), null, title, body, "/portal/?as=SUPPLIER");
                String to = PurchaseOrderPdf.s(sup, "email");
                if (!EmailService.validAddress(to)) return;
                String contact = PurchaseOrderPdf.s(sup, "contact_person");
                String phone = service.settings().path("phone").asText("09066059936");
                String err = email.send(EmailService.Topic.SUPPORT, to, subject, "Good day" + (contact.isEmpty() ? "" : " " + contact) + ",\n\n" + body
                        + "\n\nQuestions? Call " + phone + ".\n\nThank you,\nEmpire International Limited\n" + MarketingDocs.MOTTO, List.of());
                if (err != null) log.info("Email to supplier {} not sent: {}", supplier, err);
            } catch (Exception e) {
                log.warn("Notice to supplier {} failed: {}", supplier, e.toString());
            }
        });
        if (TransactionSynchronizationManager.isSynchronizationActive())
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override public void afterCommit() { go.run(); }
            });
        else go.run();
    }

    /** A sent order was cancelled: the supplier is told not to supply it. */
    public void cancelled(String poNo, String supplier, String by) {
        tellSupplier(supplier, service.testRow(SHEET, "po_no", poNo), "Purchase order " + poNo + " cancelled",
                "Empire International Limited has cancelled purchase order " + poNo + ". Please do not supply or deliver it."
                        + " If you have already dispatched anything, please call us.", "Purchase order " + poNo + " cancelled", by);
    }

    /** updated: the order was changed after it was sent (the supplier is told it replaces the copy sent before). */
    public Result send(String id, String by, byte[] pdf, boolean markSent, boolean updated) {
        Map<String, List<Map<String, Object>>> d = service.computedAll();
        Map<String, Object> po = d.getOrDefault(SHEET, List.of()).stream()
                .filter(r -> id.equals(r.get("_key")) || id.equalsIgnoreCase(PurchaseOrderPdf.s(r, "po_no"))).findFirst().orElse(null);
        if (po == null) return new Result(false, id + " not found");
        String key = String.valueOf(po.get("_key"));
        String poNo = PurchaseOrderPdf.s(po, "po_no").isEmpty() ? key : PurchaseOrderPdf.s(po, "po_no");
        String supplier = PurchaseOrderPdf.s(po, "supplier");
        Map<String, Object> sup = d.getOrDefault("Suppliers", List.of()).stream()
                .filter(r -> supplier.equalsIgnoreCase(PurchaseOrderPdf.s(r, "supplier_name"))).findFirst().orElse(null);

        String why = null;
        if (supplier.isEmpty() || sup == null) why = "no supplier on the order";
        else if (service.testRow(SHEET, "po_no", poNo) && !service.testRow("Suppliers", "supplier_name", supplier))
            why = "a test order is only sent to a test supplier";
        if (why != null) return record(key, poNo, by, false, "Not emailed: " + why, markSent);

        List<Map<String, Object>> lines = d.getOrDefault("PO_Lines", List.of()).stream()
                .filter(l -> poNo.equalsIgnoreCase(PurchaseOrderPdf.s(l, "po_no"))).toList();
        if (pdf == null) {
            String creator = PurchaseOrderPdf.s(po, "_createdBy");
            String signer = name(creator.isEmpty() ? by : creator);
            pdf = PurchaseOrderPdf.make(po, sup, lines, service.settings(), signer);
        }
        String file = "Purchase-order-" + poNo + ".pdf";
        try {
            docs.keepMade(by, "po", key, "Purchase order", file, pdf);
        } catch (Exception e) {
            log.warn("Purchase order {}: could not file it for the supplier's portal: {}", poNo, e.toString());
        }
        // the supplier's portal login sees it there and is told, even when it is the login that sent it (a super admin
        // who also opens the test supplier's portal)
        Set<String> portal = notifier.portalOf(User.Role.SUPPLIER, supplier);
        String inPortal = portal.isEmpty() ? "; no portal login is linked to " + supplier + ", so no portal notice"
                : "; portal notice to " + String.join(", ", portal);
        if (updated)
            notifier.send(portal, null, "Purchase order " + poNo + " updated",
                    "Empire International Limited changed purchase order " + poNo + ". Open your portal to see the updated order (it replaces the one sent before) and confirm.", "/portal/?as=SUPPLIER");
        else
            notifier.send(portal, null, "New purchase order " + poNo,
                    "Empire International Limited sent you purchase order " + poNo + ". Open your portal to see it and confirm.", "/portal/?as=SUPPLIER");

        String to = PurchaseOrderPdf.s(sup, "email");
        if (!EmailService.validAddress(to))
            return record(key, poNo, by, false, "Not emailed: " + supplier + " has no email address in Suppliers"
                    + (to.isEmpty() ? "" : " (\"" + to + "\" is not one)") + inPortal, markSent);
        String contact = PurchaseOrderPdf.s(sup, "contact_person");
        String expected = PurchaseOrderPdf.date(PurchaseOrderPdf.s(po, "expected_delivery"));
        String phone = service.settings().path("phone").asText("09066059936");
        String text = "Good day" + (contact.isEmpty() ? "" : " " + contact) + ",\n\n"
                + "Please find attached " + (updated ? "the updated purchase order " : "purchase order ") + poNo + " from Empire International Limited"
                + (PurchaseOrderPdf.money(po.get("total_incl_vat")).isEmpty() ? "" : ", total " + PurchaseOrderPdf.money(po.get("total_incl_vat")) + " including VAT") + ".\n"
                + (expected.isEmpty() ? "" : "Expected delivery: " + expected + ".\n")
                + (updated ? "This updated order replaces the copy we sent you before.\n" : "")
                + "\nPlease confirm the order by replying to this email, or call " + phone + ".\n\n"
                + "Thank you,\nEmpire International Limited\n" + MarketingDocs.MOTTO;
        String err = email.send(EmailService.Topic.SUPPORT, to, (updated ? "Updated purchase order " : "Purchase order ") + poNo + " from Empire International Limited", text,
                List.of(new EmailService.Attachment(file, pdf, "application/pdf")));
        if (err != null) return record(key, poNo, by, false, "Not emailed to " + to + ": " + err + inPortal, markSent);
        return record(key, poNo, by, true, (updated ? "Updated order emailed to " : "Emailed to ") + to + " on " + LocalDateTime.now(LAGOS).format(WHEN) + " by " + name(by) + inPortal, markSent);
    }

    private Result record(String key, String poNo, String by, boolean ok, String msg, boolean markSent) {
        Map<String, Object> note = new LinkedHashMap<>();
        note.put(COLUMN, msg.length() > 250 ? msg.substring(0, 250) : msg);
        Map<String, Object> v = new LinkedHashMap<>();
        if (markSent) {
            Map<String, Object> po = service.computedAll().getOrDefault(SHEET, List.of()).stream().filter(r -> key.equals(r.get("_key"))).findFirst().orElse(Map.of());
            String st = PurchaseOrderPdf.s(po, "order_state");
            if (st.isEmpty() || "Draft".equalsIgnoreCase(st)) v.put("order_state", "Sent");
        }
        try {
            // the note is kept by the app (not a typed column); the order state is a typed one
            Runnable save = () -> {
                service.systemSet(SHEET, key, note, by);
                if (!v.isEmpty()) service.systemUpdate(SHEET, key, v, by);
            };
            if (TransactionSynchronizationManager.isActualTransactionActive()) save.run();
            else fresh.executeWithoutResult(s -> save.run());
        } catch (Exception e) {
            log.warn("Purchase order {}: could not note the email: {}", poNo, e.toString());
        }
        Audit.note(ok ? "Emailed a purchase order" : "Purchase order not emailed", SHEET + " " + key, msg);
        log.info("Purchase order {}: {}", poNo, msg);
        return new Result(ok, msg);
    }

    private String name(String username) {
        try {
            User u = service.user(username);
            return u.getFullName() == null || u.getFullName().isBlank() ? username : u.getFullName();
        } catch (Exception e) {
            return username;
        }
    }
}
