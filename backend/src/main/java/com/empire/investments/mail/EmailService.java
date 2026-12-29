package com.empire.investments.mail;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.regex.Pattern;

/**
 * Email the app sends itself, from the company mailbox for its topic (owner, 2026-12-27):
 * sales@ for leads, customers, quotes and marketers; finance@ for invoices, payments and financing; support@ for
 * maintenance, warranty, site assessments, deliveries, purchase orders and work orders; info@ for general
 * information, enquiries and RFQs (and anything not in another topic). Each address is a mailbox an admin adds in the app (Settings → Email), so replies land in
 * that mailbox's inbox in the app. A topic whose mailbox is not added yet falls back to info@.
 * Never throws: callers get null when sent, otherwise why not, so a failed email never stops the work that sent it.
 */
@Service
public class EmailService {

    private static final Logger log = LoggerFactory.getLogger(EmailService.class);
    private static final Pattern EMAIL = Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");

    public enum Topic { SALES, FINANCE, SUPPORT, GENERAL }

    /** Which topic each tab's emails belong to. */
    static final Map<String, Topic> SHEET_TOPIC = Map.ofEntries(
            Map.entry("Leads", Topic.SALES), Map.entry("Customers", Topic.SALES), Map.entry("Quotations", Topic.SALES),
            Map.entry("Marketers", Topic.SALES), Map.entry("Referral_Payments", Topic.SALES), Map.entry("Prospects", Topic.SALES),
            Map.entry("Invoices", Topic.FINANCE), Map.entry("Payments", Topic.FINANCE), Map.entry("Sales", Topic.FINANCE),
            Map.entry("PDC_Register", Topic.FINANCE), Map.entry("Guarantors", Topic.FINANCE),
            Map.entry("Maintenance", Topic.SUPPORT), Map.entry("Extended_Warranty", Topic.SUPPORT), Map.entry("Warranty_Register", Topic.SUPPORT),
            Map.entry("Warranty_Claims", Topic.SUPPORT), Map.entry("Site_Assessments", Topic.SUPPORT), Map.entry("Deliveries", Topic.SUPPORT),
            Map.entry("Purchase_Orders", Topic.SUPPORT), Map.entry("Work_Orders", Topic.SUPPORT),
            Map.entry("RFQs", Topic.GENERAL));

    public static Topic topicFor(String sheet) { return SHEET_TOPIC.getOrDefault(sheet, Topic.GENERAL); }

    private final MailboxRepository boxes;
    private final MailService mail;
    private final Map<Topic, String> from = new EnumMap<>(Topic.class);
    private final String fromName;

    public EmailService(MailboxRepository boxes, MailService mail,
                        @Value("${empire.mail.sales:sales@empireinvestmentsintl.com}") String sales,
                        @Value("${empire.mail.finance:finance@empireinvestmentsintl.com}") String finance,
                        @Value("${empire.mail.support:support@empireinvestmentsintl.com}") String support,
                        @Value("${empire.mail.info:info@empireinvestmentsintl.com}") String info,
                        @Value("${empire.mail.from-name:Empire International Limited}") String fromName) {
        this.boxes = boxes;
        this.mail = mail;
        from.put(Topic.SALES, sales);
        from.put(Topic.FINANCE, finance);
        from.put(Topic.SUPPORT, support);
        from.put(Topic.GENERAL, info);
        this.fromName = fromName;
    }

    public String address(Topic t) { return from.get(t); }

    /** The mailbox a topic sends from: its own if added and switched on, else info@, else none. */
    Optional<Mailbox> mailbox(Topic t) {
        Optional<Mailbox> own = boxes.findByAddressIgnoreCase(from.get(t)).filter(Mailbox::isActive);
        return own.isPresent() ? own : boxes.findByAddressIgnoreCase(from.get(Topic.GENERAL)).filter(Mailbox::isActive);
    }

    /** Each topic, its address, and whether the app can send from it (or from info@ instead). */
    public List<Map<String, Object>> status() {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Topic t : Topic.values()) {
            Optional<Mailbox> mb = mailbox(t);
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("topic", t.name());
            m.put("address", from.get(t));
            m.put("sendsFrom", mb.map(Mailbox::getAddress).orElse(null));
            out.add(m);
        }
        return out;
    }

    public static boolean validAddress(String a) { return a != null && EMAIL.matcher(a.trim()).matches(); }

    public record Attachment(String fileName, byte[] bytes, String contentType) {}

    public String send(Topic topic, String to, String subject, String text, List<Attachment> attachments) {
        Optional<Mailbox> mb = mailbox(topic);
        if (mb.isEmpty()) return "Email is not set up yet: add " + from.get(topic) + " (or info@) under Settings → Email";
        if (!validAddress(to)) return "Not a valid email address: " + to;
        try {
            mail.send(mb.get(), fromName, new MailService.Outgoing(to.trim(), "", "", subject, text, null, null,
                    attachments == null ? List.of() : attachments));
            log.info("Email sent from {} to {}: {}", mb.get().getAddress(), to.trim(), subject);
            return null;
        } catch (Exception e) {
            log.warn("Email from {} to {} failed: {}", mb.get().getAddress(), to, e.toString());
            String why = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            return why.length() > 200 ? why.substring(0, 200) : why;
        }
    }
}
