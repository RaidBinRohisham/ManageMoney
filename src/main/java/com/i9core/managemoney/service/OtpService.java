package com.i9core.managemoney.service;

import jakarta.servlet.http.HttpSession;
import org.springframework.stereotype.Service;

import java.security.SecureRandom;
import java.time.LocalDateTime;

@Service
public class OtpService {

    private static final int VALID_MINUTES = 5;
    private final SecureRandom random = new SecureRandom();

    public String generate(HttpSession session, String purpose) {
        String code = String.format("%06d", random.nextInt(1_000_000));
        session.setAttribute("otp_" + purpose, code);
        session.setAttribute("otp_" + purpose + "_exp", LocalDateTime.now().plusMinutes(VALID_MINUTES));
        return code;
    }

    public String current(HttpSession session, String purpose) {
        return (String) session.getAttribute("otp_" + purpose);
    }

    public boolean verify(HttpSession session, String purpose, String input) {
        String code = (String) session.getAttribute("otp_" + purpose);
        LocalDateTime exp = (LocalDateTime) session.getAttribute("otp_" + purpose + "_exp");
        if (code == null || exp == null || LocalDateTime.now().isAfter(exp)) {
            return false;
        }
        boolean ok = code.equals(input == null ? "" : input.trim());
        if (ok) {
            session.removeAttribute("otp_" + purpose);
            session.removeAttribute("otp_" + purpose + "_exp");
        }
        return ok;
    }
}
