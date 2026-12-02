package com.kebaboom.etiqa_emoney.controller;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import java.io.Serializable;
import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
public class DemoViewController {

    private static final String SESSION_ROLE_KEY = "etiqaActiveRole";
    private static final String SESSION_CLAIMS_KEY = "etiqaDemoClaims";
    private static final String SESSION_DISBURSEMENTS_KEY = "etiqaDemoDisbursements";
    private static final String SESSION_CLAIM_SEQ_KEY = "etiqaClaimSeq";
    private static final String SESSION_PAYOUT_SEQ_KEY = "etiqaPayoutSeq";

    private static final String ROLE_POLICYHOLDER = "policyholder";
    private static final String ROLE_OFFICER = "officer";
    private static final String DEMO_USER_ID = "ETQ-88412";
    private static final String DEMO_USER_NAME = "Ahmad Zulkifli";
    private static final String DEMO_OFFICER_LABEL = "Nurul Aina (STF-104)";

    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("dd MMM yyyy", Locale.ENGLISH);
    private static final DateTimeFormatter TS_FMT = DateTimeFormatter.ofPattern("dd MMM yyyy, HH:mm 'MYT'", Locale.ENGLISH);

    private static final Set<String> ALLOWED_ROLE_REDIRECTS = Set.of(
        "/home",
        "/claims/requests",
        "/claims/disbursements"
    );

    @ModelAttribute
    public void populateUserContext(HttpSession session, HttpServletRequest request, Model model) {
        String activeRole = (String) session.getAttribute(SESSION_ROLE_KEY);
        if (!ROLE_OFFICER.equals(activeRole) && !ROLE_POLICYHOLDER.equals(activeRole)) {
            activeRole = ROLE_POLICYHOLDER;
            session.setAttribute(SESSION_ROLE_KEY, activeRole);
        }

        boolean isOfficer = ROLE_OFFICER.equals(activeRole);
        model.addAttribute("activeRole", activeRole);
        model.addAttribute("personaName", isOfficer ? "Nurul Aina" : DEMO_USER_NAME);
        model.addAttribute("personaId", isOfficer ? "STF-104" : DEMO_USER_ID);
        model.addAttribute("personaInitials", isOfficer ? "NA" : "AZ");
        model.addAttribute("personaRoleLabel", isOfficer ? "Claims & Finance Officer" : "Policyholder");

        String uri = request.getRequestURI();
        model.addAttribute("currentPath", ALLOWED_ROLE_REDIRECTS.contains(uri) ? uri : "/home");
    }

    @GetMapping("/")
    public String root() {
        return "redirect:/login";
    }

    @GetMapping("/login")
    public String login() {
        return "auth/login";
    }

    @PostMapping("/login")
    public String handleLogin(
        @RequestParam(name = "id", required = false, defaultValue = "") String id,
        HttpSession session,
        RedirectAttributes redirectAttributes
    ) {
        boolean isOfficer = id.trim().toUpperCase().startsWith("STF");
        String role = isOfficer ? ROLE_OFFICER : ROLE_POLICYHOLDER;
        session.setAttribute(SESSION_ROLE_KEY, role);
        redirectAttributes.addFlashAttribute(
            "flashNotice",
            isOfficer
                ? "Signed in as Nurul Aina (Claims & Finance Officer)."
                : "Signed in as Ahmad Zulkifli (Policyholder)."
        );
        return "redirect:/home";
    }

    @GetMapping("/logout")
    public String logout(HttpSession session) {
        session.invalidate();
        return "redirect:/login";
    }

    @GetMapping("/home")
    public String home() {
        return "home";
    }

