package com.empire.investments.ops;

import com.empire.investments.mail.EmailService;
import com.empire.investments.model.User;
import com.empire.investments.notify.Notifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Lazy;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;

import static com.empire.investments.ops.OpsCalculator.*;

/**
 * The customer hears about their invoices and receipts (owner, 2026-12-31): a new invoice and a confirmed payment
 * each send a portal notice (and phone alert), and an email when the customer has an email address. Each invoice and
 * each payment is told once only (kept in customer_notices), and only for recent ones, so older records are never sent.
 */
@Component
public class CustomerNotices {

    private static final Logger log = LoggerFactory.getLogger(CustomerNotices.class);
    private static final ZoneId LAGOS = ZoneId.of("Africa/Lagos");
    private static final String SITE = "www.empireinvestmentsintl.com";

    private final OpsService service;
    private final Notifier notifier;
    private final EmailService email;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate fresh;
    private volatile boolean ready;

    public CustomerNotices(@Lazy OpsService service, Notifier notifier, @Lazy EmailService email, JdbcTemplate jdbc, PlatformTransactionManager tm) {
        this.service = service;
        this.notifier = notifier;
        this.email = email;
        this.jdbc = jdbc;
        this.fresh = new TransactionTemplate(tm);
        this.fresh.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    /** Invoices saved lately, and when: told once nobody has changed them (or their lines) for a while. */
    private final Map<String, Long> pending = new java.util.concurrent.ConcurrentHashMap<>();
    static final long QUIET_MS = 10 * 60 * 1000L;

    /**
     * An invoice (or one of its lines) was saved: the customer is told once it has been left alone for 10 minutes, so
     * an invoice built line by line is sent with its full total.
     */
    public void invoiceSaved(String invoiceNo) {
        if (invoiceNo == null || invoiceNo.isBlank()) return;
        pending.put(invoiceNo.trim(), System.currentTimeMillis());
    }

    @Scheduled(fixedDelay = 60_000, initialDelay = 60_000)
    public void sendQuietInvoices() {
        long now = System.currentTimeMillis();
        for (Map.Entry<String, Long> e : new ArrayList<>(pending.entrySet())) {
            if (now - e.getValue() < QUIET_MS) continue;
            if (!pending.remove(e.getKey(), e.getValue())) continue;  // changed again meanwhile: wait more
            String k = e.getKey();
            try { fresh.executeWithoutResult(s -> { if (k.startsWith("A|")) autoInvoice(k.substring(2)); else invoice(k); }); }
            catch (Exception x) { log.warn("Customer invoice notice: {}", x.toString()); }
        }
    }

    /** A payment was saved: once committed, tell the customer when it has just been confirmed. */
    public void paymentSaved(String key, Map<String, Object> before, Map<String, Object> now) {
        boolean confirmed = "Confirmed".equalsIgnoreCase(str(now, "payment_status")) && !voided(now);
        boolean was = "Confirmed".equalsIgnoreCase(str(before, "payment_status")) && !voided(before);
        if (!confirmed || was || num(now, "amount") <= 0) return;
        afterCommit(() -> payment(key));
    }

    // ------------------------------------------------------------------ Automobile (owner, 2026-12-31)

    /**
     * Automobile: the buyer, fleet operator or car owner hears in their portal about their invoice (10 minutes after
     * its last change), a payment received from them, a payment Empire made to them, and their monthly statement.
     * Portal notices only: the solar mailboxes do not send for the Automobile business.
     */
    public void autoSaved(String sheet, String key, Map<String, Object> now) {
        switch (sheet) {
            case "Auto_Invoices" -> {
                String no = str(now, "invoice_no").isEmpty() ? key : str(now, "invoice_no");
                pending.put("A|" + no, System.currentTimeMillis());
            }
            case "Auto_Buyer_Payments", "Auto_Vendor_Payments", "Auto_Client_Payments", "Auto_Client_Statements" -> afterCommit(() -> autoRecord(sheet, key));
            default -> { }
        }
    }

    void autoInvoice(String invoiceNo) {
        Map<String, List<Map<String, Object>>> d = service.computedAll();
        Map<String, Object> inv = d.getOrDefault("Auto_Invoices", List.of()).stream()
                .filter(r -> invoiceNo.equalsIgnoreCase(str(r, "invoice_no")) || invoiceNo.equals(r.get("_key"))).findFirst().orElse(null);
        if (inv == null || num(inv, "amount") <= 0 || !recent(str(inv, "invoice_date"))) return;
        String to = str(inv, "bill_to"), no = str(inv, "invoice_no");
        if (to.isEmpty() || told("auto-invoice", no)) return;
        String type = str(inv, "type");
        List<User.Role> roles = "Car Sale".equalsIgnoreCase(type) ? List.of(User.Role.AUTO_CUSTOMER)
                : "Fleet Monthly".equalsIgnoreCase(type) ? List.of(User.Role.AUTO_VENDOR)
                : List.of(User.Role.AUTO_CUSTOMER, User.Role.AUTO_VENDOR, User.Role.AUTO_CLIENT);
        Set<String> logins = new LinkedHashSet<>();
        for (User.Role r : roles) logins.addAll(notifier.portalOf(r, to));
        String due = str(inv, "due_date");
        notifier.send(logins, null, "Your invoice " + no + " is ready",
                String.format(Locale.ROOT, "Invoice %s for ₦%,.0f is ready%s. Open Documents in your portal to view, download or print it.",
                        no, num(inv, "amount"), due.isEmpty() ? "" : ", due " + due), "/portal/documents/");
        mark("auto-invoice", no);
    }

    void autoRecord(String sheet, String key) {
        Map<String, List<Map<String, Object>>> d = service.computedAll();
        Map<String, Object> r = d.getOrDefault(sheet, List.of()).stream().filter(x -> key.equals(x.get("_key"))).findFirst().orElse(null);
        if (r == null) return;
        // kept short: customer_notices.kind holds 20 characters
        String kind = switch (sheet) {
            case "Auto_Buyer_Payments" -> "a-buyer-pay";
            case "Auto_Vendor_Payments" -> "a-vendor-pay";
            case "Auto_Client_Payments" -> "a-client-pay";
            default -> "a-statement";
        };
        switch (sheet) {
            case "Auto_Buyer_Payments" -> {
                double amt = num(r, "amount_received");
                String buyer = str(r, "buyer_name");
                if (amt <= 0 || buyer.isEmpty() || !recent(str(r, "payment_date")) || told(kind, key)) return;
                notifier.send(notifier.portalOf(User.Role.AUTO_CUSTOMER, buyer), null, String.format(Locale.ROOT, "Payment received: ₦%,.0f", amt),
                        String.format(Locale.ROOT, "We received your payment of ₦%,.0f%s. Thank you.%s Your receipt is in Documents in your portal.", amt,
                                str(r, "car_id").isEmpty() ? "" : " for " + str(r, "car_id"),
                                num(r, "balance_after_this") >= 1 ? String.format(Locale.ROOT, " Balance still to pay: ₦%,.0f.", num(r, "balance_after_this")) : ""),
                        "/portal/documents/");
            }
            case "Auto_Vendor_Payments" -> {
                double amt = num(r, "amount_received");
                String vendor = str(r, "vendor_operator");
                if (amt <= 0 || vendor.isEmpty() || !recent(str(r, "date_received")) || told(kind, key)) return;
                notifier.send(notifier.portalOf(User.Role.AUTO_VENDOR, vendor), null, String.format(Locale.ROOT, "Payment received: ₦%,.0f", amt),
                        String.format(Locale.ROOT, "We received your payment of ₦%,.0f for %s%s. Thank you.", amt, str(r, "fleet_car_id"),
                                str(r, "for_month").isEmpty() ? "" : " (" + str(r, "for_month") + ")"), "/portal/");
            }
            case "Auto_Client_Payments" -> {
                double amt = num(r, "amount_paid_to_client");
                String client = str(r, "client_owner");
                if (amt <= 0 || client.isEmpty() || !recent(str(r, "date_paid")) || told(kind, key)) return;
                notifier.send(notifier.portalOf(User.Role.AUTO_CLIENT, client), null, String.format(Locale.ROOT, "Empire paid you ₦%,.0f", amt),
                        String.format(Locale.ROOT, "Empire paid you ₦%,.0f for %s%s%s. The details are in your portal.", amt, str(r, "fleet_car_id"),
                                str(r, "for_month").isEmpty() ? "" : " (" + str(r, "for_month") + ")",
                                num(r, "deductions") >= 1 ? String.format(Locale.ROOT, ", after deductions of ₦%,.0f", num(r, "deductions")) : ""), "/portal/");
            }
            case "Auto_Client_Statements" -> {
                String client = str(r, "client");
                if (!"Yes".equalsIgnoreCase(str(r, "sent")) || client.isEmpty() || told(kind, key)) return;
                String month = str(r, "month");
                notifier.send(notifier.portalOf(User.Role.AUTO_CLIENT, client), null, "Your statement" + (month.length() >= 7 ? " for " + month.substring(0, 7) : "") + " is ready",
                        "Your monthly statement" + (str(r, "statement_no").isEmpty() ? "" : " " + str(r, "statement_no")) + " is in your portal.", "/portal/");
            }
            default -> { return; }
        }
        mark(kind, key);
    }

    private void afterCommit(Runnable r) {
        Runnable go = () -> {
            try { fresh.executeWithoutResult(s -> r.run()); } catch (Exception e) { log.warn("Customer notice: {}", e.toString()); }
        };
        if (TransactionSynchronizationManager.isSynchronizationActive())
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override public void afterCommit() { go.run(); }
            });
        else go.run();
    }

    void invoice(String invoiceNo) {
        Map<String, List<Map<String, Object>>> d = service.computedAll();
        Map<String, Object> inv = d.getOrDefault("Invoices", List.of()).stream()
                .filter(r -> invoiceNo.equalsIgnoreCase(str(r, "invoice_no"))).findFirst().orElse(null);
        if (inv == null || num(inv, "total") <= 0 || !recent(str(inv, "invoice_date"))) return;
        String customer = customerOf(d, inv);
        if (customer.isEmpty() || told("invoice", invoiceNo)) return;
        String due = str(inv, "due_date");
        String body = String.format(Locale.ROOT, "Invoice %s for ₦%,.0f is ready%s. Open Documents in your portal to view, download or print it.",
                invoiceNo, num(inv, "total"), due.isEmpty() ? "" : ", due " + due);
        tell(d, customer, "Your invoice " + invoiceNo + " is ready", body, "Invoice " + invoiceNo + " from Empire International Limited", "Invoices");
        mark("invoice", invoiceNo);
    }

    void payment(String key) {
        Map<String, List<Map<String, Object>>> d = service.computedAll();
        Map<String, Object> p = d.getOrDefault("Payments", List.of()).stream()
                .filter(r -> key.equals(r.get("_key"))).findFirst().orElse(null);
        if (p == null || !"Confirmed".equalsIgnoreCase(str(p, "payment_status")) || voided(p)) return;
        String id = str(p, "payment_id").isEmpty() ? key : str(p, "payment_id");
        if (!recent(str(p, "date")) && !recent(str(p, "confirmed_at"))) return;
        String customer = customerOf(d, p);
        if (customer.isEmpty() || told("payment", id)) return;
        String receipt = str(p, "reference_receipt_no");
        String body = String.format(Locale.ROOT, "We received your payment of ₦%,.0f%s. Thank you. Your receipt%s is in Documents in your portal.",
                num(p, "amount"), str(p, "sale_id").isEmpty() ? "" : " for " + str(p, "sale_id"), receipt.isEmpty() ? "" : " (" + receipt + ")");
        tell(d, customer, "Payment received: ₦" + String.format(Locale.ROOT, "%,.0f", num(p, "amount")), body,
                "Receipt for your payment to Empire International Limited", "Payments");
        mark("payment", id);
    }

    private void tell(Map<String, List<Map<String, Object>>> d, String customer, String title, String body, String subject, String sheet) {
        notifier.send(notifier.portalOf(User.Role.CUSTOMER, customer), null, title, body, "/portal/documents/");
        String to = d.getOrDefault("Customers", List.of()).stream()
                .filter(c -> customer.equalsIgnoreCase(str(c, "full_name"))).map(c -> str(c, "email")).findFirst().orElse("");
        if (EmailService.validAddress(to)) {
            String text = "Dear " + customer + ",\n\n" + body.replace("Open Documents in your portal", "Sign in to your portal at " + SITE + "/portal/ and open Documents")
                    .replace("is in Documents in your portal", "is in your portal at " + SITE + "/portal/, under Documents")
                    + "\n\nQuestions? Call or WhatsApp 09066059936.\n\nEmpire International Limited";
            String err = email.send(EmailService.topicFor(sheet), to, subject, text, List.of());
            if (err != null) log.info("Customer email not sent to {}: {}", customer, err);
        }
    }

    private static String customerOf(Map<String, List<Map<String, Object>>> d, Map<String, Object> row) {
        String c = str(row, "customer");
        if (!c.isEmpty()) return c;
        String sale = str(row, "sale_id");
        if (sale.isEmpty()) return "";
        return d.getOrDefault("Sales", List.of()).stream().filter(s -> sale.equalsIgnoreCase(str(s, "sale_id")))
                .map(s -> str(s, "customer")).findFirst().orElse("");
    }

    /** Within the last 7 days (dates as yyyy-MM-dd, or a timestamp starting with one). */
    static boolean recent(String date) {
        if (date == null || date.length() < 10) return false;
        try {
            LocalDate x = LocalDate.parse(date.substring(0, 10)), today = LocalDate.now(LAGOS);
            return !x.isBefore(today.minusDays(7)) && !x.isAfter(today.plusDays(1));
        } catch (RuntimeException e) {
            return false;
        }
    }

    private void table() {
        if (ready) return;
        jdbc.execute("CREATE TABLE IF NOT EXISTS customer_notices (kind VARCHAR(20) NOT NULL, ref VARCHAR(80) NOT NULL,"
                + " sent_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP, PRIMARY KEY (kind, ref))");
        ready = true;
    }

    private boolean told(String kind, String ref) {
        table();
        Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM customer_notices WHERE kind = ? AND ref = ?", Integer.class, kind, ref);
        return n != null && n > 0;
    }

    private void mark(String kind, String ref) {
        jdbc.update("INSERT IGNORE INTO customer_notices (kind, ref) VALUES (?, ?)", kind, ref);
    }
}
