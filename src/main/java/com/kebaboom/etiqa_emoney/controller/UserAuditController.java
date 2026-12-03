package com.kebaboom.etiqa_emoney.controller;

import jakarta.servlet.http.HttpSession;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;

@Controller
public class UserAuditController {

    private static final DateTimeFormatter LOG_TIME_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    // --- MODEL 1: USER & ROLE PROFILE ---
    public static class UserProfile {
        public String userId;
        public String fullName;
        public String email;
        public String phone;
        public String icNumber;
        public String roleName;      // CUSTOMER, OFFICER, ADMIN, AUDITOR
        public String permissions;   // Comma-separated capabilities
        public String status;        // ACTIVE, SUSPENDED
        public String createdAt;

        public UserProfile(String userId, String fullName, String email, String phone, String icNumber,
                           String roleName, String permissions, String status, String createdAt) {
            this.userId = userId;
            this.fullName = fullName;
            this.email = email;
            this.phone = phone;
            this.icNumber = icNumber;
            this.roleName = roleName;
            this.permissions = permissions;
            this.status = status;
            this.createdAt = createdAt;
        }
    }

    // --- MODEL 2: SYSTEM AUDIT & ACTIVITY LOG ---
    public static class SystemAuditLog {
        public String logId;
        public String timestamp;
        public String actorId;
        public String actorRole;
        public String module;        // USER_MGMT, ROLE_RBAC, AUTH, CLAIMS, DISBURSEMENT
        public String actionType;    // CREATE, UPDATE, DELETE, ROLE_CHANGE, STATUS_CHANGE, LOGIN
        public String targetEntity;
        public String description;
        public String ipAddress;

        public SystemAuditLog(String logId, String timestamp, String actorId, String actorRole,
                              String module, String actionType, String targetEntity,
                              String description, String ipAddress) {
            this.logId = logId;
            this.timestamp = timestamp;
            this.actorId = actorId;
            this.actorRole = actorRole;
            this.module = module;
            this.actionType = actionType;
            this.targetEntity = targetEntity;
            this.description = description;
            this.ipAddress = ipAddress;
        }
    }

    private final List<UserProfile> users = new ArrayList<>();
    private final List<SystemAuditLog> systemLogs = new ArrayList<>();
    private final Map<String, String> roleCatalog = new LinkedHashMap<>();

    private final AtomicInteger userSeq = new AtomicInteger(20);
    private final AtomicInteger logSeq = new AtomicInteger(1009);