    /* ======================================================================
       Module 3 — Claim Request Management (/claims/requests)
       ====================================================================== */
    @GetMapping("/claims/requests")
    public String claimRequests(
        @RequestParam(name = "type", required = false, defaultValue = "") String filterType,
        @RequestParam(name = "status", required = false, defaultValue = "") String filterStatus,
        @RequestParam(name = "userId", required = false, defaultValue = "") String filterUserId,
        HttpSession session,
        Model model
    ) {
        List<ClaimRecord> allClaims = getOrInitClaims(session);

        List<ClaimRecord> myClaims = allClaims.stream()
            .filter(c -> DEMO_USER_ID.equalsIgnoreCase(c.getUserId()))
            .toList();

        List<ClaimRecord> filteredOfficerClaims = allClaims.stream()
            .filter(c -> filterType.isBlank() || c.getClaimType().equalsIgnoreCase(filterType))
            .filter(c -> filterStatus.isBlank() || c.getStatus().equalsIgnoreCase(filterStatus))
            .filter(c -> filterUserId.isBlank()
                || c.getUserId().toLowerCase().contains(filterUserId.trim().toLowerCase())
                || c.getClaimId().toLowerCase().contains(filterUserId.trim().toLowerCase())
                || c.getPolicyholderName().toLowerCase().contains(filterUserId.trim().toLowerCase()))
            .toList();

        long pendingCount = allClaims.stream()
            .filter(c -> "Submitted".equals(c.getStatus()) || "Under Review".equals(c.getStatus()))
            .count();
        long approvedCount = allClaims.stream()
            .filter(c -> "Approved".equals(c.getStatus()))
            .count();
        long rejectedCount = allClaims.stream()
            .filter(c -> "Rejected".equals(c.getStatus()))
            .count();

        model.addAttribute("myClaims", myClaims);
        model.addAttribute("officerClaims", filteredOfficerClaims);
        model.addAttribute("filterType", filterType);
        model.addAttribute("filterStatus", filterStatus);
        model.addAttribute("filterUserId", filterUserId);
        model.addAttribute("pendingCount", pendingCount);
        model.addAttribute("approvedCount", approvedCount);
        model.addAttribute("rejectedCount", rejectedCount);
        model.addAttribute("todayIso", LocalDate.now().toString());
        return "claims/claim-requests";
    }

    @PostMapping("/claims/requests/submit")
    public String submitClaim(
        @RequestParam("claimType") String claimType,
        @RequestParam("policyNumber") String policyNumber,
        @RequestParam("amount") BigDecimal amount,
        @RequestParam("incidentDate") String incidentDate,
        @RequestParam(name = "remarks", defaultValue = "") String remarks,
        @RequestParam(name = "document", required = false) MultipartFile document,
        HttpSession session,
        RedirectAttributes redirectAttributes
    ) {
        List<ClaimRecord> claims = getOrInitClaims(session);
        AtomicInteger seq = getOrInitSeq(session, SESSION_CLAIM_SEQ_KEY, 917);
        String newClaimId = "CLM-2026-0" + seq.getAndIncrement();

        String docName = (document != null && !document.isEmpty() && document.getOriginalFilename() != null)
            ? document.getOriginalFilename()
            : "supporting_document_" + newClaimId.toLowerCase() + ".pdf";

        String formattedDate = LocalDate.now().format(DATE_FMT);
        String cleanRemarks = remarks.isBlank()
            ? "Submitted via EtiqaPay+ Policyholder Portal."
            : remarks.trim();

        ClaimRecord created = new ClaimRecord(
            newClaimId,
            DEMO_USER_ID,
            DEMO_USER_NAME,
            policyNumber,
            claimType,
            amount,
            incidentDate.isBlank() ? formattedDate : incidentDate,
            formattedDate,
            "Submitted",
            docName,
            cleanRemarks,
            "Awaiting initial officer verification.",
            false
        );

        claims.add(0, created);
        redirectAttributes.addFlashAttribute(
            "flashNotice",
            "Claim " + newClaimId + " (" + formatRm(amount) + ") submitted for officer review."
        );
        return "redirect:/claims/requests";
    }

    @PostMapping("/claims/requests/edit")
    public String editClaim(
        @RequestParam("claimId") String claimId,
        @RequestParam("amount") BigDecimal amount,
        @RequestParam(name = "remarks", defaultValue = "") String remarks,
        @RequestParam(name = "document", required = false) MultipartFile document,
        HttpSession session,
        RedirectAttributes redirectAttributes
    ) {
        List<ClaimRecord> claims = getOrInitClaims(session);
        for (ClaimRecord claim : claims) {
            if (claim.getClaimId().equals(claimId) && claim.isEditable()) {
                claim.setAmount(amount);
                if (!remarks.isBlank()) {
                    claim.setRemarks(remarks.trim());
                }
                if (document != null && !document.isEmpty() && document.getOriginalFilename() != null) {
                    claim.setDocumentName(document.getOriginalFilename());
                }
                redirectAttributes.addFlashAttribute(
                    "flashNotice",
                    "Claim " + claimId + " updated (" + formatRm(amount) + ")."
                );
                break;
            }
        }
        return "redirect:/claims/requests";
    }

