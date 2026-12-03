package com.kebaboom.etiqa_emoney.service;

import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

@Service
public class EWalletService {

    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    public static class WalletAccount {
        public String walletId, userId;
        public double balance, dailyLimit;
        public String updatedAt;

        public WalletAccount(String walletId, String userId, double balance, double dailyLimit, String updatedAt) {
            this.walletId = walletId;
            this.userId = userId;
            this.balance = balance;
            this.dailyLimit = dailyLimit;
            this.updatedAt = updatedAt;
        }
    }

    public static class LedgerEntry {
        public String txId, walletId, userId, type, category, referenceId, description, timestamp;
        public double amount, balanceAfter;

        public LedgerEntry(String txId, String walletId, String userId, String type, String category,
                           double amount, double balanceAfter, String referenceId, String description, String timestamp) {
            this.txId = txId;
            this.walletId = walletId;
            this.userId = userId;
            this.type = type;         // CREDIT or DEBIT
            this.category = category; // CLAIM, SURPLUS, REFUND, CASHBACK, CASHOUT
            this.amount = amount;
            this.balanceAfter = balanceAfter;
            this.referenceId = referenceId;
            this.description = description;
            this.timestamp = timestamp;
        }
    }

    public static class LinkedBank {
        public String bankId, userId, bankName, accountNumber, holderName, status;

        public LinkedBank(String bankId, String userId, String bankName, String accountNumber, String holderName, String status) {
            this.bankId = bankId;
            this.userId = userId;
            this.bankName = bankName;
            this.accountNumber = accountNumber;
            this.holderName = holderName;
            this.status = status; // VERIFIED
        }
    }

    public static class CashoutRequest {
        public String cashoutId, userId, bankName, accountNumber, gatewayRef, status, requestedAt, processedAt;
        public double amount;

        public CashoutRequest(String cashoutId, String userId, String bankName, String accountNumber,
                              double amount, String gatewayRef, String status, String requestedAt, String processedAt) {
            this.cashoutId = cashoutId;
            this.userId = userId;
            this.bankName = bankName;
            this.accountNumber = accountNumber;
            this.amount = amount;
            this.gatewayRef = gatewayRef;
            this.status = status; // COMPLETED, PROCESSING, FAILED
            this.requestedAt = requestedAt;
            this.processedAt = processedAt;
        }
    }

    private final Map<String, WalletAccount> wallets = new ConcurrentHashMap<>();
    private final List<LedgerEntry> ledger = Collections.synchronizedList(new ArrayList<>());
    private final List<LinkedBank> linkedBanks = Collections.synchronizedList(new ArrayList<>());
    private final List<CashoutRequest> cashouts = Collections.synchronizedList(new ArrayList<>());

    private final AtomicInteger walletSeq = new AtomicInteger(102);
    private final AtomicInteger txSeq = new AtomicInteger(7004);
    private final AtomicInteger bankSeq = new AtomicInteger(303);
    private final AtomicInteger cashoutSeq = new AtomicInteger(8002);

    public EWalletService() {
        // Seed initial eWallet for default customer USR-012
        WalletAccount defaultWallet = new WalletAccount("WLT-101", "USR-012", 850.00, 3000.00, "2026-12-03 09:30:00");
        wallets.put("USR-012", defaultWallet);

        // Seed central ledger entries (newest first)
        ledger.add(new LedgerEntry("TXN-7003", "WLT-101", "USR-012", "DEBIT", "CASHOUT",
                150.00, 850.00, "CSH-8001", "Bank withdrawal to Maybank (•••• 4821)", "2026-12-03 09:30:00"));
        ledger.add(new LedgerEntry("TXN-7002", "WLT-101", "USR-012", "CREDIT", "SURPLUS",
                400.00, 1000.00, "DSB-4998", "Annual Takaful Surplus Distribution", "2026-11-29 14:15:10"));
        ledger.add(new LedgerEntry("TXN-7001", "WLT-101", "USR-012", "CREDIT", "CLAIM",
                600.00, 600.00, "DSB-4990", "Medical Policy Claim Payout", "2026-11-20 11:05:44"));

        // Seed linked bank accounts for USR-012
        linkedBanks.add(new LinkedBank("BNK-301", "USR-012", "Maybank", "114029384821", "AININ SOFIYA", "VERIFIED"));
        linkedBanks.add(new LinkedBank("BNK-302", "USR-012", "CIMB Bank", "704920193310", "AININ SOFIYA", "VERIFIED"));

        // Seed historical cashout record
        cashouts.add(new CashoutRequest("CSH-8001", "USR-012", "Maybank", "114029384821",
                150.00, "FPX-99281A", "COMPLETED", "2026-12-03 09:29:55", "2026-12-03 09:30:00"));
    }