    public UserAuditController() {
        // Predefined Role & Permission Definitions (RBAC)
        roleCatalog.put("CUSTOMER", "Submit Claims, View eWallet, Request Cashout, Policy Reinvestment");
        roleCatalog.put("OFFICER", "Review Claims, Trigger Disbursements, Manage Customer Profiles");
        roleCatalog.put("ADMIN", "Full System Access, User & Role CRUD, Security & Audit Governance");
        roleCatalog.put("AUDITOR", "Read-Only Access to System Audit Trails & Financial Ledgers");

        // Seed User Profiles (Aligned with Member B's USR-012, USR-018, USR-019, OFF-001, OFF-002)
        users.add(new UserProfile("USR-012", "Amalin Yuhanis", "amalin.yuhanis@student.utm.my", "011-23456789",
                "030814-01-5522", "CUSTOMER", roleCatalog.get("CUSTOMER"), "ACTIVE", "2026-11-10"));
        users.add(new UserProfile("USR-018", "Nurul Athierah", "athierah.z@gmail.com", "012-7788990",
                "030521-10-6144", "CUSTOMER", roleCatalog.get("CUSTOMER"), "ACTIVE", "2026-11-14"));
        users.add(new UserProfile("USR-019", "Hani Batrisyia", "hani.batrisyia@gmail.com", "017-4455661",
                "031102-04-8810", "CUSTOMER", roleCatalog.get("CUSTOMER"), "SUSPENDED", "2026-11-18"));
        users.add(new UserProfile("OFF-001", "Muhd Azri Arif", "azri.arif@etiqapay.com.my", "013-9001122",
                "950412-14-5101", "OFFICER", roleCatalog.get("OFFICER"), "ACTIVE", "2026-10-01"));
        users.add(new UserProfile("OFF-002", "Nur Adreena", "adreena.firdaus@etiqapay.com.my", "019-3344556",
                "960919-08-6230", "ADMIN", roleCatalog.get("ADMIN"), "ACTIVE", "2026-10-01"));

        // Seed Initial System Audit & Activity Logs (Newest First)
        systemLogs.add(new SystemAuditLog("LOG-1008", "2026-12-03 10:15:22", "OFF-001", "OFFICER",
                "CLAIMS", "UPDATE", "CLM-1006", "Moved claim CLM-1006 from SUBMITTED to UNDER_REVIEW", "10.24.18.42"));
        systemLogs.add(new SystemAuditLog("LOG-1007", "2026-12-02 16:50:11", "OFF-002", "ADMIN",
                "ROLE_RBAC", "ROLE_CHANGE", "OFF-002", "Elevated role permissions to ADMIN governance tier", "10.24.18.10"));
        systemLogs.add(new SystemAuditLog("LOG-1006", "2026-12-02 14:40:09", "OFF-002", "ADMIN",
                "CLAIMS", "UPDATE", "CLM-1005", "Requested clearer odometer photo for claim CLM-1005", "10.24.18.10"));
        systemLogs.add(new SystemAuditLog("LOG-1005", "2026-12-01 09:12:45", "OFF-001", "OFFICER",
                "USER_MGMT", "STATUS_CHANGE", "USR-019", "Suspended account USR-019 due to expired policy verification", "10.24.18.42"));
        systemLogs.add(new SystemAuditLog("LOG-1004", "2026-11-28 16:05:41", "OFF-001", "OFFICER",
                "DISBURSEMENT", "CREATE", "DSB-5001", "Queued RM 120.00 payout for approved claim CLM-1002", "10.24.18.42"));
        systemLogs.add(new SystemAuditLog("LOG-1003", "2026-11-28 08:30:00", "USR-012", "CUSTOMER",
                "AUTH", "LOGIN", "USR-012", "Customer authenticated into EtiqaPay+ portal", "175.139.88.14"));
        systemLogs.add(new SystemAuditLog("LOG-1002", "2026-11-18 11:20:33", "OFF-002", "ADMIN",
                "USER_MGMT", "CREATE", "USR-019", "Registered new policyholder profile for Hani Batrisyia", "10.24.18.10"));
        systemLogs.add(new SystemAuditLog("LOG-1001", "2026-11-10 10:00:00", "OFF-002", "ADMIN",
                "USER_MGMT", "CREATE", "USR-012", "Registered new policyholder profile for Amalin Yuhanis", "10.24.18.10"));
    }

    private String resolveActorId(HttpSession session, String normalizedRole) {
        Object stored = session != null ? session.getAttribute("currentUserId") : null;
        String id = stored instanceof String ? ((String) stored).trim().toUpperCase() : "";
        boolean isOfficerId = id.startsWith("STF") || id.startsWith("OFF");
        if ("OFFICER".equals(normalizedRole)) {
            return isOfficerId ? id : "OFF-001";
        }
        return (!id.isEmpty() && !isOfficerId) ? id : "USR-012";
    }

    private void recordLog(String actorId, String actorRole, String module, String actionType,
                           String targetEntity, String description) {
        String logId = "LOG-" + logSeq.getAndIncrement();
        String now = LocalDateTime.now().format(LOG_TIME_FMT);
        systemLogs.add(0, new SystemAuditLog(logId, now, actorId, actorRole, module, actionType,
                targetEntity, description, "127.0.0.1"));
    }