    @PostMapping("/claims/requests/decide")
    public String decideClaim(
        @RequestParam("claimId") String claimId,
        @RequestParam("decision") String decision,
        @RequestParam(name = "officerRemarks", defaultValue = "") String officerRemarks,
        HttpSession session,
        RedirectAttributes redirectAttributes
    ) {
        List<ClaimRecord> claims = getOrInitClaims(session);
        for (ClaimRecord claim : claims) {
            if (claim.getClaimId().equals(claimId)) {
                if ("REJECT".equalsIgnoreCase(decision) && officerRemarks.isBlank()) {
                    redirectAttributes.addFlashAttribute(
                        "flashNotice",
                        "Rejection reason is required before rejecting " + claimId + "."
                    );
                    return "redirect:/claims/requests#review-" + claimId;
                }

                switch (decision.toUpperCase(Locale.ENGLISH)) {
                    case "APPROVE" -> {
                        claim.setStatus("Approved");
                        claim.setOfficerRemarks(
                            officerRemarks.isBlank()
                                ? "Verified policy standing and supporting documents. Approved for eMoney disbursement."
                                : officerRemarks.trim()
                        );
                        redirectAttributes.addFlashAttribute(
                            "flashNotice",
                            "Claim " + claimId + " approved for eMoney disbursement (" + formatRm(claim.getAmount()) + ")."
                        );
                    }
                    case "REVISION" -> {
                        claim.setStatus("Under Review");
                        claim.setOfficerRemarks(
                            officerRemarks.isBlank()
                                ? "Additional supporting documentation requested from policyholder."
                                : officerRemarks.trim()
                        );
                        redirectAttributes.addFlashAttribute(
                            "flashNotice",
                            "Revision requested for " + claimId + ". Policyholder notified."
                        );
                    }
                    case "REJECT" -> {
                        claim.setStatus("Rejected");
                        claim.setOfficerRemarks(officerRemarks.trim());
                        redirectAttributes.addFlashAttribute(
                            "flashNotice",
                            "Claim " + claimId + " rejected with recorded justification."
                        );
                    }
                    default -> {
                        // no-op
                    }
                }
                break;
            }
        }
        return "redirect:/claims/requests";
    }

    /* ======================================================================
       Module 4 — Direct Disbursement Processing (/claims/disbursements)
       ====================================================================== */
    @GetMapping("/claims/disbursements")
    public String claimDisbursements(
        @RequestParam(name = "status", required = false, defaultValue = "") String filterStatus,
        @RequestParam(name = "q", required = false, defaultValue = "") String query,
        HttpSession session,
        Model model
    ) {
        List<ClaimRecord> claims = getOrInitClaims(session);
        List<DisbursementRecord> disbursements = getOrInitDisbursements(session);
        AtomicInteger payoutSeq = getOrInitSeq(session, SESSION_PAYOUT_SEQ_KEY, 7731);

        List<ClaimRecord> readyQueue = claims.stream()
            .filter(c -> "Approved".equals(c.getStatus()) && !c.isPayoutTriggered())
            .toList();

        List<DisbursementRecord> filteredDisbursements = disbursements.stream()
            .filter(d -> filterStatus.isBlank() || d.getStatus().equalsIgnoreCase(filterStatus))
            .filter(d -> query.isBlank()
                || d.getPayoutRefId().toLowerCase().contains(query.trim().toLowerCase())
                || d.getClaimId().toLowerCase().contains(query.trim().toLowerCase())
                || d.getUserId().toLowerCase().contains(query.trim().toLowerCase())
                || d.getPolicyholderName().toLowerCase().contains(query.trim().toLowerCase()))
            .toList();

        BigDecimal readyTotal = readyQueue.stream()
            .map(ClaimRecord::getAmount)
            .reduce(BigDecimal.ZERO, BigDecimal::add);

        BigDecimal disbursedTodayTotal = disbursements.stream()
            .filter(d -> "Disbursed".equals(d.getStatus()))
            .map(DisbursementRecord::getAmount)
            .reduce(BigDecimal.ZERO, BigDecimal::add);

        long pendingSettlementCount = disbursements.stream()
            .filter(d -> "Payout Triggered".equals(d.getStatus()) || "Processing".equals(d.getStatus()))
            .count();

        long failedCount = disbursements.stream()
            .filter(d -> "Failed".equals(d.getStatus()))
            .count();

        List<DisbursementRecord> myDisbursements = disbursements.stream()
            .filter(d -> DEMO_USER_ID.equalsIgnoreCase(d.getUserId()))
            .toList();

        BigDecimal myDisbursedTotal = myDisbursements.stream()
            .filter(d -> "Disbursed".equals(d.getStatus()))
            .map(DisbursementRecord::getAmount)
            .reduce(BigDecimal.ZERO, BigDecimal::add);

        long myPendingPayoutCount = myDisbursements.stream()
            .filter(d -> !"Disbursed".equals(d.getStatus()))
            .count();

        String myLatestPayoutRef = myDisbursements.isEmpty()
            ? "—"
            : myDisbursements.get(0).getPayoutRefId();

        model.addAttribute("readyQueue", readyQueue);
        model.addAttribute("disbursements", filteredDisbursements);
        model.addAttribute("myDisbursements", myDisbursements);
        model.addAttribute("myDisbursedTotalFormatted", formatAmountOnly(myDisbursedTotal));
        model.addAttribute("myPendingPayoutCount", myPendingPayoutCount);
        model.addAttribute("myLatestPayoutRef", myLatestPayoutRef);
        model.addAttribute("filterStatus", filterStatus);
        model.addAttribute("query", query);
        model.addAttribute("readyTotalFormatted", formatAmountOnly(readyTotal));
        model.addAttribute("readyCount", readyQueue.size());
        model.addAttribute("disbursedTodayFormatted", formatAmountOnly(disbursedTodayTotal));
        model.addAttribute("pendingSettlementCount", pendingSettlementCount);
        model.addAttribute("failedCount", failedCount);
        model.addAttribute("nextPayoutRefPreview", "PAY-2026-" + payoutSeq.get());
        return "claims/disbursements";
    }