    public WalletAccount getOrCreateWallet(String userId) {
        String id = (userId == null || userId.isBlank()) ? "USR-012" : userId.trim().toUpperCase();
        return wallets.computeIfAbsent(id, k -> new WalletAccount(
                "WLT-" + walletSeq.getAndIncrement(), k, 0.00, 3000.00, LocalDateTime.now().format(TIME_FMT)
        ));
    }

    public List<WalletAccount> getAllWallets() {
        return new ArrayList<>(wallets.values());
    }

    // Credit wallet when disbursement is triggered
    public synchronized void creditWallet(String userId, double amount, String payoutType, String referenceId) {
        if (amount <= 0) return;
        WalletAccount wallet = getOrCreateWallet(userId);
        wallet.balance += amount;
        wallet.updatedAt = LocalDateTime.now().format(TIME_FMT);

        String category = mapCategory(payoutType);
        String txId = "TXN-" + txSeq.getAndIncrement();
        ledger.add(0, new LedgerEntry(
                txId, wallet.walletId, wallet.userId, "CREDIT", category,
                amount, wallet.balance, referenceId, payoutType + " Credited", wallet.updatedAt
        ));
    }

    private String mapCategory(String payoutType) {
        if (payoutType == null) return "CLAIM";
        String upper = payoutType.toUpperCase();
        if (upper.contains("CASHBACK")) return "CASHBACK";
        if (upper.contains("SURPLUS")) return "SURPLUS";
        if (upper.contains("REFUND")) return "REFUND";
        return "CLAIM";
    }

    //  Update daily transaction limit
    public synchronized void updateDailyLimit(String userId, double newLimit) {
        if (newLimit < 100 || newLimit > 50000) {
            throw new IllegalArgumentException("Daily transaction limit must be between RM 100.00 and RM 50,000.00.");
        }
        WalletAccount wallet = getOrCreateWallet(userId);
        wallet.dailyLimit = newLimit;
        wallet.updatedAt = LocalDateTime.now().format(TIME_FMT);
    }

    // Link personal bank account
    public synchronized void linkBankAccount(String userId, String bankName, String accountNumber, String holderName) {
        if (bankName == null || bankName.isBlank() || accountNumber == null || accountNumber.isBlank() || holderName == null || holderName.isBlank()) {
            throw new IllegalArgumentException("All bank account fields are required.");
        }
        String cleanAcc = accountNumber.replaceAll("\\s+", "");
        if (!cleanAcc.matches("\\d{8,16}")) {
            throw new IllegalArgumentException("Bank account number must be 8 to 16 digits.");
        }
        String bankId = "BNK-" + bankSeq.getAndIncrement();
        linkedBanks.add(new LinkedBank(bankId, userId, bankName.trim(), cleanAcc, holderName.trim().toUpperCase(), "VERIFIED"));
    }

    public List<LinkedBank> getBanksForUser(String userId) {
        synchronized (linkedBanks) {
            return linkedBanks.stream().filter(b -> b.userId.equalsIgnoreCase(userId)).toList();
        }
    }

