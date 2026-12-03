package com.kebaboom.etiqa_emoney.controller;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;

@Controller
public class ClaimsDisbursementController {

    // Simple inner classes (or separate model files) for Phase 1 front-end demo
    public static class Claim {
        public String claimId, userId, policyNumber, payoutType, description, status, submittedDate;
        public double amount;
        public List<String> attachments;

        public Claim(String claimId, String userId, String policyNumber, String payoutType, double amount,
                     String description, List<String> attachments, String status, String submittedDate) {
            this.claimId = claimId; this.userId = userId; this.policyNumber = policyNumber;
            this.payoutType = payoutType; this.amount = amount;
            this.description = description != null ? description : "";
            this.attachments = attachments != null ? new ArrayList<>(attachments) : new ArrayList<>();
            this.status = status; this.submittedDate = submittedDate;
        }
    }

    public static class Disbursement {
        public String disbursementId, claimId, userId, payoutType, payoutStatus, processedAt;
        public double amount;

        public Disbursement(String disbursementId, String claimId, String userId, String payoutType, double amount, String payoutStatus, String processedAt) {
            this.disbursementId = disbursementId; this.claimId = claimId; this.userId = userId;
            this.payoutType = payoutType; this.amount = amount; this.payoutStatus = payoutStatus; this.processedAt = processedAt;
        }
    }

    private final List<Claim> claims = new ArrayList<>();
    private final List<Disbursement> disbursements = new ArrayList<>();
    private final AtomicInteger claimSeq = new AtomicInteger(1006);
    private final AtomicInteger disbursementSeq = new AtomicInteger(5002);

    public ClaimsDisbursementController() {
        // Seed dummy data so tables look realistic on startup
        claims.add(new Claim("CLM-1001", "USR-012", "ETQ-LIFE-8821", "Policy Claim", 450.00,
                "Outpatient clinic consultation and prescribed medication.", List.of("clinic_receipt.pdf"), "SUBMITTED", "2026-12-01"));
        claims.add(new Claim("CLM-1002", "USR-012", "ETQ-MTR-4410", "Driving Less Cashback", 120.00,
                "Monthly low-mileage rebate for November odometer reading.", List.of("odometer_nov.jpg"), "APPROVED", "2026-11-28"));
        claims.add(new Claim("CLM-1003", "USR-019", "ETQ-TAK-9902", "Surplus Sharing", 300.00,
                "Annual Takaful surplus payout request.", List.of("policy_statement.pdf"), "REJECTED", "2026-11-25"));
        claims.add(new Claim("CLM-1004", "USR-012", "ETQ-MED-2044", "Policy Claim", 0.00,
                "", List.of(), "DRAFT", null));
        claims.add(new Claim("CLM-1005", "USR-012", "ETQ-MTR-5512", "Driving Less Cashback", 85.00,
                "Quarterly mileage rebate — needs clearer odometer photo.", List.of("odometer_blurry.jpg"), "CHANGES_REQUESTED", "2026-12-02"));

        disbursements.add(new Disbursement("DSB-5001", "CLM-1002", "USR-012", "Driving Less Cashback", 120.00, "READY", null));
    }

    @GetMapping({"/", "/login"})
    public String home(@RequestParam(defaultValue = "CUSTOMER") String role, Model model) {
        String normalizedRole = "OFFICER".equalsIgnoreCase(role) ? "OFFICER" : "CUSTOMER";
        model.addAttribute("selectedRole", normalizedRole);
        return "index";
    }

    @PostMapping("/login")
    public String login(@RequestParam(required = false) String role,
                        @RequestParam(required = false) String identifier) {
        String id = identifier != null ? identifier.trim().toUpperCase() : "";
        boolean isOfficer = "OFFICER".equalsIgnoreCase(role) || id.startsWith("STF") || id.startsWith("OFF");
        return "redirect:/claims?role=" + (isOfficer ? "OFFICER" : "CUSTOMER");
    }

    // --- MODULE 3: CLAIMS ---
    @GetMapping("/claims")
    public String viewClaims(@RequestParam(defaultValue = "CUSTOMER") String role, Model model) {
        String normalizedRole = "OFFICER".equalsIgnoreCase(role) ? "OFFICER" : "CUSTOMER";
        List<Claim> visibleClaims = "OFFICER".equals(normalizedRole)
                ? claims.stream().filter(c -> !"DRAFT".equals(c.status)).toList()
                : claims;
        model.addAttribute("role", normalizedRole);
        model.addAttribute("claims", visibleClaims);
        return "claims";
    }