    @PostMapping("/claims/disbursements/trigger")
    public String triggerSinglePayout(
        @RequestParam("claimId") String claimId,
        HttpSession session,
        RedirectAttributes redirectAttributes
    ) {
        List<ClaimRecord> claims = getOrInitClaims(session);
        List<DisbursementRecord> disbursements = getOrInitDisbursements(session);
        AtomicInteger payoutSeq = getOrInitSeq(session, SESSION_PAYOUT_SEQ_KEY, 7731);

        for (ClaimRecord claim : claims) {
            if (claim.getClaimId().equals(claimId) && "Approved".equals(claim.getStatus()) && !claim.isPayoutTriggered()) {
                DisbursementRecord created = createDisbursementForClaim(claim, payoutSeq.getAndIncrement());
                disbursements.add(0, created);
                claim.setPayoutTriggered(true);
                redirectAttributes.addFlashAttribute(
                    "flashNotice",
                    "Payout " + created.getPayoutRefId() + " triggered for " + claim.getUserId() + " (" + formatRm(claim.getAmount()) + ")."
                );
                break;
            }
        }
        return "redirect:/claims/disbursements";
    }

    @PostMapping("/claims/disbursements/batch-trigger")
    public String triggerBatchPayout(
        @RequestParam(name = "claimIds", required = false) List<String> claimIds,
        HttpSession session,
        RedirectAttributes redirectAttributes
    ) {
        if (claimIds == null || claimIds.isEmpty()) {
            redirectAttributes.addFlashAttribute(
                "flashNotice",
                "Select at least one approved claim to run a batch payout trigger."
            );
            return "redirect:/claims/disbursements";
        }

        List<ClaimRecord> claims = getOrInitClaims(session);
        List<DisbursementRecord> disbursements = getOrInitDisbursements(session);
        AtomicInteger payoutSeq = getOrInitSeq(session, SESSION_PAYOUT_SEQ_KEY, 7731);

        int count = 0;
        BigDecimal total = BigDecimal.ZERO;
        for (ClaimRecord claim : claims) {
            if (claimIds.contains(claim.getClaimId()) && "Approved".equals(claim.getStatus()) && !claim.isPayoutTriggered()) {
                DisbursementRecord created = createDisbursementForClaim(claim, payoutSeq.getAndIncrement());
                disbursements.add(0, created);
                claim.setPayoutTriggered(true);
                count++;
                total = total.add(claim.getAmount());
            }
        }

        redirectAttributes.addFlashAttribute(
            "flashNotice",
            "Batch payout triggered for " + count + " approved claim(s) totaling " + formatRm(total) + "."
        );
        return "redirect:/claims/disbursements";
    }

    @PostMapping("/claims/disbursements/retry")
    public String retryFailedPayout(
        @RequestParam("payoutRefId") String payoutRefId,
        HttpSession session,
        RedirectAttributes redirectAttributes
    ) {
        List<DisbursementRecord> disbursements = getOrInitDisbursements(session);
        String nowTs = LocalDateTime.now().format(TS_FMT);

        for (DisbursementRecord record : disbursements) {
            if (record.getPayoutRefId().equals(payoutRefId) && "Failed".equals(record.getStatus())) {
                record.setStatus("Disbursed");
                record.setLastUpdated(nowTs);
                record.setRmitTimestamp(nowTs);
                record.setDisbursedTimestamp(nowTs);
                record.setGatewayHash("RMIT-MY-" + payoutRefId.substring(payoutRefId.length() - 4) + "-OK9F");
                redirectAttributes.addFlashAttribute(
                    "flashNotice",
                    "Retry succeeded: " + payoutRefId + " disbursed to " + record.getUserId() + " (" + formatRm(record.getAmount()) + ")."
                );
                break;
            }
        }
        return "redirect:/claims/disbursements";
    }

