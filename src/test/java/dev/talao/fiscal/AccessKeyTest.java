package dev.talao.fiscal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.time.YearMonth;
import org.junit.jupiter.api.Test;

class AccessKeyTest {

    // DV 2 was computed independently (mod 11, weights 2..9 from the right) when the plan was written.
    private static final String KEY = "35261111222333000181550010000001231456789012";

    @Test
    void buildsTheKnownKey() {
        String key = AccessKey.build(Uf.SP, YearMonth.of(2026, 11), "11222333000181", 1, 123, "45678901");

        assertThat(key).isEqualTo(KEY);
        assertThat(AccessKey.isValid(key)).isTrue();
    }

    @Test
    void anySingleDigitChangeInvalidatesTheKey() {
        for (int i = 0; i < KEY.length(); i++) {
            char original = KEY.charAt(i);
            char changed = original == '9' ? '0' : (char) (original + 1);
            String tampered = KEY.substring(0, i) + changed + KEY.substring(i + 1);
            assertThat(AccessKey.isValid(tampered)).as("digit %d changed", i).isFalse();
        }
    }

    @Test
    void rejectsWrongShapes() {
        assertThat(AccessKey.isValid(KEY.substring(1))).isFalse();
        assertThat(AccessKey.isValid(KEY.substring(0, 43) + "X")).isFalse();
        assertThat(AccessKey.isValid(null)).isFalse();
    }

    @Test
    void rejectsValuesThatDoNotFitTheLayout() {
        YearMonth month = YearMonth.of(2026, 11);
        assertThatIllegalArgumentException()
                .isThrownBy(() -> AccessKey.build(Uf.SP, month, "11222333000181", 1000, 1, "45678901"));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> AccessKey.build(Uf.SP, month, "11222333000181", 0, 1, "45678901"));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> AccessKey.build(Uf.SP, month, "11222333000181", 1, 1_000_000_000L, "45678901"));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> AccessKey.build(Uf.SP, month, "11222333000181", 1, 0, "45678901"));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> AccessKey.build(Uf.SP, month, "12ABC34501DE35", 1, 1, "45678901"));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> AccessKey.build(Uf.SP, month, "11222333000181", 1, 1, "4567890"));
    }
}
