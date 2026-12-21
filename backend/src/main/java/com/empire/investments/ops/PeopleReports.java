package com.empire.investments.ops;

import com.empire.investments.model.User;

import java.time.LocalDateTime;
import java.util.*;

import static com.empire.investments.ops.OpsCalculator.str;
import static com.empire.investments.ops.OpsReports.*;

/**
 * Everyone the business deals with, one table per kind (customers, technicians, marketers, suppliers; and for
 * Automobile customers, fleet clients, vendors, suppliers and marketers), with their details from the tab and
 * their statuses: portal login, last sign-in, bank details on file and money still owed. Test accounts are left out.
 */
final class PeopleReports {

    private PeopleReports() {}

    /** One portal login, as the reports show it. */
    record Login(String username, LocalDateTime lastSignIn, boolean setupPending) {}

    /** A kind of person: the tab, its id and name columns, the portal role (null: no portal), and the extra columns. */
    record Kind(String title, String tab, String idKey, String nameKey, User.Role role,
                String bankName, String accountNo, List<Map<String, Object>> cols) {}

    static final List<Kind> SOLAR = List.of(
            new Kind("Customers", "Customers", "customer_id", "full_name", User.Role.CUSTOMER, null, null, List.of(
                    col("phone", "Phone", "text"), col("email", "Email", "text"), col("address_with_landmark", "Address", "text"),
                    col("type", "Type", "text"), col("referred_by_marketer", "Marketer", "text"),
                    col("kyc_and_both_guarantors_documents_complete", "KYC and guarantors", "status"),
                    col("total_payable_on_sales", "Total payable", "money"), col("outstanding_balance", "Outstanding", "money"))),
            new Kind("Technicians", "Technicians", "technician_id", "name", User.Role.TECHNICIAN, null, null, List.of(
                    col("phone", "Phone", "text"), col("email", "Email", "text"), col("company", "Company", "text"),
                    col("role", "Role", "text"), col("id_verified", "ID verified", "status"), col("status", "Status", "status"),
                    col("jobs_assigned", "Jobs", "number"), col("jobs_completed", "Done", "number"),
                    col("average_rating", "Rating", "number"), col("fees_still_owed", "Fees owed", "money"))),
            new Kind("Marketers", "Marketers", "marketer_id", "name", User.Role.MARKETER, "bank_name", "account_no", List.of(
                    col("phone", "Phone", "text"), col("email", "Email", "text"), col("status", "Status", "status"),
                    col("recruited_by", "Recruited by", "text"), col("sales_referred", "Sales referred", "number"),
                    col("commission_earned", "Commission earned", "money"), col("balance_owed", "Owed to them", "money"))),
            new Kind("Suppliers", "Suppliers", "supplier_id", "supplier_name", User.Role.SUPPLIER, null, null, List.of(
                    col("contact_person", "Contact", "text"), col("phone", "Phone", "text"), col("email", "Email", "text"),
                    col("brands_items_supplied", "Supplies", "text"), col("status", "Status", "status"),
                    col("open_pos", "Open POs", "number"), col("owed_to_supplier", "Owed to them", "money"))));

    static final List<Kind> AUTO = List.of(
            new Kind("Customers (car buyers)", "Auto_Customers", "customer_id", "full_name", User.Role.AUTO_CUSTOMER, null, null, List.of(
                    col("phone", "Phone", "text"), col("email", "Email", "text"), col("address", "Address", "text"),
                    col("cars_bought", "Cars bought", "number"), col("total_bought", "Total bought", "money"),
                    col("unpaid_invoices", "Unpaid invoices", "number"), col("balance_owed", "Balance owed", "money"))),
            new Kind("Fleet clients (car owners)", "Auto_Clients", "client_id", "client_name", User.Role.AUTO_CLIENT, "bank_name", "account_number", List.of(
                    col("phone", "Phone", "text"), col("email", "Email", "text"), col("address", "Address", "text"),
                    col("fleet_cars", "Fleet cars", "number"), col("paid_to_client", "Paid to them", "money"),
                    col("still_owed", "Still owed to them", "money"))),
            new Kind("Vendors (fleet operators)", "Auto_Vendors", "vendor_id", "vendor_name", User.Role.AUTO_VENDOR, "bank_name", "account_number", List.of(
                    col("contact_person", "Contact", "text"), col("phone", "Phone", "text"), col("email", "Email", "text"),
                    col("fleet_cars", "Fleet cars", "number"), col("collected", "Collected", "money"), col("arrears", "Arrears", "money"))),
            new Kind("Suppliers", "Auto_Suppliers", "supplier_id", "supplier_name", null, "bank_name", "account_number", List.of(
                    col("supplier_type", "Type", "text"), col("contact_person", "Contact", "text"), col("phone", "Phone", "text"),
                    col("email", "Email", "text"), col("payments", "Payments", "number"), col("total_paid", "Total paid", "money"))),
            new Kind("Marketers", "Auto_Marketers", "marketer_id", "name", User.Role.AUTO_MARKETER, "bank_name", "account_number", List.of(
                    col("phone", "Phone", "text"), col("email", "Email", "text"), col("status", "Status", "status"),
                    col("referrals", "Referrals", "number"), col("closed", "Closed", "number"),
                    col("paid", "Paid", "money"), col("balance_owed", "Owed to them", "money"))));

