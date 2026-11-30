package dev.talao.fiscal;

import static dev.talao.fiscal.TaxRegime.LUCRO_REAL;
import static dev.talao.fiscal.TaxRegime.SIMPLES_NACIONAL;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.junit.jupiter.api.Test;

class TaxCalculatorTest {

    @Test
    void simplesNacionalHighlightsNoTax() {
        ItemTaxes taxes = TaxCalculator.item(SIMPLES_NACIONAL, Uf.SP, Uf.SP, new ItemInput(3, 1990, 0));

        assertThat(taxes).isEqualTo(new ItemTaxes(5970, 5970, 0, 0, 0, 0));
    }

    @Test
    void lucroRealSameStateRoundsEachTaxHalfUp() {
        ItemTaxes taxes = TaxCalculator.item(LUCRO_REAL, Uf.SP, Uf.SP, new ItemInput(3, 1990, 0));

        // ICMS 5970 × 18% = 1074.6 → 1075; PIS × 1.65% = 98.505 → 99; COFINS × 7.6% = 453.72 → 454.
        assertThat(taxes).isEqualTo(new ItemTaxes(5970, 5970, 1800, 1075, 99, 454));
    }

    @Test
    void taxesApplyToTheNetValueAfterDiscount() {
        ItemTaxes taxes = TaxCalculator.item(LUCRO_REAL, Uf.SP, Uf.SP, new ItemInput(1, 10000, 2000));

        assertThat(taxes).isEqualTo(new ItemTaxes(10000, 8000, 1800, 1440, 132, 608));
    }

    @Test
    void interstateRatesFollowTheOriginAndDestinationRegions() {
        assertThat(TaxRates.icmsRateBp(Uf.SP, Uf.BA)).isEqualTo(700);
        assertThat(TaxRates.icmsRateBp(Uf.PR, Uf.ES)).isEqualTo(700);
        assertThat(TaxRates.icmsRateBp(Uf.SP, Uf.RJ)).isEqualTo(1200);
        assertThat(TaxRates.icmsRateBp(Uf.ES, Uf.BA)).isEqualTo(1200);
        assertThat(TaxRates.icmsRateBp(Uf.RS, Uf.SP)).isEqualTo(1200);
        assertThat(TaxRates.icmsRateBp(Uf.BA, Uf.SP)).isEqualTo(1200);
        assertThat(TaxRates.icmsRateBp(Uf.RJ, Uf.RJ)).isEqualTo(1800);
    }

    @Test
    void totalsAreSumsOfItemValuesNotRecomputed() {
        ItemTaxes tenCents = TaxCalculator.item(LUCRO_REAL, Uf.SP, Uf.SP, new ItemInput(1, 10, 0));
        assertThat(tenCents.icmsCents()).isEqualTo(2); // 1.8 → 2

        InvoiceTotals totals = TaxCalculator.totals(List.of(tenCents, tenCents, tenCents));

        // 30 × 18% would be 5 (and COFINS 2); the invoice shows the sums of the item values.
        assertThat(totals).isEqualTo(new InvoiceTotals(30, 0, 6, 0, 3, 30));
    }

    @Test
    void invoiceValueIsProductsMinusDiscount() {
        InvoiceTotals totals = TaxCalculator.totals(List.of(
                TaxCalculator.item(LUCRO_REAL, Uf.SP, Uf.SP, new ItemInput(3, 1990, 0)),
                TaxCalculator.item(LUCRO_REAL, Uf.SP, Uf.SP, new ItemInput(1, 10000, 2000))));

        assertThat(totals).isEqualTo(new InvoiceTotals(15970, 2000, 2515, 231, 1062, 13970));
    }

    @Test
    void overflowIsAnErrorNotAWrappedValue() {
        assertThatThrownBy(() -> TaxCalculator.item(LUCRO_REAL, Uf.SP, Uf.SP, new ItemInput(Long.MAX_VALUE / 2, 3, 0)))
                .isInstanceOf(TaxCalculationException.class);
        // The gross fits but gross × rate does not.
        assertThatThrownBy(() -> TaxCalculator.item(LUCRO_REAL, Uf.SP, Uf.SP, new ItemInput(1, Long.MAX_VALUE / 1000, 0)))
                .isInstanceOf(TaxCalculationException.class);
        ItemTaxes huge = new ItemTaxes(Long.MAX_VALUE, Long.MAX_VALUE, 0, 0, 0, 0);
        assertThatThrownBy(() -> TaxCalculator.totals(List.of(huge, huge)))
                .isInstanceOf(TaxCalculationException.class);
    }

    @Test
    void rejectsImpossibleQuantitiesPricesAndDiscounts() {
        assertThatThrownBy(() -> TaxCalculator.item(LUCRO_REAL, Uf.SP, Uf.SP, new ItemInput(0, 100, 0)))
                .isInstanceOf(TaxCalculationException.class).hasMessageContaining("quantity");
        assertThatThrownBy(() -> TaxCalculator.item(LUCRO_REAL, Uf.SP, Uf.SP, new ItemInput(1, 0, 0)))
                .isInstanceOf(TaxCalculationException.class).hasMessageContaining("unit price");
        assertThatThrownBy(() -> TaxCalculator.item(LUCRO_REAL, Uf.SP, Uf.SP, new ItemInput(1, 100, 101)))
                .isInstanceOf(TaxCalculationException.class).hasMessageContaining("discount");
        assertThatThrownBy(() -> TaxCalculator.item(LUCRO_REAL, Uf.SP, Uf.SP, new ItemInput(1, 100, -1)))
                .isInstanceOf(TaxCalculationException.class).hasMessageContaining("discount");
    }
}
