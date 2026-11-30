package dev.talao;

import java.util.concurrent.ThreadLocalRandom;

/** Unique, valid-format values so integration tests sharing one database never collide. */
public final class TestData {

    private static final int[] CNPJ_WEIGHTS = {6, 5, 4, 3, 2, 9, 8, 7, 6, 5, 4, 3, 2};

    private TestData() {
    }

    /** A random numeric CNPJ with correct check digits. */
    public static String cnpj() {
        StringBuilder value = new StringBuilder();
        for (int i = 0; i < 8; i++) {
            value.append(ThreadLocalRandom.current().nextInt(10));
        }
        value.append("0001");
        value.append(cnpjDigit(value));
        value.append(cnpjDigit(value));
        return value.toString();
    }

    private static int cnpjDigit(CharSequence value) {
        int offset = CNPJ_WEIGHTS.length - value.length();
        int sum = 0;
        for (int i = 0; i < value.length(); i++) {
            sum += (value.charAt(i) - '0') * CNPJ_WEIGHTS[offset + i];
        }
        int rest = sum % 11;
        return rest < 2 ? 0 : 11 - rest;
    }
}