    // =========================================================================
    // MODULE 1: USER & ROLE MANAGEMENT (CRUD FOR USERS, PROFILES, ROLES)
    // =========================================================================
    @GetMapping("/users")
    public String viewUsers(@RequestParam(defaultValue = "CUSTOMER") String role,
                            @RequestParam(required = false) String roleFilter,
                            @RequestParam(required = false) String statusFilter,
                            @RequestParam(required = false) String keyword,
                            @RequestParam(required = false) String editId,
                            HttpSession session,
                            Model model) {
        String normalizedRole = "OFFICER".equalsIgnoreCase(role) ? "OFFICER" : "CUSTOMER";
        String currentUserId = resolveActorId(session, normalizedRole);

        String cleanRoleFilter = (roleFilter == null || roleFilter.isBlank()) ? "ALL" : roleFilter.trim().toUpperCase();
        String cleanStatusFilter = (statusFilter == null || statusFilter.isBlank()) ? "ALL" : statusFilter.trim().toUpperCase();
        String cleanKeyword = (keyword == null) ? "" : keyword.trim().toLowerCase();

        // Filter user list for Officer directory
        List<UserProfile> filteredUsers = users.stream()
                .filter(u -> "ALL".equals(cleanRoleFilter) || cleanRoleFilter.equals(u.roleName))
                .filter(u -> "ALL".equals(cleanStatusFilter) || cleanStatusFilter.equals(u.status))
                .filter(u -> cleanKeyword.isEmpty()
                        || u.userId.toLowerCase().contains(cleanKeyword)
                        || u.fullName.toLowerCase().contains(cleanKeyword)
                        || u.email.toLowerCase().contains(cleanKeyword))
                .toList();

        // Find current customer profile for self-service view
        UserProfile myProfile = users.stream()
                .filter(u -> u.userId.equalsIgnoreCase(currentUserId))
                .findFirst()
                .orElse(users.get(0));

        // Find user being edited (if editId query param is provided)
        UserProfile editingUser = null;
        if (editId != null && !editId.isBlank()) {
            editingUser = users.stream()
                    .filter(u -> u.userId.equalsIgnoreCase(editId.trim()))
                    .findFirst()
                    .orElse(null);
        }

        long activeCount = users.stream().filter(u -> "ACTIVE".equals(u.status)).count();
        long staffCount = users.stream().filter(u -> !"CUSTOMER".equals(u.roleName)).count();

        model.addAttribute("role", normalizedRole);
        model.addAttribute("currentUserId", currentUserId);
        model.addAttribute("users", filteredUsers);
        model.addAttribute("myProfile", myProfile);
        model.addAttribute("editingUser", editingUser);
        model.addAttribute("roleCatalog", roleCatalog);
        model.addAttribute("roleFilter", cleanRoleFilter);
        model.addAttribute("statusFilter", cleanStatusFilter);
        model.addAttribute("keyword", keyword != null ? keyword : "");
        model.addAttribute("totalUsers", users.size());
        model.addAttribute("activeUsers", activeCount);
        model.addAttribute("staffUsers", staffCount);

        return "users";
    }

