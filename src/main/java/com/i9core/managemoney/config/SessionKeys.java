package com.i9core.managemoney.config;

public final class SessionKeys {

    public static final String USER_ID = "USER_ID";
    public static final String MFA_OK = "MFA_OK";
    public static final String CURRENT_USER = "currentUser";
    /** M7 UC018: wrong OTP codes entered during the current login. */
    public static final String MFA_FAILS = "MFA_FAILS";
    /** M7 MC003: blocked access attempts in the current session. */
    public static final String BYPASS_COUNT = "BYPASS_COUNT";
    /** M7: User.sessionVersion at sign-in; a different value means "signed out everywhere". */
    public static final String SESSION_VERSION = "SESSION_VERSION";

    private SessionKeys() {
    }
}