    /* ======================================================================
       Shared Placeholder & Role Switcher Routes
       ====================================================================== */
    @GetMapping("/coming-soon")
    public String comingSoon(
        @RequestParam(name = "module", required = false, defaultValue = "service") String module,
        Model model
    ) {
        model.addAttribute("statusBadge", "Coming Soon");

        switch (module) {
            case "admin-audit" -> {
                model.addAttribute("domainLabel", "Governance");
                model.addAttribute("pageTitle", "Admin & Audit");
                model.addAttribute("activeModule", "admin-audit");
                model.addAttribute("featureTitle", "Admin & Audit");
                model.addAttribute(
                    "featureSummary",
                    "User access controls, compliance logs, and approval thresholds will be available here."
                );
            }
            case "ewallet-cashout" -> {
                model.addAttribute("domainLabel", "eMoney Services");
                model.addAttribute("pageTitle", "eWallet & Cashout");
                model.addAttribute("activeModule", "ewallet-cashout");
                model.addAttribute("featureTitle", "eWallet & DuitNow Cashout");
                model.addAttribute(
                    "featureSummary",
                    "Direct DuitNow withdrawals from your Etiqa eMoney balance to any Malaysian bank account are being rolled out."
                );
            }
            case "reinvest-reports" -> {
                model.addAttribute("domainLabel", "eMoney Services");
                model.addAttribute("pageTitle", "Reinvestment & Reports");
                model.addAttribute("activeModule", "reinvest-reports");
                model.addAttribute("featureTitle", "Policy Reinvestment & Reports");
                model.addAttribute(
                    "featureSummary",
                    "Apply eMoney claim proceeds toward policy renewals or export payout summaries once this service launches."
                );
            }
            default -> {
                model.addAttribute("domainLabel", "EtiqaPay+");
                model.addAttribute("pageTitle", "Service Unavailable");
                model.addAttribute("activeModule", "coming-soon");
                model.addAttribute("featureTitle", "Service Coming Soon");
                model.addAttribute(
                    "featureSummary",
                    "This EtiqaPay+ service is currently being rolled out. Return to your dashboard to manage claims and payouts."
                );
            }
        }

        return "fragments/coming-soon";
    }

    @GetMapping("/switch-role")
    public String switchRole(
        @RequestParam(name = "role", defaultValue = ROLE_POLICYHOLDER) String role,
        HttpSession session,
        RedirectAttributes redirectAttributes
    ) {
        String normalizedRole = ROLE_OFFICER.equalsIgnoreCase(role) ? ROLE_OFFICER : ROLE_POLICYHOLDER;
        session.setAttribute(SESSION_ROLE_KEY, normalizedRole);

        redirectAttributes.addFlashAttribute(
            "flashNotice",
            ROLE_OFFICER.equals(normalizedRole)
                ? "Signed in as Nurul Aina (Claims & Finance Officer)."
                : "Signed in as Ahmad Zulkifli (Policyholder)."
        );

        return "redirect:/home";
    }

