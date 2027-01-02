package com.empire.investments.ops;

import com.empire.investments.model.User;
import com.empire.investments.notify.Notifier;
import com.fasterxml.jackson.databind.JsonNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.time.temporal.IsoFields;
import java.util.*;

import static com.empire.investments.ops.OpsCalculator.*;

/**
 * Payment reminders, every morning at 9 (Lagos) and when the server starts:
 * <ul>
 *   <li>Customers (in their portal): an unpaid invoice or a financed sale's next monthly instalment, a few days before
 *       it is due (Settings: paymentReminderDays), on the due day, and once more when it is a week late. For a financed
 *       sale's own invoice only the upfront part (deposit and VAT) is reminded; the instalments have their own reminders.</li>
 *   <li>Finance and admins: one summary of the customer payments due today or late, and once a week the referral
 *       payouts that are still unpaid.</li>
 * </ul>
 * Each reminder goes out once (due_payment_reminders). Referral commission earned is also brought up to date first.
 */
@Component
public class DueReminderJob {

    private static final Logger log = LoggerFactory.getLogger(DueReminderJob.class);
    private static final ZoneId LAGOS = ZoneId.of("Africa/Lagos");
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH);

    private final OpsService ops;
    private final Notifier notifier;
    private final DueReminderRepository repo;
    private final ReferralPayouts referrals;
    private final WarrantyRegister register;
    private final OpsSchema schema;

    public DueReminderJob(OpsService ops, Notifier notifier, DueReminderRepository repo, ReferralPayouts referrals, WarrantyRegister register, OpsSchema schema) {
        this.schema = schema;
        this.register = register;
        this.ops = ops;
        this.notifier = notifier;
        this.repo = repo;
        this.referrals = referrals;
    }

    @Scheduled(cron = "0 0 9 * * *", zone = "Africa/Lagos")
    public void morning() { run(LocalDate.now(LAGOS)); }

    @EventListener(ApplicationReadyEvent.class)
    public void onStart() { run(LocalDate.now(LAGOS)); }

    /** A payment a customer owes on a day. */
    record Due(String key, String customer, String what, double amount, LocalDate due) { }

    /** The stage of a reminder on {@code today}, or null when none is due: soon (a few days before), due (the day,
     *  or up to 3 days after when the server was off), late (a week late). */
    static String stage(LocalDate due, LocalDate today, int lead) {
        long days = ChronoUnit.DAYS.between(today, due);
        if (days >= 1 && days <= lead) return "soon";
        if (days <= 0 && days >= -3) return "due";
        if (days <= -7 && days >= -10) return "late";
        return null;
    }

    /** What customers owe, by due date: unpaid invoices and financed sales' next instalments. */
    static List<Due> dues(Map<String, List<Map<String, Object>>> d) {
        Map<String, Map<String, Object>> sales = new HashMap<>();
        for (Map<String, Object> s : d.getOrDefault("Sales", List.of())) sales.put(str(s, "sale_id").toUpperCase(Locale.ROOT), s);
        List<Due> out = new ArrayList<>();
        for (Map<String, Object> inv : d.getOrDefault("Invoices", List.of())) {
            LocalDate due = date(inv, "due_date");
            double amount = num(inv, "balance");
            if (due == null || amount < 1 || !has(inv, "customer")) continue;
            Map<String, Object> sale = sales.get(str(inv, "sale_id").toUpperCase(Locale.ROOT));
            if (sale != null && "Cancelled".equalsIgnoreCase(str(sale, "status"))) continue;
            if (sale != null && "Financed".equalsIgnoreCase(str(sale, "sale_type")) && "Sale invoice".equalsIgnoreCase(str(inv, "invoice_type")))
                amount = Math.min(amount, (num(sale, "upfront_due_incl_vat") > 0 ? num(sale, "upfront_due_incl_vat")
                        : num(sale, "deposit_excl_vat") + num(sale, "vat")) - num(sale, "paid_to_date"));
            if (amount < 1) continue;
            out.add(new Due("inv|" + str(inv, "invoice_no") + "|" + due, str(inv, "customer"), "invoice " + str(inv, "invoice_no"), round0(amount), due));
        }
        Map<String, Double> instPaid = new HashMap<>();
        for (Map<String, Object> p : d.getOrDefault("Payments", List.of()))
            if ("Instalment".equalsIgnoreCase(str(p, "payment_type")) && has(p, "sale_id") && !OpsCalculator.voided(p))
                instPaid.merge(str(p, "sale_id").toUpperCase(Locale.ROOT), num(p, "amount"), Double::sum);
        for (Map<String, Object> s : d.getOrDefault("Sales", List.of())) {
            if (!"Financed".equalsIgnoreCase(str(s, "sale_type"))) continue;
            String st = str(s, "status");
            if ("Cancelled".equalsIgnoreCase(st) || "Closed".equalsIgnoreCase(st)) continue;
            double monthly = num(s, "monthly_instalment");
            int term = (int) (has(s, "term_override_months") ? num(s, "term_override_months") : num(s, "term_used_months"));
            LocalDate first = date(s, "first_instalment_date");
            if (monthly <= 0 || term <= 0 || first == null || num(s, "balance_outstanding") < 1) continue;
            double paid = instPaid.getOrDefault(str(s, "sale_id").toUpperCase(Locale.ROOT), 0d);
            int covered = (int) Math.floor(paid / monthly + 1e-6);
            if (covered >= term) continue;
            int n = covered + 1;
            out.add(new Due("inst|" + str(s, "sale_id") + "|" + n, str(s, "customer"),
                    "instalment " + n + " of " + term + " (" + str(s, "sale_id") + ")", round0(monthly * n - paid), first.plusMonths(covered)));
        }
        return out;
    }

    /** Sends what is due on {@code today}; returns how many customer reminders went out. */
    public synchronized int run(LocalDate today) {
        try {
            referrals.sync("system");
            register.syncAll("system");
            JsonNode set = ops.settings();
            int lead = set.path("paymentReminderDays").asInt(3);
            String bank = String.format("%s, %s, %s", set.path("bankName").asText(""), set.path("accountName").asText(""), set.path("accountNumber").asText(""));
            Map<String, List<Map<String, Object>>> d = ops.computedAll();

            int sent = 0;
            List<String> forStaff = new ArrayList<>();
            double staffTotal = 0;
            for (Due x : dues(d)) {
                String stage = stage(x.due(), today, lead);
                if (stage == null) continue;
                String key = x.key() + "|" + stage;
                if (repo.existsByReminderKey(key)) continue;
                String money = String.format(Locale.ROOT, "₦%,.0f", x.amount());
                String title = switch (stage) {
                    case "soon" -> "Payment reminder";
                    case "due" -> "Payment due today";
                    default -> "Payment overdue";
                };
                String when = stage.equals("late") ? "was due on " + DAY.format(x.due()) : "is due on " + DAY.format(x.due());
                notifier.send(notifier.portalOf(User.Role.CUSTOMER, x.customer()), null, title,
                        money + " for your " + x.what() + " " + when + ". Pay to " + bank
                                + " and send the receipt in your portal. Questions? Call or chat 09066059936.", "/portal/");
                if (!stage.equals("soon")) {
                    forStaff.add(x.customer() + ": " + money + " (" + x.what() + (stage.equals("late") ? ", a week late" : "") + ")");
                    staffTotal += x.amount();
                }
                mark(key);
                sent++;
            }
            if (!forStaff.isEmpty()) {
                String body = String.join("; ", forStaff.subList(0, Math.min(3, forStaff.size())))
                        + (forStaff.size() > 3 ? "; and " + (forStaff.size() - 3) + " more" : "") + ". Customers were reminded in their portal.";
                notifier.send(notifier.staffOf(List.of(User.Department.FINANCE), true), null,
                        String.format(Locale.ROOT, "%d customer payment%s due or late (₦%,.0f)", forStaff.size(), forStaff.size() == 1 ? "" : "s", staffTotal),
                        body, "/staff/sheet/?s=Invoices");
            }

            // referral payouts still unpaid: once a week to Finance
            String week = today.get(IsoFields.WEEK_BASED_YEAR) + "-W" + today.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR);
            if (!repo.existsByReminderKey("ref|" + week)) {
                int n = 0;
                double owed = 0;
                for (Map<String, Object> r : d.getOrDefault("Referral_Payments", List.of())) {
                    double left = num(r, "amount_due") - num(r, "amount_paid");
                    LocalDate due = date(r, "date_due");
                    if (left >= 1 && due != null && !due.isAfter(today.minusDays(7))) { n++; owed += left; }
                }
                if (n > 0) {
                    notifier.send(notifier.staffOf(List.of(User.Department.FINANCE), true), null,
                            String.format(Locale.ROOT, "%d referral payout%s still unpaid", n, n == 1 ? "" : "s"),
                            String.format(Locale.ROOT, "₦%,.0f of referral commission has been due for a week or more. Open Referral Payments to pay it.", owed),
                            "/staff/sheet/?s=Referral_Payments");
                    mark("ref|" + week);
                }
            }
            checkIns(d, set, today);
            warrantyExpiry(d, set, today);
            odometerRequests(d, today);
            assessments(d, set, today);
            supplierPayments(d, today);
            fleetContractsEnding(d, today);
            if (sent > 0) log.info("Payment reminders: {} sent", sent);
            return sent;
        } catch (Exception e) {
            log.warn("Payment reminders: {}", e.toString());
            return 0;
        }
    }

    /** The check-in days after installation from Settings (checkInDays, e.g. "7,30,90,180,365"). */
    static List<Integer> checkInDays(String s) {
        List<Integer> out = new ArrayList<>();
        for (String p : (s == null ? "" : s).split("[,; ]+")) try { int v = Integer.parseInt(p.trim()); if (v > 0) out.add(v); } catch (NumberFormatException ignored) { }
        Collections.sort(out);
        return out;
    }

    /**
     * Customer check-ins after installation: on each check-in day after a work order was completed, the customer gets a
     * "how is your system?" message in their portal and Sales and Operations a reminder to call them (once each; up
     * to 3 days late when the server was off).
     */
    private void checkIns(Map<String, List<Map<String, Object>>> d, JsonNode set, LocalDate today) {
        List<Integer> days = checkInDays(set.path("checkInDays").asText("7,30,90,180,365"));
        if (days.isEmpty()) return;
        Map<String, String> phones = new HashMap<>();
        for (Map<String, Object> c : d.getOrDefault("Customers", List.of())) phones.put(str(c, "full_name").toLowerCase(Locale.ROOT), str(c, "phone"));
        List<String> forStaff = new ArrayList<>();
        for (Map<String, Object> wo : d.getOrDefault("Work_Orders", List.of())) {
            if (!WarrantyRegister.done(wo) || !has(wo, "customer")) continue;
            LocalDate done = date(wo, "actual_completion");
            if (done == null) continue;
            long since = ChronoUnit.DAYS.between(done, today);
            for (int day : days) {
                if (since < day || since > day + 3) continue;
                String key = "chk|" + str(wo, "wo_no") + "|" + day;
                if (repo.existsByReminderKey(key)) continue;
                String when = day % 365 == 0 ? (day / 365) + " year" + (day == 365 ? "" : "s")
                        : day % 30 == 0 ? (day / 30) + " month" + (day == 30 ? "" : "s")
                        : day % 7 == 0 ? (day / 7) + " week" + (day == 7 ? "" : "s") : day + " days";
                String standard = checkInMessage(set, String.valueOf(day), str(wo, "customer"));
                String phone = phones.getOrDefault(str(wo, "customer").toLowerCase(Locale.ROOT), "");
                String first = str(wo, "customer").split("\\s+")[0];
                String text = standard != null ? standard
                        : "Hello" + (first.isEmpty() ? "" : " " + first) + ", it is " + when + " since we installed your system. Is everything working well? Reply in your portal or call 09066059936"
                        + " if anything needs attention. Keep the panels clear of dust and shade.";
                // backup only (inverter and batteries, no panels): no panel tips, and not called a solar system
                boolean backupOnly = backupOnly(d, wo);
                if (backupOnly) text = CheckInText.forBackup(text);
                // Good morning / afternoon / evening by Lagos time (Good day for a foreign number), not "Hello"
                text = CheckInText.withGreeting(text, phone, java.time.ZonedDateTime.now(LAGOS));
                notifier.send(notifier.portalOf(User.Role.CUSTOMER, str(wo, "customer")), null,
                        backupOnly ? "Checking in: how is your backup power system?" : "Checking in: how is your solar system?", text, "/portal/");
                forStaff.add(str(wo, "customer") + (phone.isEmpty() ? "" : " (" + phone + ")") + ", " + when + " after " + str(wo, "wo_no"));
                mark(key);
            }
        }
        if (!forStaff.isEmpty())
            notifier.send(notifier.staffOf(List.of(User.Department.SALES, User.Department.OPERATIONS), true), null,
                    forStaff.size() == 1 ? "Customer check-in due" : forStaff.size() + " customer check-ins due",
                    "Call to check in: " + String.join("; ", forStaff.subList(0, Math.min(4, forStaff.size())))
                            + (forStaff.size() > 4 ? "; and " + (forStaff.size() - 4) + " more" : "") + ". They were also messaged in their portal.",
                    "/staff/sheet/?s=Work_Orders");
    }

    /**
     * On the 1st of each month, when fleet operators' monthly payments fall due: ask each operator to enter every car's
     * odometer reading in their portal, and remind Automobile operations to check them. Sent once a month; if the app
     * was not running on the 1st, it goes out on the 2nd or 3rd instead.
     */
    private void odometerRequests(Map<String, List<Map<String, Object>>> d, LocalDate today) {
        if (today.getDayOfMonth() > 3) return;
        String key = "odo|" + today.getYear() + "-" + today.getMonthValue();
        if (repo.existsByReminderKey(key)) return;
        Map<String, List<String>> byOperator = new LinkedHashMap<>();
        for (Map<String, Object> f : d.getOrDefault("Auto_Fleet_Cars", List.of())) {
            if (!has(f, "fleet_car_id") || (has(f, "status") && !"Active".equalsIgnoreCase(str(f, "status")))) continue;
            String car = str(f, "fleet_car_id") + " (" + str(f, "vehicle_year_make_model") + (has(f, "plate_number") ? ", " + str(f, "plate_number") : "") + ")";
            byOperator.computeIfAbsent(has(f, "vendor_fleet_operator") ? str(f, "vendor_fleet_operator") : "No operator", k -> new ArrayList<>()).add(car);
        }
        if (byOperator.isEmpty()) return;
        String month = today.getMonth().getDisplayName(java.time.format.TextStyle.FULL, Locale.ENGLISH);
        List<String> lines = new ArrayList<>();
        int cars = 0;
        for (Map.Entry<String, List<String>> e : byOperator.entrySet()) {
            cars += e.getValue().size();
            lines.add(e.getKey() + ": " + String.join(", ", e.getValue()));
            notifier.send(notifier.portalOf(User.Role.AUTO_VENDOR, e.getKey()), null, "Odometer reading due with this month's payment",
                    "Your monthly payment is due today. Please also enter today's odometer reading (km on the dashboard) for "
                            + String.join(", ", e.getValue()) + " in your portal: open the car and tap Send reading.", "/portal/");
        }
        notifier.send(notifier.staffOf(List.of(User.Department.AUTOMOBILE, User.Department.AUTO_OPERATIONS), true), null,
                "Collect " + month + " odometer readings (" + cars + " car" + (cars == 1 ? "" : "s") + ")",
                "Fleet payments are due today, and each operator has been asked to enter their cars' odometer readings in the portal: "
                        + String.join("; ", lines) + ". Check the readings in Odometer readings and follow up any that are missing.", "/staff/sheet/?s=Auto_Odometer");
        mark(key);
    }

    /** Site assessments: the assessor is reminded the day before; Sales hears when a finished one has no quote after a few days. */
    private void assessments(Map<String, List<Map<String, Object>>> d, JsonNode set, LocalDate today) {
        int quoteDays = set.path("assessQuoteDays").asInt(3);
        for (Map<String, Object> a : d.getOrDefault("Site_Assessments", List.of())) {
            String id = str(a, "assessment_id"), st = str(a, "status");
            LocalDate booked = date(a, "booked_for"), done = date(a, "date_done");
            if ((st.isEmpty() || "Booked".equalsIgnoreCase(st)) && booked != null && booked.equals(today.plusDays(1))) {
                String key = "sa-before|" + id + "|" + booked;
                if (repo.existsByReminderKey(key)) continue;
                String body = str(a, "customer_name") + ", " + str(a, "site_address") + ", tomorrow" + (has(a, "booked_time") ? " at " + str(a, "booked_time") : "")
                        + (has(a, "phone") ? ". Call " + str(a, "phone") + " to confirm" : "")
                        + (has(a, "site_contact_name") || has(a, "site_contact_phone") ? ". On site: " + (str(a, "site_contact_name") + " " + str(a, "site_contact_phone")).trim() : "")
                        + " (" + id + ").";
                if (has(a, "assessor_technician") && (!ops.testRow("Site_Assessments", "assessment_id", id) || ops.testRow("Technicians", "name", str(a, "assessor_technician"))))
                    notifier.send(notifier.portalOf(User.Role.TECHNICIAN, str(a, "assessor_technician")), null, "Site assessment tomorrow", body, "/portal/?as=TECHNICIAN");
                if (has(a, "customer_name"))
                    notifier.send(notifier.portalOf(User.Role.CUSTOMER, str(a, "customer_name")), null, "Your site assessment is tomorrow",
                            "Our assessor visits " + str(a, "site_address") + " tomorrow" + (has(a, "booked_time") ? " at " + str(a, "booked_time") : "")
                                    + ". Please make sure someone is home and we can reach the roof and the distribution board. Need another time? Message us here or call 09066059936.",
                            "/portal/");
                notifier.send(notifier.staffOf(List.of(User.Department.SALES, User.Department.OPERATIONS), false), null,
                        "Site assessment tomorrow" + (has(a, "assessor_staff") ? ": " + str(a, "assessor_staff") : has(a, "assessor_technician") ? ": " + str(a, "assessor_technician") : ""),
                        body, "/staff/assessment/?id=" + id);
                mark(key);
            } else if ("Done".equalsIgnoreCase(st) && done != null && !has(a, "quote_no") && !done.plusDays(quoteDays).isAfter(today)) {
                String key = "sa-noquote|" + id;
                if (repo.existsByReminderKey(key)) continue;
                notifier.send(notifier.staffOf(List.of(User.Department.SALES), true), null, "No quote yet for " + str(a, "customer_name"),
                        "Site assessment " + id + " was done on " + done + " but no quote has been made. Open it and tap Make the quote.",
                        "/staff/assessment/?id=" + id);
                mark(key);
            }
        }
    }

    /** Known to have no solar panels: only an inverter and batteries, from the work order's parts or the sale. */
    private boolean backupOnly(Map<String, List<Map<String, Object>>> d, Map<String, Object> wo) {
        com.empire.investments.sitephotos.SitePhotoService.Kit k = com.empire.investments.sitephotos.SitePhotoService.kitOf(d, schema.packages(), wo);
        return k.known() && !k.panels();
    }

    /** The standard check-in message (Settings, checkInMessages) for a key such as "30", with the customer's first name in it. */
    static String checkInMessage(JsonNode set, String key, String customer) {
        for (JsonNode m : set.path("checkInMessages")) {
            if (!key.equals(m.path("key").asText())) continue;
            String text = m.path("text").asText("").trim();
            if (text.isEmpty()) return null;
            String first = customer == null ? "" : customer.trim().split("\\s+")[0];
            return text.replace("{name}", first.isEmpty() ? "there" : first);
        }
        return null;
    }

    /** The reminder stage for cover ending on {@code ends}: alert days, 30 and 7 days before, and the day (each up to 3 days late). */
    static String warrantyStage(LocalDate ends, LocalDate today, int alert) {
        long left = ChronoUnit.DAYS.between(today, ends);
        for (int at : new int[]{0, 7, 30, alert})
            if (left <= at && left >= at - 3) return at == 0 ? "ends" : String.valueOf(at);
        return null;
    }

    /**
     * Warranty cover ending: the customer (in their portal) and Sales, Operations and admins (one summary) are told
     * {warrantyAlertDays}, 30 and 7 days before cover ends and on the day; installed items (Warranty Register) and
     * paid Solarcare plans. Items of one customer ending on the same day go in one message.
     */
    private void warrantyExpiry(Map<String, List<Map<String, Object>>> d, JsonNode set, LocalDate today) {
        int alert = set.path("warrantyAlertDays").asInt(60);
        // customer|ends|stage -> items
        Map<String, List<String>> groups = new LinkedHashMap<>();
        List<String> keys = new ArrayList<>();
        for (Map<String, Object> x : d.getOrDefault("Warranty_Register", List.of())) {
            LocalDate ends = date(x, "warranty_ends");
            if (ends == null || !has(x, "customer")) continue;
            String stage = warrantyStage(ends, today, alert);
            if (stage == null) continue;
            String key = "wty|" + str(x, "register_id") + "|" + stage;
            if (repo.existsByReminderKey(key)) continue;
            String item = str(x, "description") + (has(x, "serial_number") ? " (" + str(x, "serial_number") + ")" : "");
            groups.computeIfAbsent(str(x, "customer") + "|" + ends + "|" + stage, k -> new ArrayList<>()).add(item);
            keys.add(key);
        }
        for (Map<String, Object> x : d.getOrDefault("Extended_Warranty", List.of())) {
            LocalDate ends = date(x, "cover_ends");
            String st = str(x, "plan_status");
            if (ends == null || !has(x, "customer") || !(st.equals("Active") || st.equals("Expiring soon") || st.equals("Expired"))) continue;
            String stage = warrantyStage(ends, today, alert);
            if (stage == null) continue;
            String key = "wty|" + str(x, "ew_no") + "|" + stage;
            if (repo.existsByReminderKey(key)) continue;
            groups.computeIfAbsent(str(x, "customer") + "|" + ends + "|" + stage, k -> new ArrayList<>()).add("Solarcare extended warranty " + str(x, "ew_no"));
            keys.add(key);
        }
        if (groups.isEmpty()) return;
        List<String> forStaff = new ArrayList<>();
        for (var g : groups.entrySet()) {
            String[] p = g.getKey().split("\\|");
            String customer = p[0], stage = p[2];
            LocalDate ends = LocalDate.parse(p[1]);
            List<String> items = g.getValue();
            String what = items.size() == 1 ? items.get(0) : items.size() + " items (" + String.join(", ", items.subList(0, Math.min(3, items.size()))) + (items.size() > 3 ? ", ..." : "") + ")";
            boolean today0 = stage.equals("ends");
            notifier.send(notifier.portalOf(User.Role.CUSTOMER, customer), null,
                    today0 ? "Your warranty cover ends today" : "Your warranty cover ends on " + ends.format(DAY),
                    "The warranty on " + what + (today0 ? " ends today" : " ends on " + ends.format(DAY)) + ". Keep your system protected with "
                            + "Solarcare extended warranty: reply in your portal or call 09066059936.", "/portal/");
            forStaff.add(customer + ": " + what + (today0 ? ", ends today" : ", ends " + ends.format(DAY)));
        }
        notifier.send(notifier.staffOf(List.of(User.Department.SALES, User.Department.OPERATIONS), true), null,
                forStaff.size() == 1 ? "Warranty cover ending" : forStaff.size() + " customers' warranty cover ending",
                String.join("; ", forStaff.subList(0, Math.min(4, forStaff.size()))) + (forStaff.size() > 4 ? "; and " + (forStaff.size() - 4) + " more" : "")
                        + ". Call them and offer Solarcare. See the Warranty report.", "/staff/report/?r=warranty");
        for (String k : keys) mark(k);
    }

    /**
     * Money Empire owes suppliers (owner, 2026-12-31): each morning Finance gets one notice listing the purchase orders
     * whose supplier deposit is unpaid, or whose balance is due within 3 days or late. Once a day.
     */
    private void supplierPayments(Map<String, List<Map<String, Object>>> d, LocalDate today) {
        String key = "supplier-pay|" + today;
        if (repo.existsByReminderKey(key)) return;
        List<String> lines = new ArrayList<>();
        double total = 0;
        for (Map<String, Object> po : d.getOrDefault("Purchase_Orders", List.of())) {
            String st = str(po, "order_state");
            if (st.isEmpty() || "Draft".equalsIgnoreCase(st) || "Cancelled".equalsIgnoreCase(st)) continue;
            double dep = num(po, "deposit_due") - num(po, "deposit_paid"), left = num(po, "amount_outstanding");
            LocalDate due = date(po, "balance_due_date");
            String no = str(po, "po_no"), sup = str(po, "supplier");
            if (dep >= 1) { lines.add(String.format(Locale.ROOT, "%s (%s): deposit ₦%,.0f", no, sup, dep)); total += dep; }
            else if (left >= 1 && due != null && !due.isAfter(today.plusDays(3))) {
                lines.add(String.format(Locale.ROOT, "%s (%s): ₦%,.0f %s %s", no, sup, left, due.isBefore(today) ? "late since" : "due", due));
                total += left;
            }
        }
        if (lines.isEmpty()) return;
        notifier.send(notifier.staffOf(List.of(User.Department.FINANCE), true), null,
                String.format(Locale.ROOT, "%d supplier payment%s to make (₦%,.0f)", lines.size(), lines.size() == 1 ? "" : "s", total),
                String.join("; ", lines.subList(0, Math.min(4, lines.size()))) + (lines.size() > 4 ? "; and " + (lines.size() - 4) + " more" : "")
                        + ". Pay them and record it on each purchase order.", "/staff/sheet/?s=Purchase_Orders");
        mark(key);
    }

    /**
     * Fleet contracts ending (owner, 2026-12-31): Automobile staff are told 30 days and 7 days before an active fleet
     * car's end date, to renew it or plan the car's return to its owner. Once per stage.
     */
    private void fleetContractsEnding(Map<String, List<Map<String, Object>>> d, LocalDate today) {
        List<String> lines = new ArrayList<>(), keys = new ArrayList<>();
        for (Map<String, Object> f : d.getOrDefault("Auto_Fleet_Cars", List.of())) {
            if (!"Active".equalsIgnoreCase(str(f, "status")) && has(f, "status")) continue;
            LocalDate end = date(f, "end_date");
            if (end == null) continue;
            long days = ChronoUnit.DAYS.between(today, end);
            String stage = days <= 30 && days > 7 ? "30" : days <= 7 && days >= 0 ? "7" : null;
            if (stage == null) continue;
            String key = "fleet-end|" + str(f, "fleet_car_id") + "|" + end + "|" + stage;
            if (repo.existsByReminderKey(key)) continue;
            lines.add(str(f, "fleet_car_id") + " " + str(f, "vehicle_year_make_model") + " (" + str(f, "client_car_owner") + ", with " + str(f, "vendor_fleet_operator") + "): ends " + end);
            keys.add(key);
        }
        if (lines.isEmpty()) return;
        notifier.send(notifier.staffOf(List.of(User.Department.AUTOMOBILE, User.Department.AUTO_OPERATIONS), true), null,
                lines.size() + " fleet contract" + (lines.size() == 1 ? "" : "s") + " ending soon",
                String.join("; ", lines.subList(0, Math.min(4, lines.size()))) + (lines.size() > 4 ? "; and " + (lines.size() - 4) + " more" : "")
                        + ". Renew with the owner and operator, or plan the car's return.", "/auto/sheet/?s=Auto_Fleet_Cars");
        for (String k : keys) mark(k);
    }

    private void mark(String key) {
        DueReminder r = new DueReminder();
        r.setReminderKey(key.length() > 120 ? key.substring(0, 120) : key);
        r.setSentAt(LocalDateTime.now(LAGOS));
        repo.save(r);
    }
}