    /** Key for the login map: role and the person's name in that role's tab, lower case. */
    static String key(User.Role role, String name) {
        return role.name() + "|" + name.trim().toLowerCase(Locale.ROOT);
    }

    static Map<String, Object> build(Ctx c, Map<String, List<Login>> logins, boolean auto) {
        List<Kind> kinds = auto ? AUTO : SOLAR;
        Map<String, Object> r = report(auto ? "Automobile people" : "Customers, technicians, marketers and suppliers",
                "Everyone in these tabs with their details and statuses: portal login, last sign-in, bank details on file "
                        + "and money owed. Test accounts are left out. Bank account numbers show only the last 4 digits.");
        List<Object> summary = new ArrayList<>();
        List<Map<String, Object>> tables = new ArrayList<>();
        for (Kind k : kinds) {
            List<Map<String, Object>> cols = new ArrayList<>();
            cols.add(col(k.idKey(), "ID", "text"));
            cols.add(col(k.nameKey(), "Name", "text"));
            cols.addAll(k.cols());
            if (k.bankName() != null) cols.add(col("bank", "Bank details", "text"));
            if (k.role() != null) {
                cols.add(col("portal", "Portal", "status"));
                cols.add(col("portal_login", "Login", "text"));
                cols.add(col("last_sign_in", "Last signed in", "date"));
            }
            cols.add(col("notes", "Notes", "text"));

            int total = 0, withLogin = 0, signedIn = 0, withBank = 0;
            List<Map<String, Object>> rows = new ArrayList<>();
            for (Map<String, Object> src : c.rows(k.tab())) {
                String name = str(src, k.nameKey());
                if (name.isEmpty() && str(src, k.idKey()).isEmpty()) continue;
                total++;
                Map<String, Object> out = new LinkedHashMap<>();
                out.put(k.idKey(), str(src, k.idKey()));
                out.put(k.nameKey(), name);
                for (Map<String, Object> col : k.cols()) {
                    String key = (String) col.get("key");
                    Object v = src.get(key);
                    out.put(key, v == null ? "" : v);
                }
                if (k.bankName() != null) {
                    String acct = str(src, k.accountNo()).replaceAll("\\s", "");
                    if (!acct.isEmpty()) withBank++;
                    out.put("bank", acct.isEmpty() ? "Not given"
                            : (str(src, k.bankName()) + " ••••" + acct.substring(Math.max(0, acct.length() - 4))).trim());
                }
                if (k.role() != null) {
                    List<Login> ls = name.isEmpty() ? List.of() : logins.getOrDefault(key(k.role(), name), List.of());
                    LocalDateTime last = ls.stream().map(Login::lastSignIn).filter(Objects::nonNull).max(Comparator.naturalOrder()).orElse(null);
                    String portal;
                    if (ls.isEmpty()) portal = "No login";
                    else if (last == null) portal = "Never signed in";
                    else if (ls.stream().allMatch(Login::setupPending)) portal = "Setup not finished";
                    else portal = "Active";
                    if (!ls.isEmpty()) withLogin++;
                    if (last != null) signedIn++;
                    out.put("portal", portal);
                    out.put("portal_login", String.join(", ", ls.stream().map(Login::username).toList()));
                    out.put("last_sign_in", last == null ? "" : last.toLocalDate().toString());
                }
                out.put("notes", str(src, "notes"));
                rows.add(out);
            }
            rows.sort(Comparator.comparing(m -> String.valueOf(m.get(k.nameKey())).toLowerCase(Locale.ROOT)));
            tables.add(table(k.title() + " (" + total + ")", cols, rows, null));

            summary.add(k.title());
            StringBuilder s = new StringBuilder(total + " in all");
            if (k.role() != null) s.append(" · ").append(withLogin).append(" with a login · ").append(signedIn).append(" signed in");
            else s.append(" · no portal");
            if (k.bankName() != null) s.append(" · ").append(withBank).append(" with bank details");
            summary.add(s.toString());
            summary.add("text");
        }
        blocks(r).add(kv("Summary", summary.toArray()));
        blocks(r).addAll(tables);
        return r;
    }
}
