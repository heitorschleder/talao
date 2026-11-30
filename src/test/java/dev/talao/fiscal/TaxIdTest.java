package dev.talao.fiscal;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class TaxIdTest {

    @Test
    void acceptsMaskedValidCpf() {
        assertThat(TaxId.parse("529.982.247-25"))
                .contains(new TaxId(TaxId.Kind.CPF, "52998224725"));
    }

    @Test
    void rejectsRepeatedDigits() {
        assertThat(TaxId.parse("111.111.111-11")).isEmpty();
        assertThat(TaxId.parse("00000000000000")).isEmpty();
    }

    @Test
    void acceptsNumericCnpj() {
        assertThat(TaxId.parse("11.222.333/0001-81"))
                .contains(new TaxId(TaxId.Kind.CNPJ, "11222333000181"));
    }

    @Test
    void acceptsAlphanumericCnpjInAnyCase() {
        assertThat(TaxId.parse("12.ABC.345/01DE-35"))
                .contains(new TaxId(TaxId.Kind.CNPJ, "12ABC34501DE35"));
        assertThat(TaxId.parse("12abc34501de35"))
                .contains(new TaxId(TaxId.Kind.CNPJ, "12ABC34501DE35"));
    }

    @Test
    void rejectsWrongCheckDigits() {
        assertThat(TaxId.parse("529.982.247-24")).isEmpty();
        assertThat(TaxId.parse("11.222.333/0001-82")).isEmpty();
        assertThat(TaxId.parse("12.ABC.345/01DE-36")).isEmpty();
    }

    @Test
    void rejectsLettersInCheckDigitsAndOtherShapes() {
        assertThat(TaxId.parse("12.ABC.345/01DE-3A")).isEmpty();
        assertThat(TaxId.parse("5299822472")).isEmpty();
        assertThat(TaxId.parse("")).isEmpty();
        assertThat(TaxId.parse(null)).isEmpty();
        assertThat(TaxId.parse("5299822472X")).isEmpty();
    }

    @Test
    void knowsWhetherItIsNumeric() {
        assertThat(TaxId.parse("11222333000181").orElseThrow().isNumeric()).isTrue();
        assertThat(TaxId.parse("12ABC34501DE35").orElseThrow().isNumeric()).isFalse();
    }

    @Test
    void formatsBothKinds() {
        assertThat(TaxId.parse("52998224725").orElseThrow().formatted()).isEqualTo("529.982.247-25");
        assertThat(TaxId.parse("12abc34501de35").orElseThrow().formatted()).isEqualTo("12.ABC.345/01DE-35");
    }
}
