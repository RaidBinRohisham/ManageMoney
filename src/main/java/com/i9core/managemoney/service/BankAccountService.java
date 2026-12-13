package com.i9core.managemoney.service;

import com.i9core.managemoney.model.BankAccount;
import com.i9core.managemoney.model.User;
import com.i9core.managemoney.model.WithdrawalStatus;
import com.i9core.managemoney.repository.BankAccountRepository;
import com.i9core.managemoney.repository.WithdrawalRequestRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

@Service
public class BankAccountService {

    public static final List<String> BANKS = List.of("Maybank", "CIMB Bank", "Public Bank", "RHB Bank",
            "Hong Leong Bank", "AmBank", "Bank Islam", "Bank Rakyat", "BSN", "Affin Bank");
    private static final int MAX_ACCOUNTS = 3;

    private final BankAccountRepository bankAccountRepository;
    private final WithdrawalRequestRepository withdrawalRepository;
    private final AuditService auditService;

    public BankAccountService(BankAccountRepository bankAccountRepository, WithdrawalRequestRepository withdrawalRepository,
                              AuditService auditService) {
        this.bankAccountRepository = bankAccountRepository;
        this.withdrawalRepository = withdrawalRepository;
        this.auditService = auditService;
    }

    public List<BankAccount> list(User user) {
        return bankAccountRepository.findByUserAndActiveTrueOrderByIdAsc(user);
    }

    public BankAccount getOwned(User user, Long id) {
        BankAccount acc = bankAccountRepository.findById(id)
                .orElseThrow(() -> new BusinessException("Bank account not found."));
        if (!acc.getUser().getId().equals(user.getId()) || !acc.isActive()) {
            throw new BusinessException("Bank account not found.");
        }
        return acc;
    }

    @Transactional
    public BankAccount add(User user, String bankName, String accountNo, String holderName) {
        if (!BANKS.contains(bankName)) {
            throw new BusinessException("Please choose a supported bank.");
        }
        String number = accountNo == null ? "" : accountNo.replaceAll("[\\s-]", "");
        if (!number.matches("\\d{10,16}")) {
            throw new BusinessException("Account number must be 10 to 16 digits.");
        }
        if (holderName == null || !holderName.trim().equalsIgnoreCase(user.getFullName().trim())) {
            auditService.warn(user.getUsername(), "BANK_NAME_MISMATCH", AuditService.WITHDRAWAL,
                    "Tried to add account under name '" + holderName + "'");
            throw new BusinessException("Account holder name must match your registered name (" + user.getFullName() + ").");
        }
        List<BankAccount> existing = list(user);
        if (existing.size() >= MAX_ACCOUNTS) {
            throw new BusinessException("You can register up to " + MAX_ACCOUNTS + " bank accounts only.");
        }
        if (bankAccountRepository.existsByUserAndAccountNoAndActiveTrue(user, number)) {
            throw new BusinessException("This bank account is already registered.");
        }
        BankAccount acc = new BankAccount();
        acc.setUser(user);
        acc.setBankName(bankName);
        acc.setAccountNo(number);
        acc.setHolderName(user.getFullName());
        acc.setPrimaryAccount(existing.isEmpty());
        acc.setActive(true);
        acc.setCreatedAt(LocalDateTime.now());
        bankAccountRepository.save(acc);
        auditService.info(user.getUsername(), "BANK_ACCOUNT_ADDED", AuditService.WITHDRAWAL,
                bankName + " " + mask(number));
        return acc;
    }

    @Transactional
    public void setPrimary(User user, Long id) {
        BankAccount target = getOwned(user, id);
        for (BankAccount acc : list(user)) {
            acc.setPrimaryAccount(acc.getId().equals(target.getId()));
        }
        auditService.info(user.getUsername(), "BANK_ACCOUNT_PRIMARY", AuditService.WITHDRAWAL,
                target.getBankName() + " " + mask(target.getAccountNo()) + " set as primary");
    }

    @Transactional
    public void remove(User user, Long id) {
        BankAccount acc = getOwned(user, id);
        boolean inUse = withdrawalRepository.findByUserOrderByRequestedAtDesc(user).stream()
                .anyMatch(w -> w.getBankAccount().getId().equals(id)
                        && (w.getStatus() == WithdrawalStatus.PENDING || w.getStatus() == WithdrawalStatus.APPROVED
                        || w.getStatus() == WithdrawalStatus.FAILED));
        if (inUse) {
            throw new BusinessException("This account has a withdrawal in progress and cannot be removed yet.");
        }
        acc.setActive(false);
        if (acc.isPrimaryAccount()) {
            acc.setPrimaryAccount(false);
            list(user).stream().filter(a -> !a.getId().equals(id)).findFirst().ifPresent(a -> a.setPrimaryAccount(true));
        }
        auditService.info(user.getUsername(), "BANK_ACCOUNT_REMOVED", AuditService.WITHDRAWAL,
                acc.getBankName() + " " + mask(acc.getAccountNo()));
    }

    public static String mask(String accountNo) {
        if (accountNo == null || accountNo.length() < 4) {
            return accountNo;
        }
        return "****" + accountNo.substring(accountNo.length() - 4);
    }
}
