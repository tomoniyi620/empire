package com.empire.investments.ops;

import com.empire.investments.model.User;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Who may see and change which sheet. Department rules come from the department
 * workbooks: the "TYPE IN THESE TABS" list on each Start_Here tab is what a
 * department may edit; every other tab in its workbook is read-only for it.
 * Admins and Super Admins see and edit everything.
 */
@Component
public class OpsAccess {

    /** Tabs the Accounts and Audit department also gets when an admin turns its payroll duty on (settings). */
    static final List<String> PAYROLL_VIEW = List.of("Employees", "Payroll", "Auto_Employees", "Auto_Payroll");
    static final List<String> PAYROLL_EDIT = List.of("Payroll", "Auto_Payroll");

    private final OpsSchema schema;
    private final OpsRecordRepository repo;
    private final ObjectMapper mapper;

    public OpsAccess(OpsSchema schema, OpsRecordRepository repo, ObjectMapper mapper) {
        this.schema = schema;
        this.repo = repo;
        this.mapper = mapper;
    }

    /** A staff member of the Accounts and Audit department. */
    public boolean isAccounts(User user) {
        return user != null && user.getRole() == User.Role.STAFF && user.hasDepartment(User.Department.ACCOUNTS);
    }

    /** True when admins have handed payroll to the Accounts and Audit department (setting "accountsPayroll"). */
    public boolean accountsPayroll() {
        String v = schema.defaultSettings().path("accountsPayroll").asText("No");
        var saved = repo.findBySheetAndRecordKey(OpsService.SETTINGS_SHEET, OpsService.SETTINGS_KEY);
        if (saved.isPresent()) {
            try {
                JsonNode s = mapper.readTree(saved.get().getDataJson());
                if (s.has("accountsPayroll")) v = s.get("accountsPayroll").asText("No");
            } catch (Exception ignored) {
            }
        }
        return "Yes".equalsIgnoreCase(v.trim());
    }

    static final List<String> MANAGER_TABS = List.of("Payments", "Shutdown_Boxes");

    public boolean isAdmin(User user) {
        return user != null && (user.getRole() == User.Role.ADMIN || user.getRole() == User.Role.SUPER_ADMIN);
    }

    public Set<String> viewable(User user) {
        if (isAdmin(user)) return new LinkedHashSet<>(schema.sheetNames());
        return deptList(user, "view");
    }

    public Set<String> editable(User user) {
        if (isAdmin(user)) return new LinkedHashSet<>(schema.sheetNames());
        return deptList(user, "edit");
    }

    public boolean canView(User user, String sheet) { return viewable(user).contains(sheet); }

    public boolean canEdit(User user, String sheet) { return editable(user).contains(sheet); }

    /** Deleting rows is kept to admins, as in the workbooks ("do not delete rows"). */
    public boolean canDelete(User user, String sheet) {
        // a payment is deleted only by a super admin (e.g. a test payment); everyone else rejects or reverses it
        if ("Payments".equals(sheet)) return user != null && user.getRole() == User.Role.SUPER_ADMIN;
        return isAdmin(user);
    }

    private Set<String> deptList(User user, String which) {
        if (user == null || user.getRole() != User.Role.STAFF || user.departments().isEmpty()) return Collections.emptySet();
        // a staff member in several departments (or both businesses) has the access of all of them
        Set<String> out = new LinkedHashSet<>();
        for (User.Department dept : user.departments()) {
            JsonNode d = schema.departments().get(dept.name());
            if (d != null) for (JsonNode n : d.get(which)) out.add(n.asText());
        }
        if (user.hasDepartment(User.Department.ACCOUNTS) && accountsPayroll())
            out.addAll("edit".equals(which) ? PAYROLL_EDIT : PAYROLL_VIEW);
        // managers approve payments and power-on overrides, so they open and change those tabs in any department
        if (user.manages()) out.addAll(MANAGER_TABS);
        return out;
    }
}