    public List<LedgerEntry> getLedgerForUser(String userId) {
        synchronized (ledger) {
            return ledger.stream().filter(e -> e.userId.equalsIgnoreCase(userId)).toList();
        }
    }

    public List<LedgerEntry> getAllLedgerEntries() {
        synchronized (ledger) {
            return new ArrayList<>(ledger);
        }
    }

    public List<CashoutRequest> getCashoutsForUser(String userId) {
        synchronized (cashouts) {
            return cashouts.stream().filter(c -> c.userId.equalsIgnoreCase(userId)).toList();
        }
    }

    public List<CashoutRequest> getAllCashouts() {
        synchronized (cashouts) {
            return new ArrayList<>(cashouts);
        }
    }

    public double getTodayCashoutTotal(String userId) {
        String todayPrefix = LocalDate.now().toString();
        synchronized (cashouts) {
            return cashouts.stream()
                    .filter(c -> c.userId.equalsIgnoreCase(userId))
                    .filter(c -> "COMPLETED".equals(c.status))
                    .filter(c -> c.requestedAt != null && c.requestedAt.startsWith(todayPrefix))
                    .mapToDouble(c -> c.amount)
                    .sum();
        }
    }

    //Bank Cashout & Direct Transfer System
    public synchronized CashoutRequest processCashout(String userId, String bankId, double amount, String securityPin) {
        // 1. Security Authorization Check
        if (securityPin == null || !securityPin.matches("\\d{6}")) {
            throw new IllegalArgumentException("Security authorization failed: enter a valid 6-digit eWallet PIN.");
        }

        // Validate Linked Bank Account
        LinkedBank targetBank;
        synchronized (linkedBanks) {
            targetBank = linkedBanks.stream()
                    .filter(b -> b.bankId.equals(bankId) && b.userId.equalsIgnoreCase(userId))
                    .findFirst()
                    .orElseThrow(() -> new IllegalArgumentException("Selected bank account not found or unverified."));
        }

        // Validate Balance & Daily Transaction Limit
        WalletAccount wallet = getOrCreateWallet(userId);
        if (amount <= 0) {
            throw new IllegalArgumentException("Withdrawal amount must be greater than RM 0.00.");
        }
        if (amount > wallet.balance) {
            throw new IllegalArgumentException("Insufficient eWallet balance (Available: RM " + String.format("%.2f", wallet.balance) + ").");
        }
        double usedToday = getTodayCashoutTotal(userId);
        if (usedToday + amount > wallet.dailyLimit) {
            double remaining = Math.max(0, wallet.dailyLimit - usedToday);
            throw new IllegalArgumentException("Amount exceeds your daily transaction limit (Remaining today: RM " + String.format("%.2f", remaining) + ").");
        }

        // Deduct Balance & Record Cashout Transfer
        String now = LocalDateTime.now().format(TIME_FMT);
        wallet.balance -= amount;
        wallet.updatedAt = now;

        String cashoutId = "CSH-" + cashoutSeq.getAndIncrement();
        String gatewayRef = "FPX-" + UUID.randomUUID().toString().substring(0, 6).toUpperCase();
        String maskedAcc = "•••• " + targetBank.accountNumber.substring(Math.max(0, targetBank.accountNumber.length() - 4));

        CashoutRequest req = new CashoutRequest(
                cashoutId, userId, targetBank.bankName, targetBank.accountNumber,
                amount, gatewayRef, "COMPLETED", now, now
        );
        cashouts.add(0, req);

        // 5. Record Immutable Ledger Debit Entry
        String txId = "TXN-" + txSeq.getAndIncrement();
        ledger.add(0, new LedgerEntry(
                txId, wallet.walletId, userId, "DEBIT", "CASHOUT",
                amount, wallet.balance, cashoutId,
                "Bank Cashout to " + targetBank.bankName + " (" + maskedAcc + ")", now
        ));

        return req;
    }
}