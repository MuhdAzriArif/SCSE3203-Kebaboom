package com.kebaboom.etiqa_emoney.controller;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import com.kebaboom.etiqa_emoney.service.EWalletService;

import jakarta.servlet.http.HttpSession;

@Controller
public class ReinvestmentController {
    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    public static class Policy {
        public String policyId, name, category, coverage, term, description, status;
        public double amount;

        public Policy(String policyId, String name, String category, String coverage, String term, double amount, String description, String status) {
            this.policyId = policyId;
            this.name = name;
            this.category = category;
            this.coverage = coverage;
            this.term = term;
            this.amount = amount;
            this.description = description;
            this.status = status;
        }
    }

    public static class ReinvestmentTx {
        public String reinvestmentTxId, userId, policyId, timestamp, status;
        public double amount;

        public ReinvestmentTx(String reinvestmentTxId, String userId, String policyId, double amount, String timestamp, String status) {
            this.reinvestmentTxId = reinvestmentTxId;
            this.userId = userId;
            this.policyId = policyId;
            this.amount = amount;
            this.timestamp = timestamp;
            this.status = status;
        }
    }
    
    public static class Enrollment {
        public String enrollmentId, userId, policyId, policyName, reinvestmentTxId, status, enrolledAt;

        public Enrollment(String enrollmentId, String userId, String policyId, String policyName, String reinvestmentTxId, String status, String enrolledAt) {
            this.enrollmentId = enrollmentId;
            this.userId = userId;
            this.policyId = policyId;
            this.policyName = policyName;
            this.reinvestmentTxId = reinvestmentTxId;
            this.status = status;
            this.enrolledAt = enrolledAt;
        }
    }

    private final EWalletService eWalletService;
    private final List<Policy> policies = new ArrayList<>();
    private final List<ReinvestmentTx> transactions = new CopyOnWriteArrayList<>();
    private final List<Enrollment> enrollments = new CopyOnWriteArrayList<>();
    private final Set<String> processedTxIds = ConcurrentHashMap.newKeySet();
    private final List<String> categoryNames = new ArrayList<>(List.of("Health", "Life", "Critical Illness", "Savings"));

    public ReinvestmentController(EWalletService eWalletService) {
        this.eWalletService = eWalletService;
        policies.add(new Policy("POL-201", "Health Basic", "Health", "Inpatient up to RM 50,000", "1 year", 200.00, "Annual hospital coverage.", "Active"));
        policies.add(new Policy("POL-202", "Life Saver", "Life", "Death benefit RM 100,000", "10 years", 500.00, "Term life cover.", "Active"));
        policies.add(new Policy("POL-203", "Critical Illness Shield", "Critical Illness", "Lump sum RM 80,000", "5 years", 1200.00, "Covers major illnesses.", "Active"));
        policies.add(new Policy("POL-204", "Savings Plus", "Savings", "Maturity RM 5,000", "3 years", 300.00, "Draft offering.", "Draft"));
        policies.add(new Policy("POL-205", "Legacy Medical", "Health", "Outpatient RM 2,000", "1 year", 150.00, "No longer offered.", "Disabled"));
    }

    private String resolveUserId(HttpSession session, String normalizedRole) {
        Object stored = session != null ? session.getAttribute("currentUserId") : null;
        String id = stored instanceof String ? ((String) stored).trim().toUpperCase() : "";
        boolean isOfficerId = id.startsWith("STF") || id.startsWith("OFF");
        if ("OFFICER".equals(normalizedRole)) {
            return isOfficerId ? id : "OFF-001";
        }
        return (!id.isEmpty() && !isOfficerId) ? id : "USR-012";
    }