    /* ======================================================================
       Session-Backed Demo Data Initializers & Helpers
       ====================================================================== */
    @SuppressWarnings("unchecked")
    private List<ClaimRecord> getOrInitClaims(HttpSession session) {
        List<ClaimRecord> existing = (List<ClaimRecord>) session.getAttribute(SESSION_CLAIMS_KEY);
        if (existing != null) {
            return existing;
        }

        List<ClaimRecord> seeded = new ArrayList<>(List.of(
            new ClaimRecord("CLM-2026-0914", "ETQ-88412", "Ahmad Zulkifli", "POL-MTR-99201", "Motor Claim",
                new BigDecimal("1850.00"), "01 Dec 2026", "02 Dec 2026", "Submitted",
                "workshop_invoice_0914.pdf", "Front bumper & headlamp panel replacement at Etiqa panel workshop Shah Alam.",
                "Pending initial officer verification.", false),
            new ClaimRecord("CLM-2026-0911", "ETQ-88412", "Ahmad Zulkifli", "POL-MED-44108", "Medical Reimbursement",
                new BigDecimal("680.00"), "27 Nov 2026", "29 Nov 2026", "Under Review",
                "gleneagles_receipt_44108.pdf", "Outpatient specialist consultation and diagnostic X-ray.",
                "Verifying specialist panel receipt code with medical underwriting.", false),
            new ClaimRecord("CLM-2026-0897", "ETQ-88412", "Ahmad Zulkifli", "POL-MTR-99201", "Cashback for Driving Less",
                new BigDecimal("420.00"), "15 Nov 2026", "18 Nov 2026", "Approved",
                "odometer_verification_nov.jpg", "Annual mileage recorded under 5,000 km cashback tier.",
                "Odometer photo verified. Approved for direct eMoney credit.", false),
            new ClaimRecord("CLM-2026-0863", "ETQ-88412", "Ahmad Zulkifli", "POL-MED-44108", "Medical Reimbursement",
                new BigDecimal("1120.00"), "01 Nov 2026", "04 Nov 2026", "Rejected",
                "clinic_bill_incomplete.png", "Dental & physiotherapy follow-up receipt.",
                "Missing itemized specialist breakdown and official clinic chop.", false),
            new ClaimRecord("CLM-2026-0916", "ETQ-71029", "Kavitha Nair", "POL-MED-51820", "Medical Reimbursement",
                new BigDecimal("4650.00"), "30 Nov 2026", "02 Dec 2026", "Submitted",
                "sunway_medical_discharge.pdf", "Day-care surgical procedure and post-op medication.",
                "Awaiting claims officer review.", false),
            new ClaimRecord("CLM-2026-0915", "ETQ-64210", "Tan Mei Ling", "POL-MTR-88314", "Motor Claim",
                new BigDecimal("3240.00"), "29 Nov 2026", "01 Dec 2026", "Under Review",
                "panel_workshop_quote.pdf", "Rear quarter panel repair following highway collision.",
                "Adjuster assessment received; final entitlement check in progress.", false),
            new ClaimRecord("CLM-2026-0912", "ETQ-55903", "Mohd Faizal Razak", "POL-LIF-30291", "Policy Surrender",
                new BigDecimal("12500.00"), "26 Nov 2026", "30 Nov 2026", "Approved",
                "surrender_discharge_form.pdf", "Full cash value surrender upon maturity milestone.",
                "Discharge voucher verified against policyholder IC. Ready for payout.", false),
            new ClaimRecord("CLM-2026-0909", "ETQ-49821", "Chong Wei Han", "POL-TAK-21904", "Surplus Sharing",
                new BigDecimal("960.00"), "25 Nov 2026", "28 Nov 2026", "Approved",
                "takaful_surplus_voucher.pdf", "FY2026 Takaful Risk Fund surplus distribution entitlement.",
                "Actuarial surplus allocation confirmed. Ready for direct credit.", false)
        ));

        session.setAttribute(SESSION_CLAIMS_KEY, seeded);
        return seeded;
    }

