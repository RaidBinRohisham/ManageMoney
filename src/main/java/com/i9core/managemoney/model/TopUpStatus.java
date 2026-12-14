package com.i9core.managemoney.model;

/** M7 UC017: life cycle of a wallet top-up from the customer's bank account. */
public enum TopUpStatus {
    PENDING, SUCCESSFUL, FAILED, PERMANENTLY_FAILED, CANCELLED
}