    @PostMapping("/claims/save")
    public String saveClaim(@RequestParam(required = false) String claimId,
                            @RequestParam(required = false) String policyNumber,
                            @RequestParam(required = false) String payoutType,
                            @RequestParam(required = false) Double amount,
                            @RequestParam(required = false) String description,
                            @RequestParam(required = false) MultipartFile[] attachments,
                            @RequestParam(defaultValue = "SUBMIT") String action,
                            RedirectAttributes redirectAttributes) {
        boolean isDraft = "DRAFT".equalsIgnoreCase(action);
        String cleanPolicy = policyNumber != null ? policyNumber.trim() : "";
        String cleanType = (payoutType != null && !payoutType.isBlank()) ? payoutType : "Policy Claim";
        String cleanDesc = description != null ? description.trim() : "";
        double safeAmount = amount != null ? amount : 0.0;

        List<String> uploadedNames = new ArrayList<>();
        if (attachments != null) {
            for (MultipartFile file : attachments) {
                if (file != null && !file.isEmpty() && file.getOriginalFilename() != null) {
                    String name = file.getOriginalFilename().replaceAll(".*[/\\\\]", "").trim();
                    if (!name.isEmpty()) {
                        uploadedNames.add(name);
                    }
                }
            }
        }

        if (!isDraft && (cleanPolicy.isEmpty() || safeAmount <= 0 || cleanDesc.isEmpty())) {
            redirectAttributes.addFlashAttribute("flashType", "error");
            redirectAttributes.addFlashAttribute("flashMessage", "Please fill in policy number, amount (> RM 0.00), and description to submit, or save as Draft.");
            return "redirect:/claims?role=CUSTOMER";
        }

        String targetStatus = isDraft ? "DRAFT" : "SUBMITTED";
        String submittedDate = isDraft ? null : LocalDate.now().toString();

        if (claimId != null && !claimId.isEmpty()) {
            // Edit allowed only while status is DRAFT or CHANGES_REQUESTED
            for (Claim c : claims) {
                if (c.claimId.equals(claimId)) {
                    boolean editable = "DRAFT".equals(c.status) || "CHANGES_REQUESTED".equals(c.status);
                    if (!editable) {
                        redirectAttributes.addFlashAttribute("flashType", "error");
                        redirectAttributes.addFlashAttribute("flashMessage", "Claim " + claimId + " is locked and can no longer be edited.");
                        return "redirect:/claims?role=CUSTOMER";
                    }
                    c.policyNumber = cleanPolicy;
                    c.payoutType = cleanType;
                    c.amount = safeAmount;
                    c.description = cleanDesc;
                    if (!uploadedNames.isEmpty()) {
                        c.attachments.addAll(uploadedNames);
                    }
                    c.status = targetStatus;
                    if (!isDraft) {
                        c.submittedDate = submittedDate;
                    }
                    redirectAttributes.addFlashAttribute("flashMessage",
                            isDraft ? "Claim " + claimId + " saved as draft." : "Claim " + claimId + " submitted for review.");
                    return "redirect:/claims?role=CUSTOMER";
                }
            }
            redirectAttributes.addFlashAttribute("flashType", "error");
            redirectAttributes.addFlashAttribute("flashMessage", "Claim " + claimId + " was not found.");
        } else {
            // Create new claim with unique claim_id
            String newId = "CLM-" + claimSeq.getAndIncrement();
            claims.add(new Claim(newId, "USR-012", cleanPolicy, cleanType, safeAmount, cleanDesc, uploadedNames, targetStatus, submittedDate));
            redirectAttributes.addFlashAttribute("flashMessage",
                    isDraft ? "Claim " + newId + " saved as draft." : "Claim " + newId + " submitted for review.");
        }
        return "redirect:/claims?role=CUSTOMER";
    }

    @PostMapping("/claims/review")
    public String reviewClaim(@RequestParam String claimId,
                              @RequestParam String decision,
                              RedirectAttributes redirectAttributes) {
        for (Claim c : claims) {
            if (c.claimId.equals(claimId)) {
                boolean reviewable = "SUBMITTED".equals(c.status) || "UNDER_REVIEW".equals(c.status);
                if (!reviewable) {
                    redirectAttributes.addFlashAttribute("flashType", "error");
                    redirectAttributes.addFlashAttribute("flashMessage", "Claim " + claimId + " cannot be reviewed in its current status.");
                    return "redirect:/claims?role=OFFICER";
                }
                if ("UNDER_REVIEW".equals(decision)) {
                    c.status = "UNDER_REVIEW";
                    redirectAttributes.addFlashAttribute("flashMessage", "Claim " + claimId + " is now Under Review (customer edits locked).");
                } else if ("CHANGES_REQUESTED".equals(decision)) {
                    c.status = "CHANGES_REQUESTED";
                    redirectAttributes.addFlashAttribute("flashMessage", "Changes requested for claim " + claimId + " (customer can now edit).");
                } else if ("APPROVED".equals(decision)) {
                    c.status = "APPROVED";
                    String dsbId = "DSB-" + disbursementSeq.getAndIncrement();
                    disbursements.add(new Disbursement(dsbId, c.claimId, c.userId, c.payoutType, c.amount, "READY", null));
                    redirectAttributes.addFlashAttribute("flashMessage", "Claim " + claimId + " approved and queued for disbursement.");
                    redirectAttributes.addFlashAttribute("flashLink", "/disbursements?role=OFFICER");
                    redirectAttributes.addFlashAttribute("flashLinkLabel", "View Disbursements");
                } else if ("REJECTED".equals(decision)) {
                    c.status = "REJECTED";
                    redirectAttributes.addFlashAttribute("flashMessage", "Claim " + claimId + " has been rejected.");
                }
                break;
            }
        }
        return "redirect:/claims?role=OFFICER";
    }

    // --- MODULE 4: DISBURSEMENTS ---
    @GetMapping("/disbursements")
    public String viewDisbursements(@RequestParam(defaultValue = "CUSTOMER") String role, Model model) {
        model.addAttribute("role", role);
        model.addAttribute("disbursements", disbursements);
        return "disbursements";
    }

    @PostMapping("/disbursements/trigger")
    public String triggerPayout(@RequestParam String disbursementId) {
        for (Disbursement d : disbursements) {
            if (d.disbursementId.equals(disbursementId)) {
                d.payoutStatus = "CREDITED";
                d.processedAt = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"));
            }
        }
        return "redirect:/disbursements?role=OFFICER";
    }
}