    @SuppressWarnings("unchecked")
    private List<DisbursementRecord> getOrInitDisbursements(HttpSession session) {
        List<DisbursementRecord> existing = (List<DisbursementRecord>) session.getAttribute(SESSION_DISBURSEMENTS_KEY);
        if (existing != null) {
            return existing;
        }

        List<DisbursementRecord> seeded = new ArrayList<>(List.of(
            new DisbursementRecord("PAY-2026-7724", "CLM-2026-0888", "ETQ-88412", "Ahmad Zulkifli",
                "Motor Claim", new BigDecimal("1450.00"), DEMO_OFFICER_LABEL,
                "02 Dec 2026, 09:42 MYT", "Disbursed",
                "02 Dec 2026, 09:30 MYT", "02 Dec 2026, 09:40 MYT", "02 Dec 2026, 09:41 MYT", "02 Dec 2026, 09:42 MYT",
                "RMIT-MY-7724-8A4C"),
            new DisbursementRecord("PAY-2026-7725", "CLM-2026-0891", "ETQ-64210", "Tan Mei Ling",
                "Medical Reimbursement", new BigDecimal("2890.00"), DEMO_OFFICER_LABEL,
                "02 Dec 2026, 10:15 MYT", "Disbursed",
                "02 Dec 2026, 10:02 MYT", "02 Dec 2026, 10:12 MYT", "02 Dec 2026, 10:14 MYT", "02 Dec 2026, 10:15 MYT",
                "RMIT-MY-7725-3F91"),
            new DisbursementRecord("PAY-2026-7726", "CLM-2026-0894", "ETQ-71029", "Kavitha Nair",
                "Medical Reimbursement", new BigDecimal("5400.00"), DEMO_OFFICER_LABEL,
                "02 Dec 2026, 11:08 MYT", "Processing",
                "02 Dec 2026, 10:55 MYT", "02 Dec 2026, 11:05 MYT", "02 Dec 2026, 11:08 MYT", "Pending credit confirmation",
                "RMIT-MY-7726-C204"),
            new DisbursementRecord("PAY-2026-7727", "CLM-2026-0895", "ETQ-55903", "Mohd Faizal Razak",
                "Cashback for Driving Less", new BigDecimal("780.00"), DEMO_OFFICER_LABEL,
                "02 Dec 2026, 11:24 MYT", "Payout Triggered",
                "02 Dec 2026, 11:18 MYT", "02 Dec 2026, 11:24 MYT", "Queued for BNM RMIT check", "Awaiting gateway clearance",
                "RMIT-MY-7727-PEND"),
            new DisbursementRecord("PAY-2026-7728", "CLM-2026-0896", "ETQ-49821", "Chong Wei Han",
                "Motor Claim", new BigDecimal("3150.00"), DEMO_OFFICER_LABEL,
                "02 Dec 2026, 11:39 MYT", "Failed",
                "02 Dec 2026, 11:20 MYT", "02 Dec 2026, 11:38 MYT", "Gateway timeout (ERR-504)", "Halted — Retry Required",
                "RMIT-MY-7728-FAIL"),
            new DisbursementRecord("PAY-2026-7729", "CLM-2026-0882", "ETQ-39214", "Siti Hajar Ismail",
                "Policy Surrender", new BigDecimal("6200.00"), DEMO_OFFICER_LABEL,
                "01 Dec 2026, 16:50 MYT", "Disbursed",
                "01 Dec 2026, 16:35 MYT", "01 Dec 2026, 16:48 MYT", "01 Dec 2026, 16:49 MYT", "01 Dec 2026, 16:50 MYT",
                "RMIT-MY-7729-7D1E"),
            new DisbursementRecord("PAY-2026-7730", "CLM-2026-0879", "ETQ-28105", "Lim Boon Keat",
                "Surplus Sharing", new BigDecimal("1920.00"), DEMO_OFFICER_LABEL,
                "01 Dec 2026, 15:18 MYT", "Failed",
                "01 Dec 2026, 15:05 MYT", "01 Dec 2026, 15:16 MYT", "RMIT token expired (ERR-401)", "Halted — Retry Required",
                "RMIT-MY-7730-FAIL")
        ));

        session.setAttribute(SESSION_DISBURSEMENTS_KEY, seeded);
        return seeded;
    }

    private AtomicInteger getOrInitSeq(HttpSession session, String key, int initial) {
        AtomicInteger seq = (AtomicInteger) session.getAttribute(key);
        if (seq == null) {
            seq = new AtomicInteger(initial);
            session.setAttribute(key, seq);
        }
        return seq;
    }

    private DisbursementRecord createDisbursementForClaim(ClaimRecord claim, int seqNumber) {
        String payoutRef = "PAY-2026-" + seqNumber;
        String nowTs = LocalDateTime.now().format(TS_FMT);
        return new DisbursementRecord(
            payoutRef,
            claim.getClaimId(),
            claim.getUserId(),
            claim.getPolicyholderName(),
            claim.getClaimType(),
            claim.getAmount(),
            DEMO_OFFICER_LABEL,
            nowTs,
            "Payout Triggered",
            claim.getSubmittedDate() + ", 14:10 MYT",
            nowTs,
            "Queued for BNM RMIT check",
            "Awaiting eMoney credit",
            "RMIT-MY-" + seqNumber + "-INIT"
        );
    }

    private static String formatRm(BigDecimal value) {
        return "RM " + formatAmountOnly(value);
    }

    private static String formatAmountOnly(BigDecimal value) {
        DecimalFormat df = new DecimalFormat("#,##0.00");
        return df.format(value == null ? BigDecimal.ZERO : value);
    }

    /* ======================================================================
       View Model POJOs (Member B Domain — No eWallet Ledger Coupling)
       ====================================================================== */
    public static class ClaimRecord implements Serializable {
        private final String claimId;
        private final String userId;
        private final String policyholderName;
        private final String policyNumber;
        private final String claimType;
        private BigDecimal amount;
        private final String incidentDate;
        private final String submittedDate;
        private String status;
        private String documentName;
        private String remarks;
        private String officerRemarks;
        private boolean payoutTriggered;

