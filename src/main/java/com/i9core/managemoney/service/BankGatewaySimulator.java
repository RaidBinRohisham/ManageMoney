package com.i9core.managemoney.service;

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
}
