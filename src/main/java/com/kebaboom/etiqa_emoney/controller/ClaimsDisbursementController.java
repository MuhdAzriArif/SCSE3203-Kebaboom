package com.kebaboom.etiqa_emoney.controller;

import jakarta.servlet.http.HttpSession;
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

    private static final DateTimeFormatter AUDIT_TIME_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    // Simple inner classes (or separate model files) for Phase 1 front-end demo
    public static class Claim {
        public String claimId, userId, policyNumber, payoutType, description, status, submittedDate, reviewerNote;
        public double amount;
        public List<String> attachments;

        public Claim(String claimId, String userId, String policyNumber, String payoutType, double amount,
                     String description, List<String> attachments, String status, String submittedDate, String reviewerNote) {
            this.claimId = claimId; this.userId = userId; this.policyNumber = policyNumber;
            this.payoutType = payoutType; this.amount = amount;
            this.description = description != null ? description : "";
            this.attachments = attachments != null ? new ArrayList<>(attachments) : new ArrayList<>();
            this.status = status; this.submittedDate = submittedDate;
            this.reviewerNote = reviewerNote != null ? reviewerNote : "";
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

    public static class AuditEvent {
        public String eventId, claimId, fromStatus, toStatus, reviewerUserId, note, timestamp;

        public AuditEvent(String eventId, String claimId, String fromStatus, String toStatus,
                          String reviewerUserId, String note, String timestamp) {
            this.eventId = eventId; this.claimId = claimId; this.fromStatus = fromStatus;
            this.toStatus = toStatus; this.reviewerUserId = reviewerUserId;
            this.note = note != null ? note : ""; this.timestamp = timestamp;
        }
    }

    private final List<Claim> claims = new ArrayList<>();
    private final List<Disbursement> disbursements = new ArrayList<>();
    private final List<AuditEvent> auditEvents = new ArrayList<>();
    private final AtomicInteger claimSeq = new AtomicInteger(1007);
    private final AtomicInteger disbursementSeq = new AtomicInteger(5002);
    private final AtomicInteger auditSeq = new AtomicInteger(9005);

    public ClaimsDisbursementController() {
        // Seed dummy data so tables look realistic on startup
        claims.add(new Claim("CLM-1001", "USR-012", "ETQ-LIFE-8821", "Policy Claim", 450.00,
                "Outpatient clinic consultation and prescribed medication.", List.of("clinic_receipt.pdf"), "SUBMITTED", "2026-12-01", ""));
        claims.add(new Claim("CLM-1006", "USR-018", "ETQ-MED-3109", "Policy Claim", 680.00,
                "Specialist diagnostic scan and lab blood panel.", List.of("lab_invoice.pdf", "referral_letter.pdf"), "UNDER_REVIEW", "2026-12-03", ""));
        claims.add(new Claim("CLM-1002", "USR-012", "ETQ-MTR-4410", "Driving Less Cashback", 120.00,
                "Monthly low-mileage rebate for November odometer reading.", List.of("odometer_nov.jpg"), "APPROVED", "2026-11-28", "Verified odometer photo and mileage threshold."));
        claims.add(new Claim("CLM-1003", "USR-019", "ETQ-TAK-9902", "Surplus Sharing", 300.00,
                "Annual Takaful surplus payout request.", List.of("policy_statement.pdf"), "REJECTED", "2026-11-25", "Policy coverage period expired before the requested claim date."));
        claims.add(new Claim("CLM-1004", "USR-012", "ETQ-MED-2044", "Policy Claim", 0.00,
                "", List.of(), "DRAFT", null, ""));
        claims.add(new Claim("CLM-1005", "USR-012", "ETQ-MTR-5512", "Driving Less Cashback", 85.00,
                "Quarterly mileage rebate — needs clearer odometer photo.", List.of("odometer_blurry.jpg"), "CHANGES_REQUESTED", "2026-12-02", "Please upload a clearer odometer photo showing full mileage and date."));

        disbursements.add(new Disbursement("DSB-5001", "CLM-1002", "USR-012", "Driving Less Cashback", 120.00, "READY", null));

        // Seed initial audit trail (newest first)
        auditEvents.add(new AuditEvent("AUD-9004", "CLM-1006", "SUBMITTED", "UNDER_REVIEW", "OFF-001", "", "2026-12-03 10:15:22"));
        auditEvents.add(new AuditEvent("AUD-9003", "CLM-1005", "SUBMITTED", "CHANGES_REQUESTED", "OFF-002", "Please upload a clearer odometer photo showing full mileage and date.", "2026-12-02 14:40:09"));
        auditEvents.add(new AuditEvent("AUD-9002", "CLM-1002", "UNDER_REVIEW", "APPROVED", "OFF-001", "Verified odometer photo and mileage threshold.", "2026-11-28 16:05:41"));
        auditEvents.add(new AuditEvent("AUD-9001", "CLM-1003", "SUBMITTED", "REJECTED", "OFF-001", "Policy coverage period expired before the requested claim date.", "2026-11-25 11:22:18"));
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

    private void recordAuditEvent(String claimId, String fromStatus, String toStatus, String userId, String note) {
        String eventId = "AUD-" + auditSeq.getAndIncrement();
        String timestamp = LocalDateTime.now().format(AUDIT_TIME_FMT);
        auditEvents.add(0, new AuditEvent(eventId, claimId, fromStatus, toStatus, userId, note, timestamp));
    }

    @GetMapping({"/", "/login"})
    public String home(@RequestParam(defaultValue = "CUSTOMER") String role, Model model) {
        String normalizedRole = "OFFICER".equalsIgnoreCase(role) ? "OFFICER" : "CUSTOMER";
        model.addAttribute("selectedRole", normalizedRole);
        return "index";
    }

    @PostMapping("/login")
    public String login(@RequestParam(required = false) String role,
                        @RequestParam(required = false) String identifier,
                        HttpSession session) {
        String id = identifier != null ? identifier.trim().toUpperCase() : "";
        boolean isOfficer = "OFFICER".equalsIgnoreCase(role) || id.startsWith("STF") || id.startsWith("OFF");
        String userId = !id.isEmpty() ? id : (isOfficer ? "OFF-001" : "USR-012");
        session.setAttribute("currentUserId", userId);
        return "redirect:/claims?role=" + (isOfficer ? "OFFICER" : "CUSTOMER");
    }

    // --- MODULE 3: CLAIMS ---
    @GetMapping("/claims")
    public String viewClaims(@RequestParam(defaultValue = "CUSTOMER") String role,
                             @RequestParam(required = false) String status,
                             @RequestParam(required = false) String submittedDate,
                             HttpSession session,
                             Model model) {
        String normalizedRole = "OFFICER".equalsIgnoreCase(role) ? "OFFICER" : "CUSTOMER";
        String currentUserId = resolveUserId(session, normalizedRole);

        List<Claim> visibleClaims;
        if ("OFFICER".equals(normalizedRole)) {
            List<Claim> officerPool = claims.stream()
                    .filter(c -> !"DRAFT".equals(c.status))
                    .toList();

            String selectedStatus = (status == null || status.isBlank()) ? "PENDING" : status.trim().toUpperCase();
            String selectedDate = (submittedDate == null) ? "" : submittedDate.trim();

            visibleClaims = officerPool.stream()
                    .filter(c -> {
                        if ("ALL".equals(selectedStatus)) return true;
                        if ("PENDING".equals(selectedStatus)) {
                            return "SUBMITTED".equals(c.status) || "UNDER_REVIEW".equals(c.status);
                        }
                        return selectedStatus.equals(c.status);
                    })
                    .filter(c -> selectedDate.isEmpty() || selectedDate.equals(c.submittedDate))
                    .toList();

            long pendingCount = officerPool.stream()
                    .filter(c -> "SUBMITTED".equals(c.status) || "UNDER_REVIEW".equals(c.status))
                    .count();

            model.addAttribute("selectedStatus", selectedStatus);
            model.addAttribute("selectedDate", selectedDate);
            model.addAttribute("totalOfficerClaims", officerPool.size());
            model.addAttribute("pendingCount", pendingCount);
            model.addAttribute("auditEvents", auditEvents);
        } else {
            visibleClaims = claims;
        }

        model.addAttribute("role", normalizedRole);
        model.addAttribute("currentUserId", currentUserId);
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
                            HttpSession session,
                            RedirectAttributes redirectAttributes) {
        boolean isDraft = "DRAFT".equalsIgnoreCase(action);
        String cleanPolicy = policyNumber != null ? policyNumber.trim() : "";
        String cleanType = (payoutType != null && !payoutType.isBlank()) ? payoutType : "Policy Claim";
        String cleanDesc = description != null ? description.trim() : "";
        double safeAmount = amount != null ? amount : 0.0;
        String currentUserId = resolveUserId(session, "CUSTOMER");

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
                    String previousStatus = c.status;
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
                    if (!previousStatus.equals(targetStatus)) {
                        recordAuditEvent(c.claimId, previousStatus, targetStatus, currentUserId,
                                "CHANGES_REQUESTED".equals(previousStatus) ? "Customer resubmitted updated claim." : "Customer submitted claim.");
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
            claims.add(new Claim(newId, currentUserId, cleanPolicy, cleanType, safeAmount, cleanDesc, uploadedNames, targetStatus, submittedDate, ""));
            if (!isDraft) {
                recordAuditEvent(newId, "NEW", "SUBMITTED", currentUserId, "Customer submitted new claim.");
            }
            redirectAttributes.addFlashAttribute("flashMessage",
                    isDraft ? "Claim " + newId + " saved as draft." : "Claim " + newId + " submitted for review.");
        }
        return "redirect:/claims?role=CUSTOMER";
    }

    @PostMapping("/claims/review")
    public String reviewClaim(@RequestParam String claimId,
                              @RequestParam String decision,
                              @RequestParam(required = false) String reviewerNote,
                              @RequestParam(required = false) String statusFilter,
                              @RequestParam(required = false) String dateFilter,
                              HttpSession session,
                              RedirectAttributes redirectAttributes) {
        String cleanNote = reviewerNote != null ? reviewerNote.trim() : "";
        String reviewerUserId = resolveUserId(session, "OFFICER");

        if (statusFilter != null && !statusFilter.isBlank()) {
            redirectAttributes.addAttribute("status", statusFilter.trim());
        }
        if (dateFilter != null && !dateFilter.isBlank()) {
            redirectAttributes.addAttribute("submittedDate", dateFilter.trim());
        }

        if ("REJECTED".equals(decision) && cleanNote.isEmpty()) {
            redirectAttributes.addFlashAttribute("flashType", "error");
            redirectAttributes.addFlashAttribute("flashMessage", "Rejection reason is required before rejecting claim " + claimId + ".");
            return "redirect:/claims?role=OFFICER";
        }
        if ("CHANGES_REQUESTED".equals(decision) && cleanNote.isEmpty()) {
            redirectAttributes.addFlashAttribute("flashType", "error");
            redirectAttributes.addFlashAttribute("flashMessage", "A reviewer note is required before requesting changes on claim " + claimId + ".");
            return "redirect:/claims?role=OFFICER";
        }

        for (Claim c : claims) {
            if (c.claimId.equals(claimId)) {
                boolean reviewable = "SUBMITTED".equals(c.status) || "UNDER_REVIEW".equals(c.status);
                if (!reviewable) {
                    redirectAttributes.addFlashAttribute("flashType", "error");
                    redirectAttributes.addFlashAttribute("flashMessage", "Claim " + claimId + " cannot be reviewed in its current status.");
                    return "redirect:/claims?role=OFFICER";
                }
                String previousStatus = c.status;
                if ("UNDER_REVIEW".equals(decision)) {
                    c.status = "UNDER_REVIEW";
                    if (!cleanNote.isEmpty()) {
                        c.reviewerNote = cleanNote;
                    }
                    recordAuditEvent(c.claimId, previousStatus, "UNDER_REVIEW", reviewerUserId, cleanNote);
                    redirectAttributes.addFlashAttribute("flashMessage", "Claim " + claimId + " is now Under Review (logged by " + reviewerUserId + ").");
                } else if ("CHANGES_REQUESTED".equals(decision)) {
                    c.status = "CHANGES_REQUESTED";
                    c.reviewerNote = cleanNote;
                    recordAuditEvent(c.claimId, previousStatus, "CHANGES_REQUESTED", reviewerUserId, cleanNote);
                    redirectAttributes.addFlashAttribute("flashMessage", "Changes requested for claim " + claimId + " (logged by " + reviewerUserId + ").");
                } else if ("APPROVED".equals(decision)) {
                    c.status = "APPROVED";
                    c.reviewerNote = cleanNote;
                    String dsbId = "DSB-" + disbursementSeq.getAndIncrement();
                    disbursements.add(new Disbursement(dsbId, c.claimId, c.userId, c.payoutType, c.amount, "READY", null));
                    recordAuditEvent(c.claimId, previousStatus, "APPROVED", reviewerUserId, cleanNote);
                    redirectAttributes.addFlashAttribute("flashMessage", "Claim " + claimId + " approved and queued for disbursement (logged by " + reviewerUserId + ").");
                    redirectAttributes.addFlashAttribute("flashLink", "/disbursements?role=OFFICER");
                    redirectAttributes.addFlashAttribute("flashLinkLabel", "View Disbursements");
                } else if ("REJECTED".equals(decision)) {
                    c.status = "REJECTED";
                    c.reviewerNote = cleanNote;
                    recordAuditEvent(c.claimId, previousStatus, "REJECTED", reviewerUserId, cleanNote);
                    redirectAttributes.addFlashAttribute("flashMessage", "Claim " + claimId + " rejected (logged by " + reviewerUserId + ").");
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