    //VIEW POLICIES FOR CUSTOMER & OFFICER
    @GetMapping("/reinvest")
    public String catalog(@RequestParam(defaultValue = "CUSTOMER") String role,
                            @RequestParam(defaultValue = "ALL") String category,
                            @RequestParam(defaultValue = "ALL") String status,
                            @RequestParam(defaultValue = "") String q,
                            @RequestParam(required = false) String policyId,
                            HttpSession session,
                            Model model) {
        String normalizedRole = "OFFICER".equalsIgnoreCase(role) ? "OFFICER" : "CUSTOMER";
        String currentUserId = resolveUserId(session, normalizedRole);
        String selected = (category == null || category.isBlank()) ? "ALL" : category.trim();
        String selectedStatus = (status == null || status.isBlank()) ? "ALL" : status.trim();
        String query = q == null ? "" : q.trim();

        List<Policy> visible = policies.stream()
                                .filter(p -> "OFFICER".equals(normalizedRole) || "Active".equals(p.status))
                                .filter(p -> !"OFFICER".equals(normalizedRole) || "ALL".equalsIgnoreCase(selectedStatus) || p.status.equalsIgnoreCase(selectedStatus))
                                .filter(p -> "ALL".equalsIgnoreCase(selected) || p.category.equalsIgnoreCase(selected))
                                .filter(p -> query.isEmpty() || p.name.toLowerCase().contains(query.toLowerCase()) || p.policyId.toLowerCase().contains(query.toLowerCase()))
                                .toList();
        Policy selectedPolicy = visible.stream()
                                .filter(p -> p.policyId.equals(policyId))
                                .findFirst()
                                .orElse(null);
        
        if (!"OFFICER".equals(normalizedRole) && selectedPolicy != null && !"Active".equals(selectedPolicy.status)) {
            selectedPolicy = null;
        }

        model.addAttribute("role", normalizedRole);
        model.addAttribute("currentUserId", currentUserId);
        model.addAttribute("policies", visible);
        model.addAttribute("categories", policies.stream()
                                        .filter(p -> "Active".equals(p.status))
                                        .map(p -> p.category).distinct().toList());
        model.addAttribute("selectedCategory", selected);
        model.addAttribute("selectedPolicy", selectedPolicy);

        //customer only view
        if ("CUSTOMER".equals(normalizedRole)) {
            var wallet = eWalletService.getOrCreateWallet(currentUserId);
            model.addAttribute("wallet", wallet);
            model.addAttribute("checkoutTxId", "RNV-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase());

            if (selectedPolicy != null) {
                double shortfall = Math.max(0, selectedPolicy.amount - wallet.balance);
                model.addAttribute("shortfall", shortfall);
                model.addAttribute("canPurchase", shortfall == 0);
            }

            model.addAttribute("myPolicies", enrollments.stream().filter(e -> e.userId.equalsIgnoreCase(currentUserId)).toList());
            model.addAttribute("myTransactions", transactions.stream().filter(t -> t.userId.equalsIgnoreCase(currentUserId)).toList());
        }
        return "reinvestment";
    }

    //POSTMAPPING FOR CUSTOMER
    @PostMapping("/reinvest/checkout")
    public String checkout(@RequestParam String policyId,
                           @RequestParam String reinvestmentTxId,
                           HttpSession session,
                           RedirectAttributes redirectAttributes) {

        String userId = resolveUserId(session, "CUSTOMER");
        Policy policy = policies.stream()
                .filter(p -> p.policyId.equals(policyId) && "Active".equals(p.status))
                .findFirst()
                .orElse(null);

        //error handling
        if (policy == null) {
            redirectAttributes.addFlashAttribute("flashType", "error");
            redirectAttributes.addFlashAttribute("flashMessage", "That policy is not available in the catalog.");
            return "redirect:/reinvest?role=CUSTOMER";
        }
        if (processedTxIds.contains(reinvestmentTxId)) {
            redirectAttributes.addFlashAttribute("flashMessage", "Transaction " + reinvestmentTxId + " was already processed.");
            return "redirect:/reinvest?role=CUSTOMER";
        }

        var wallet = eWalletService.getOrCreateWallet(userId);
        if (wallet.balance < policy.amount) {
            double shortfall = policy.amount - wallet.balance;
            redirectAttributes.addFlashAttribute("flashType", "error");
            redirectAttributes.addFlashAttribute("flashMessage", "Checkout blocked. Available RM " + String.format("%.2f", wallet.balance)
                                                                    + ", policy RM " + String.format("%.2f", policy.amount)
                                                                    + ", shortfall RM " + String.format("%.2f", shortfall) + ".");
            return "redirect:/reinvest?role=CUSTOMER&policyId=" + policy.policyId;
        }

        String now = LocalDateTime.now().format(TIME_FMT);
        wallet.balance -= policy.amount;
        wallet.updatedAt = now;
        processedTxIds.add(reinvestmentTxId);

        try {
            enrollments.add(0, new Enrollment("ENR-" + (1000 + enrollments.size() + 1), userId, policy.policyId, policy.name, reinvestmentTxId, "Active", now));
            transactions.add(0, new ReinvestmentTx(reinvestmentTxId, userId, policy.policyId, policy.amount, now, "Completed"));
            redirectAttributes.addFlashAttribute("flashMessage", "Reinvestment " + reinvestmentTxId + " completed. RM "
                                                                    + String.format("%.2f", policy.amount) + " deducted. "
                                                                    + policy.name + " is now active.");
            return "redirect:/reinvest?role=CUSTOMER";

        } catch (RuntimeException ex) {
            wallet.balance += policy.amount;
            wallet.updatedAt = LocalDateTime.now().format(TIME_FMT);
            transactions.add(0, new ReinvestmentTx(reinvestmentTxId, userId, policy.policyId, policy.amount, now, "Reconciliation"));
            redirectAttributes.addFlashAttribute("flashType", "error");
            redirectAttributes.addFlashAttribute("flashMessage", "Reinvestment failed. RM " + String.format("%.2f", policy.amount)
                                                                    + " was returned. Transaction " + reinvestmentTxId + " is flagged for reconciliation.");
            return "redirect:/reinvest?role=CUSTOMER&policyId=" + policy.policyId;
        }
    }

    //POSTMAPPING FOR OFFICER

    //create new category
    @PostMapping("reinvest/categories")
    public String addCategory(@RequestParam String categoryName, RedirectAttributes redirectAttributes) {
        String name = categoryName == null ? "" : categoryName.trim();
        if (name.isBlank()) {
            redirectAttributes.addFlashAttribute("flashType", "error");
            redirectAttributes.addFlashAttribute("flashMessage", "Category name is required.");
            return "redirect:/reinvest?role=OFFICER";
        }
        
        boolean exists = categoryNames.stream().anyMatch(c -> c.equalsIgnoreCase(name));
        if (exists) {
            redirectAttributes.addFlashAttribute("flashType", "error");
            redirectAttributes.addFlashAttribute("flashMessage", "Category already exists.");
            return "redirect:/reinvest?role=OFFICER";
        }
        categoryNames.add(name);
        redirectAttributes.addFlashAttribute("flashMessage", "Category " + name + " created.");
        return "redirect:/reinvest?role=OFFICER";
    }

    //rename category
    @PostMapping("/reinvest/categories/rename")
    public String renameCategory(@RequestParam String oldName, @RequestParam String newName, RedirectAttributes redirectAttributes) {
        String updated = newName == null ? "" : newName.trim();
        int index = -1;
        for (int i = 0; i < categoryNames.size(); i++) {
            if (categoryNames.get(i).equalsIgnoreCase(oldName)) {
                index = i;
                break;
            }
        }
        if (index < 0 || updated.isBlank()) {
            redirectAttributes.addFlashAttribute("flashType", "error");
            redirectAttributes.addFlashAttribute("flashMessage", "Choose a category and enter a new name.");
            return "redirect:/reinvest?role=OFFICER";
        }

        categoryNames.set(index, updated);
        for (Policy policy : policies) {
            if (policy.category.equalsIgnoreCase(oldName)) {
                policy.category = updated;
            }
        }
        redirectAttributes.addFlashAttribute("flashMessage", "Category renamed to " + updated + ".");
        return "redirect:/reinvest?role=OFFICER";
    }

    private String normalizeStatus(String status) {
        if ("Active".equalsIgnoreCase(status)) return "Active";
        if ("Draft".equalsIgnoreCase(status)) return "Draft";
        if ("Disabled".equalsIgnoreCase(status)) return "Disabled";
        return null;
    }

    //create new policy
    @PostMapping("/reinvest/policies")
    public String createPolicy(@RequestParam String name,
                                @RequestParam String category,
                                @RequestParam double amount,
                                @RequestParam String coverage,
                                @RequestParam String term,
                                @RequestParam String description,
                                @RequestParam String status,
                                RedirectAttributes redirectAttributes) {
        String policyStatus = normalizeStatus(status);

        if (name == null || name.isBlank() || coverage == null || coverage.isBlank() || term == null || term.isBlank() || amount <= 0 || policyStatus == null) {
            redirectAttributes.addFlashAttribute("flashType", "error");
            redirectAttributes.addFlashAttribute("flashMessage", "Title, category, amount, coverage, term, and status are required.");
            return "redirect:/reinvest?role=OFFICER";
        }

        String policyId = "POL-" + (201 + policies.size());
        policies.add(new Policy(policyId, name.trim(), category.trim(), coverage.trim(), term.trim(), amount,
                                description == null ? "" : description.trim(), policyStatus));
        redirectAttributes.addFlashAttribute("flashMessage", "Policy " + policyId + " created as " + policyStatus + ".");
        return "redirect:/reinvest?role=OFFICER&policyId=" + policyId;
    }

    //edit policy
    @PostMapping("/reinvest/policies/update")
    public String updatePolicy(@RequestParam String policyId,
                           @RequestParam String name,
                           @RequestParam String category,
                           @RequestParam double amount,
                           @RequestParam String coverage,
                           @RequestParam String term,
                           @RequestParam String description,
                           @RequestParam String status,
                           RedirectAttributes redirectAttributes) {
        Policy policy = policies.stream().filter(p -> p.policyId.equals(policyId)).findFirst().orElse(null);
        String policyStatus = normalizeStatus(status);
        if (policy == null || name == null || name.isBlank() || amount <= 0 || policyStatus == null) {
            redirectAttributes.addFlashAttribute("flashType", "error");
            redirectAttributes.addFlashAttribute("flashMessage", "Policy could not be updated.");
            return "redirect:/reinvest?role=OFFICER";
        }
        policy.name = name.trim();
        policy.category = category.trim();
        policy.amount = amount;
        policy.coverage = coverage.trim();
        policy.term = term.trim();
        policy.description = description == null ? "" : description.trim();
        policy.status = policyStatus;
        redirectAttributes.addFlashAttribute("flashMessage", policy.policyId + " updated. Status is " + policy.status + ".");
        return "redirect:/reinvest?role=OFFICER&policyId=" + policy.policyId;
    }

    //disable policy
    @PostMapping("/reinvest/policies/disable")
    public String disablePolicy(@RequestParam String policyId, RedirectAttributes redirectAttributes) {
        Policy policy = policies.stream().filter(p -> p.policyId.equals(policyId)).findFirst().orElse(null);
        if (policy == null) {
            redirectAttributes.addFlashAttribute("flashType", "error");
            redirectAttributes.addFlashAttribute("flashMessage", "Policy not found.");
            return "redirect:/reinvest?role=OFFICER";
        }

        policy.status = "Disabled";
        redirectAttributes.addFlashAttribute("flashMessage", policy.policyId + " is Disabled and hidden from the customer catalog.");
        return "redirect:/reinvest?role=OFFICER&policyId=" + policy.policyId;
    }
}