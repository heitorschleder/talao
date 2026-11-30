package dev.talao.fiscal;

import java.time.YearMonth;
import java.util.regex.Pattern;

/**
 * The 44-digit NF-e access key: cUF(2) AAMM(4) CNPJ(14) model 55(2) series(3) number(9)
 * emission type 1(1) random code cNF(8) check digit(1).
 */
public final class AccessKey {

    private static final Pattern DIGITS_44 = Pattern.compile("\\d{44}");
    private static final Pattern DIGITS_14 = Pattern.compile("\\d{14}");
    private static final Pattern DIGITS_8 = Pattern.compile("\\d{8}");
    private static final String MODEL = "55";
    private static final String NORMAL_EMISSION = "1";

    private AccessKey() {
    }

    public static String build(Uf uf, YearMonth issued, String issuerCnpj, int series, long number, String randomCode8) {
        if (!DIGITS_14.matcher(issuerCnpj).matches()) {
            throw new IllegalArgumentException("the access key carries only numeric CNPJs, got " + issuerCnpj);
        }
        if (series < 1 || series > 999) {
            throw new IllegalArgumentException("series must be 1 to 999, got " + series);
        }
        if (number < 1 || number > 999_999_999L) {
            throw new IllegalArgumentException("number must be 1 to 999999999, got " + number);
        }
        if (!DIGITS_8.matcher(randomCode8).matches()) {
            throw new IllegalArgumentException("random code must be 8 digits, got " + randomCode8);
        }
        String first43 = "%02d%02d%02d%s%s%03d%09d%s%s".formatted(uf.ibgeCode(), issued.getYear() % 100,
                issued.getMonthValue(), issuerCnpj, MODEL, series, number, NORMAL_EMISSION, randomCode8);
        return first43 + checkDigit(first43);
    }

    public static boolean isValid(String key) {
        return key != null && DIGITS_44.matcher(key).matches() && checkDigit(key.substring(0, 43)) == key.charAt(43) - '0';
    }

    /** Mod 11 with weights 2..9 cycling from the rightmost digit; 10 and 11 become 0. */
    static int checkDigit(String first43) {
        int sum = 0;
        for (int i = 0; i < first43.length(); i++) {
            int weight = 2 + i % 8;
            sum += (first43.charAt(first43.length() - 1 - i) - '0') * weight;
        }
        int digit = 11 - sum % 11;
        return digit >= 10 ? 0 : digit;
    }
}
