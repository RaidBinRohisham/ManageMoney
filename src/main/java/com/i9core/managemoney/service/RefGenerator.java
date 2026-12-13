package com.i9core.managemoney.service;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.concurrent.ThreadLocalRandom;

public final class RefGenerator {

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyMMdd");

    private RefGenerator() {
    }

    public static String next(String prefix) {
        int random = ThreadLocalRandom.current().nextInt(100000, 999999);
        return prefix + "-" + LocalDate.now().format(DATE) + "-" + random;
    }
}
