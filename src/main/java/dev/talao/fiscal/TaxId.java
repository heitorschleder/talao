package dev.talao.fiscal;

import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * A Brazilian taxpayer ID: CPF (people, 11 digits) or CNPJ (companies, 14 characters).
 * CNPJs may be alphanumeric (IN RFB 2.229/2024): the first 12 characters are 0-9 or A-Z and
 * each counts as its ASCII code minus 48 in the check digits, so numeric CNPJs validate the same way.
 *
 * @param value normalized: no mask, upper case
 */
public record TaxId(Kind kind, String value) {

    public enum Kind { CPF, CNPJ }

    private static final Pattern MASK = Pattern.compile("[.\\-/\\s]");
    private static final Pattern CPF = Pattern.compile("\\d{11}");
    private static final Pattern CNPJ = Pattern.compile("[0-9A-Z]{12}\\d{2}");
    private static final int[] CNPJ_WEIGHTS = {6, 5, 4, 3, 2, 9, 8, 7, 6, 5, 4, 3, 2};

    /** Empty when the value is not a CPF or CNPJ with valid check digits. */
    public static Optional<TaxId> parse(String raw) {
        if (raw == null) {
            return Optional.empty();
        }
        String value = MASK.matcher(raw).replaceAll("").toUpperCase(Locale.ROOT);
        if (allSame(value)) {
            return Optional.empty();
        }
        if (CPF.matcher(value).matches() && cpfCheckDigitsMatch(value)) {
            return Optional.of(new TaxId(Kind.CPF, value));
        }
        if (CNPJ.matcher(value).matches() && cnpjCheckDigitsMatch(value)) {
            return Optional.of(new TaxId(Kind.CNPJ, value));
        }
        return Optional.empty();
    }

    /** True for CPFs and for CNPJs made only of digits. */
    public boolean isNumeric() {
        return value.chars().allMatch(Character::isDigit);
    }

    /** 000.000.000-00 or 00.000.000/0000-00. */
    public String formatted() {
        return switch (kind) {
            case CPF -> value.substring(0, 3) + "." + value.substring(3, 6) + "." + value.substring(6, 9) + "-" + value.substring(9);
            case CNPJ -> value.substring(0, 2) + "." + value.substring(2, 5) + "." + value.substring(5, 8) + "/"
                    + value.substring(8, 12) + "-" + value.substring(12);
        };
    }

    private static boolean allSame(String value) {
        return !value.isEmpty() && value.chars().allMatch(c -> c == value.charAt(0));
    }

    private static boolean cpfCheckDigitsMatch(String digits) {
        return cpfDigit(digits, 9) == digits.charAt(9) - '0' && cpfDigit(digits, 10) == digits.charAt(10) - '0';
    }

    private static int cpfDigit(String digits, int length) {
        int sum = 0;
        for (int i = 0; i < length; i++) {
            sum += (digits.charAt(i) - '0') * (length + 1 - i);
        }
        int rest = sum % 11;
        return rest < 2 ? 0 : 11 - rest;
    }

    private static boolean cnpjCheckDigitsMatch(String value) {
        return cnpjDigit(value, 12) == value.charAt(12) - '0' && cnpjDigit(value, 13) == value.charAt(13) - '0';
    }

    private static int cnpjDigit(String value, int length) {
        int offset = CNPJ_WEIGHTS.length - length;
        int sum = 0;
        for (int i = 0; i < length; i++) {
            sum += (value.charAt(i) - '0') * CNPJ_WEIGHTS[offset + i];
        }
        int rest = sum % 11;
        return rest < 2 ? 0 : 11 - rest;
    }
}