    // CREATE or UPDATE User Profile & Role
    @PostMapping("/users/save")
    public String saveUser(@RequestParam(required = false) String userId,
                           @RequestParam String fullName,
                           @RequestParam String email,
                           @RequestParam String phone,
                           @RequestParam String icNumber,
                           @RequestParam(defaultValue = "CUSTOMER") String userRole,
                           @RequestParam(defaultValue = "ACTIVE") String status,
                           @RequestParam(defaultValue = "OFFICER") String portalRole,
                           HttpSession session,
                           RedirectAttributes redirectAttributes) {
        String normalizedPortal = "OFFICER".equalsIgnoreCase(portalRole) ? "OFFICER" : "CUSTOMER";
        String actorId = resolveActorId(session, normalizedPortal);

        String cleanName = fullName.trim();
        String cleanEmail = email.trim();
        String cleanPhone = phone.trim();
        String cleanIc = icNumber.trim();
        String cleanRole = roleCatalog.containsKey(userRole.toUpperCase()) ? userRole.toUpperCase() : "CUSTOMER";
        String cleanStatus = "SUSPENDED".equalsIgnoreCase(status) ? "SUSPENDED" : "ACTIVE";
        String assignedPermissions = roleCatalog.get(cleanRole);

        if (userId != null && !userId.isBlank()) {
            // UPDATE existing user
            for (UserProfile u : users) {
                if (u.userId.equalsIgnoreCase(userId.trim())) {
                    String oldRole = u.roleName;
                    String oldStatus = u.status;

                    u.fullName = cleanName;
                    u.email = cleanEmail;
                    u.phone = cleanPhone;
                    u.icNumber = cleanIc;
                    u.roleName = cleanRole;
                    u.permissions = assignedPermissions;
                    u.status = cleanStatus;

                    if (!oldRole.equals(cleanRole)) {
                        recordLog(actorId, normalizedPortal, "ROLE_RBAC", "ROLE_CHANGE", u.userId,
                                "Changed role for " + u.fullName + " (" + u.userId + ") from " + oldRole + " to " + cleanRole);
                    } else if (!oldStatus.equals(cleanStatus)) {
                        recordLog(actorId, normalizedPortal, "USER_MGMT", "STATUS_CHANGE", u.userId,
                                "Updated account status for " + u.userId + " from " + oldStatus + " to " + cleanStatus);
                    } else {
                        recordLog(actorId, normalizedPortal, "USER_MGMT", "UPDATE", u.userId,
                                "Updated profile contact details for " + u.fullName + " (" + u.userId + ")");
                    }

                    redirectAttributes.addFlashAttribute("flashMessage", "Profile " + u.userId + " updated successfully.");
                    return "redirect:/users?role=" + normalizedPortal;
                }
            }
        }

        // CREATE new user
        String prefix = "CUSTOMER".equals(cleanRole) ? "USR-0" : "OFF-0";
        String newId = prefix + userSeq.getAndIncrement();
        users.add(0, new UserProfile(newId, cleanName, cleanEmail, cleanPhone, cleanIc,
                cleanRole, assignedPermissions, cleanStatus, LocalDate.now().toString()));

        recordLog(actorId, normalizedPortal, "USER_MGMT", "CREATE", newId,
                "Created new " + cleanRole + " profile for " + cleanName + " (" + newId + ")");

        redirectAttributes.addFlashAttribute("flashMessage", "New user " + newId + " (" + cleanName + ") created.");
        return "redirect:/users?role=" + normalizedPortal;
    }

    // QUICK ROLE ASSIGNMENT
    @PostMapping("/users/assign-role")
    public String assignRole(@RequestParam String userId,
                             @RequestParam String newRole,
                             HttpSession session,
                             RedirectAttributes redirectAttributes) {
        String actorId = resolveActorId(session, "OFFICER");
        String targetRole = roleCatalog.containsKey(newRole.toUpperCase()) ? newRole.toUpperCase() : "CUSTOMER";

        for (UserProfile u : users) {
            if (u.userId.equalsIgnoreCase(userId)) {
                String oldRole = u.roleName;
                u.roleName = targetRole;
                u.permissions = roleCatalog.get(targetRole);
                recordLog(actorId, "OFFICER", "ROLE_RBAC", "ROLE_CHANGE", u.userId,
                        "Reassigned role for " + u.userId + " from " + oldRole + " to " + targetRole);
                redirectAttributes.addFlashAttribute("flashMessage", "Role for " + u.userId + " updated to " + targetRole + ".");
                break;
            }
        }
        return "redirect:/users?role=OFFICER";
    }

    // TOGGLE ACTIVE / SUSPENDED STATUS
    @PostMapping("/users/toggle-status")
    public String toggleUserStatus(@RequestParam String userId,
                                   HttpSession session,
                                   RedirectAttributes redirectAttributes) {
        String actorId = resolveActorId(session, "OFFICER");
        for (UserProfile u : users) {
            if (u.userId.equalsIgnoreCase(userId)) {
                String oldStatus = u.status;
                u.status = "ACTIVE".equals(u.status) ? "SUSPENDED" : "ACTIVE";
                recordLog(actorId, "OFFICER", "USER_MGMT", "STATUS_CHANGE", u.userId,
                        "Changed status of " + u.userId + " from " + oldStatus + " to " + u.status);
                redirectAttributes.addFlashAttribute("flashMessage", "Account " + u.userId + " is now " + u.status + ".");
                break;
            }
        }
        return "redirect:/users?role=OFFICER";
    }