        public ClaimRecord(
            String claimId,
            String userId,
            String policyholderName,
            String policyNumber,
            String claimType,
            BigDecimal amount,
            String incidentDate,
            String submittedDate,
            String status,
            String documentName,
            String remarks,
            String officerRemarks,
            boolean payoutTriggered
        ) {
            this.claimId = claimId;
            this.userId = userId;
            this.policyholderName = policyholderName;
            this.policyNumber = policyNumber;
            this.claimType = claimType;
            this.amount = amount;
            this.incidentDate = incidentDate;
            this.submittedDate = submittedDate;
            this.status = status;
            this.documentName = documentName;
            this.remarks = remarks;
            this.officerRemarks = officerRemarks;
            this.payoutTriggered = payoutTriggered;
        }

        public String getClaimId() { return claimId; }
        public String getUserId() { return userId; }
        public String getPolicyholderName() { return policyholderName; }
        public String getPolicyNumber() { return policyNumber; }
        public String getClaimType() { return claimType; }
        public BigDecimal getAmount() { return amount; }
        public void setAmount(BigDecimal amount) { this.amount = amount; }
        public String getFormattedAmount() { return formatAmountOnly(amount); }
        public String getIncidentDate() { return incidentDate; }
        public String getSubmittedDate() { return submittedDate; }
        public String getStatus() { return status; }
        public void setStatus(String status) { this.status = status; }
        public String getDocumentName() { return documentName; }
        public void setDocumentName(String documentName) { this.documentName = documentName; }
        public String getRemarks() { return remarks; }
        public void setRemarks(String remarks) { this.remarks = remarks; }
        public String getOfficerRemarks() { return officerRemarks; }
        public void setOfficerRemarks(String officerRemarks) { this.officerRemarks = officerRemarks; }
        public boolean isPayoutTriggered() { return payoutTriggered; }
        public void setPayoutTriggered(boolean payoutTriggered) { this.payoutTriggered = payoutTriggered; }
        public boolean isEditable() {
            return "Submitted".equals(status) || "Under Review".equals(status);
        }
    }

    public static class DisbursementRecord implements Serializable {
        private final String payoutRefId;
        private final String claimId;
        private final String userId;
        private final String policyholderName;
        private final String entitlementType;
        private final BigDecimal amount;
        private final String triggeredBy;
        private String lastUpdated;
        private String status;
        private final String approvedTimestamp;
        private final String triggeredTimestamp;
        private String rmitTimestamp;
        private String disbursedTimestamp;
        private String gatewayHash;

        public DisbursementRecord(
            String payoutRefId,
            String claimId,
            String userId,
            String policyholderName,
            String entitlementType,
            BigDecimal amount,
            String triggeredBy,
            String lastUpdated,
            String status,
            String approvedTimestamp,
            String triggeredTimestamp,
            String rmitTimestamp,
            String disbursedTimestamp,
            String gatewayHash
        ) {
            this.payoutRefId = payoutRefId;
            this.claimId = claimId;
            this.userId = userId;
            this.policyholderName = policyholderName;
            this.entitlementType = entitlementType;
            this.amount = amount;
            this.triggeredBy = triggeredBy;
            this.lastUpdated = lastUpdated;
            this.status = status;
            this.approvedTimestamp = approvedTimestamp;
            this.triggeredTimestamp = triggeredTimestamp;
            this.rmitTimestamp = rmitTimestamp;
            this.disbursedTimestamp = disbursedTimestamp;
            this.gatewayHash = gatewayHash;
        }

        public String getPayoutRefId() { return payoutRefId; }
        public String getClaimId() { return claimId; }
        public String getUserId() { return userId; }
        public String getPolicyholderName() { return policyholderName; }
        public String getEntitlementType() { return entitlementType; }
        public BigDecimal getAmount() { return amount; }
        public String getFormattedAmount() { return formatAmountOnly(amount); }
        public String getTriggeredBy() { return triggeredBy; }
        public String getLastUpdated() { return lastUpdated; }
        public void setLastUpdated(String lastUpdated) { this.lastUpdated = lastUpdated; }
        public String getStatus() { return status; }
        public void setStatus(String status) { this.status = status; }
        public String getApprovedTimestamp() { return approvedTimestamp; }
        public String getTriggeredTimestamp() { return triggeredTimestamp; }
        public String getRmitTimestamp() { return rmitTimestamp; }
        public void setRmitTimestamp(String rmitTimestamp) { this.rmitTimestamp = rmitTimestamp; }
        public String getDisbursedTimestamp() { return disbursedTimestamp; }
        public void setDisbursedTimestamp(String disbursedTimestamp) { this.disbursedTimestamp = disbursedTimestamp; }
        public String getGatewayHash() { return gatewayHash; }
        public void setGatewayHash(String gatewayHash) { this.gatewayHash = gatewayHash; }
    }
}
