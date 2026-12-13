package com.i9core.managemoney.service;

public class DuplicatePayoutException extends BusinessException {
    public DuplicatePayoutException(String message) {
        super(message);
    }
}