    // DELETE USER PROFILE
    @PostMapping("/users/delete")
    public String deleteUser(@RequestParam String userId,
                             HttpSession session,
                             RedirectAttributes redirectAttributes) {
        String actorId = resolveActorId(session, "OFFICER");
        Iterator<UserProfile> iterator = users.iterator();
        while (iterator.hasNext()) {
            UserProfile u = iterator.next();
            if (u.userId.equalsIgnoreCase(userId)) {
                iterator.remove();
                recordLog(actorId, "OFFICER", "USER_MGMT", "DELETE", u.userId,
                        "Deleted user account " + u.fullName + " (" + u.userId + ")");
                redirectAttributes.addFlashAttribute("flashMessage", "User " + u.userId + " deleted.");
                break;
            }
        }
        return "redirect:/users?role=OFFICER";
    }

    // =========================================================================
    // MODULE 2: SYSTEM AUDIT & ACTIVITY LOGS (LOG VIEWER & FILTER ENGINE)
    // =========================================================================
    @GetMapping("/audit")
    public String viewAuditLogs(@RequestParam(defaultValue = "OFFICER") String role,
                                @RequestParam(required = false) String module,
                                @RequestParam(required = false) String actionType,
                                @RequestParam(required = false) String actorRole,
                                @RequestParam(required = false) String date,
                                @RequestParam(required = false) String keyword,
                                HttpSession session,
                                Model model) {
        String normalizedRole = "OFFICER".equalsIgnoreCase(role) ? "OFFICER" : "CUSTOMER";
        String currentUserId = resolveActorId(session, normalizedRole);

        String cleanModule = (module == null || module.isBlank()) ? "ALL" : module.trim().toUpperCase();
        String cleanAction = (actionType == null || actionType.isBlank()) ? "ALL" : actionType.trim().toUpperCase();
        String cleanActorRole = (actorRole == null || actorRole.isBlank()) ? "ALL" : actorRole.trim().toUpperCase();
        String cleanDate = (date == null) ? "" : date.trim();
        String cleanKeyword = (keyword == null) ? "" : keyword.trim().toLowerCase();

        // Customers only see their own activity logs; Officers/Admins see all system logs
        List<SystemAuditLog> basePool = "CUSTOMER".equals(normalizedRole)
                ? systemLogs.stream()
                    .filter(l -> l.actorId.equalsIgnoreCase(currentUserId) || l.targetEntity.equalsIgnoreCase(currentUserId))
                    .toList()
                : systemLogs;

        // Multi-criteria Filter Engine
        List<SystemAuditLog> filteredLogs = basePool.stream()
                .filter(l -> "ALL".equals(cleanModule) || cleanModule.equals(l.module))
                .filter(l -> "ALL".equals(cleanAction) || cleanAction.equals(l.actionType))
                .filter(l -> "ALL".equals(cleanActorRole) || cleanActorRole.equals(l.actorRole))
                .filter(l -> cleanDate.isEmpty() || l.timestamp.startsWith(cleanDate))
                .filter(l -> cleanKeyword.isEmpty()
                        || l.logId.toLowerCase().contains(cleanKeyword)
                        || l.actorId.toLowerCase().contains(cleanKeyword)
                        || l.targetEntity.toLowerCase().contains(cleanKeyword)
                        || l.description.toLowerCase().contains(cleanKeyword))
                .toList();

        long securityEvents = basePool.stream()
                .filter(l -> "ROLE_RBAC".equals(l.module) || "AUTH".equals(l.module) || "STATUS_CHANGE".equals(l.actionType))
                .count();

        model.addAttribute("role", normalizedRole);
        model.addAttribute("currentUserId", currentUserId);
        model.addAttribute("logs", filteredLogs);
        model.addAttribute("totalLogs", basePool.size());
        model.addAttribute("matchedLogs", filteredLogs.size());
        model.addAttribute("securityEvents", securityEvents);

        // Preserve active filter state
        model.addAttribute("selectedModule", cleanModule);
        model.addAttribute("selectedAction", cleanAction);
        model.addAttribute("selectedActorRole", cleanActorRole);
        model.addAttribute("selectedDate", cleanDate);
        model.addAttribute("keyword", keyword != null ? keyword : "");

        return "audit";
    }
}