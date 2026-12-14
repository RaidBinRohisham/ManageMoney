package com.i9core.managemoney.service;

import com.i9core.managemoney.model.TopUpRequest;
import com.i9core.managemoney.model.WithdrawalRequest;
import org.springframework.stereotype.Component;

@Component
public class BankGatewaySimulator {

    public Result transfer(WithdrawalRequest w) {
        String acc = w.getBankAccount().getAccountNo();
        if (acc.endsWith("00")) {
            return new Result(false, "Beneficiary account closed or invalid (bank response code 14)");
        }
        if (acc.endsWith("0") && w.getRetryCount() == 0) {
            return new Result(false, "Bank host timeout (response code 91)");
        }
        return new Result(true, "Credited successfully");
    }

    public record Result(boolean success, String message) {
    }

    /**
     * M7 UC017 "Process fund transfer": debit the customer's bank account for a wallet top-up.
     * Demo rules, by the last digits of the bank account number:
     * 99 = account closed (not retryable), 00 = insufficient funds (retryable, keeps failing),
     * 0 = bank host timeout on the first attempt only (succeeds on retry), anything else succeeds.
     */
    public DebitResult debitCustomer(TopUpRequest t) {
        String acc = t.getBankAccount().getAccountNo();
        if (acc.endsWith("99")) {
            return new DebitResult(false, false, "Bank account closed (response code 14)");
        }
        if (acc.endsWith("00")) {
            return new DebitResult(false, true, "Insufficient funds in bank account (response code 51)");
        }
        if (acc.endsWith("0") && t.getRetryCount() == 0) {
            return new DebitResult(false, true, "Bank host timeout (response code 91)");
        }
        return new DebitResult(true, false, "Debited from bank successfully");
    }

    public record DebitResult(boolean success, boolean retryable, String message) {
    }
}
