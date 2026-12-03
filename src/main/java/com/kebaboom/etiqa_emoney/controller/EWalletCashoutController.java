package com.kebaboom.etiqa_emoney.controller;

import com.kebaboom.etiqa_emoney.service.EWalletService;
import jakarta.servlet.http.HttpSession;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
public class EWalletCashoutController {

    private final EWalletService eWalletService;

    public EWalletCashoutController(EWalletService eWalletService) {
        this.eWalletService = eWalletService;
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

    // --- MODULE 5: EWALLET ACCOUNT & LEDGER MANAGEMENT ---
    @GetMapping("/wallet")
    public String viewWallet(@RequestParam(defaultValue = "CUSTOMER") String role,
                             @RequestParam(defaultValue = "ALL") String category,
                             HttpSession session,
                             Model model) {
        String normalizedRole = "OFFICER".equalsIgnoreCase(role) ? "OFFICER" : "CUSTOMER";
        String currentUserId = resolveUserId(session, normalizedRole);
        String selectedCategory = category.trim().toUpperCase();

        if ("OFFICER".equals(normalizedRole)) {
            var allLedger = eWalletService.getAllLedgerEntries().stream()
                    .filter(e -> "ALL".equals(selectedCategory) || selectedCategory.equals(e.category))
                    .toList();
            model.addAttribute("allWallets", eWalletService.getAllWallets());
            model.addAttribute("ledgerEntries", allLedger);
        } else {
            var wallet = eWalletService.getOrCreateWallet(currentUserId);
            var userLedger = eWalletService.getLedgerForUser(currentUserId).stream()
                    .filter(e -> "ALL".equals(selectedCategory) || selectedCategory.equals(e.category))
                    .toList();
            model.addAttribute("wallet", wallet);
            model.addAttribute("ledgerEntries", userLedger);
            model.addAttribute("linkedBanks", eWalletService.getBanksForUser(currentUserId));
            model.addAttribute("todayCashoutUsed", eWalletService.getTodayCashoutTotal(currentUserId));
        }

        model.addAttribute("role", normalizedRole);
        model.addAttribute("currentUserId", currentUserId);
        model.addAttribute("selectedCategory", selectedCategory);
        return "wallet";
    }

    @PostMapping("/wallet/limit")
    public String updateDailyLimit(@RequestParam double dailyLimit,
                                   HttpSession session,
                                   RedirectAttributes redirectAttributes) {
        String currentUserId = resolveUserId(session, "CUSTOMER");
        try {
            eWalletService.updateDailyLimit(currentUserId, dailyLimit);
            redirectAttributes.addFlashAttribute("flashMessage",
                    "Daily transaction limit updated to RM " + String.format("%.2f", dailyLimit) + ".");
        } catch (IllegalArgumentException ex) {
            redirectAttributes.addFlashAttribute("flashType", "error");
            redirectAttributes.addFlashAttribute("flashMessage", ex.getMessage());
        }
        return "redirect:/wallet?role=CUSTOMER";
    }

    @PostMapping("/wallet/banks/add")
    public String addBankAccount(@RequestParam String bankName,
                                 @RequestParam String accountNumber,
                                 @RequestParam String holderName,
                                 HttpSession session,
                                 RedirectAttributes redirectAttributes) {
        String currentUserId = resolveUserId(session, "CUSTOMER");
        try {
            eWalletService.linkBankAccount(currentUserId, bankName, accountNumber, holderName);
            redirectAttributes.addFlashAttribute("flashMessage",
                    bankName + " account linked and verified for direct bank transfers.");
        } catch (IllegalArgumentException ex) {
            redirectAttributes.addFlashAttribute("flashType", "error");
            redirectAttributes.addFlashAttribute("flashMessage", ex.getMessage());
        }
        return "redirect:/wallet?role=CUSTOMER";
    }

    // --- MODULE 6: BANK CASHOUT & DIRECT TRANSFER SYSTEM ---
    @GetMapping("/cashout")
    public String viewCashout(@RequestParam(defaultValue = "CUSTOMER") String role,
                              HttpSession session,
                              Model model) {
        String normalizedRole = "OFFICER".equalsIgnoreCase(role) ? "OFFICER" : "CUSTOMER";
        String currentUserId = resolveUserId(session, normalizedRole);

        if ("OFFICER".equals(normalizedRole)) {
            model.addAttribute("cashouts", eWalletService.getAllCashouts());
        } else {
            var wallet = eWalletService.getOrCreateWallet(currentUserId);
            double usedToday = eWalletService.getTodayCashoutTotal(currentUserId);
            model.addAttribute("wallet", wallet);
            model.addAttribute("linkedBanks", eWalletService.getBanksForUser(currentUserId));
            model.addAttribute("cashouts", eWalletService.getCashoutsForUser(currentUserId));
            model.addAttribute("todayCashoutUsed", usedToday);
            model.addAttribute("remainingDailyLimit", Math.max(0, wallet.dailyLimit - usedToday));
        }

        model.addAttribute("role", normalizedRole);
        model.addAttribute("currentUserId", currentUserId);
        return "cashout";
    }

    @PostMapping("/cashout/submit")
    public String submitCashout(@RequestParam String bankId,
                                @RequestParam double amount,
                                @RequestParam String securityPin,
                                HttpSession session,
                                RedirectAttributes redirectAttributes) {
        String currentUserId = resolveUserId(session, "CUSTOMER");
        try {
            var req = eWalletService.processCashout(currentUserId, bankId, amount, securityPin);
            redirectAttributes.addFlashAttribute("flashMessage",
                    "Cashout " + req.cashoutId + " of RM " + String.format("%.2f", req.amount)
                            + " transferred via gateway (" + req.gatewayRef + ").");
        } catch (IllegalArgumentException ex) {
            redirectAttributes.addFlashAttribute("flashType", "error");
            redirectAttributes.addFlashAttribute("flashMessage", ex.getMessage());
        }
        return "redirect:/cashout?role=CUSTOMER";
    }
}