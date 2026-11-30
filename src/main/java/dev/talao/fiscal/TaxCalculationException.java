package dev.talao.fiscal;

/** An item whose values cannot be taxed: impossible quantity, price or discount, or a value too large for cents in a long. */
public class TaxCalculationException extends RuntimeException {

    public TaxCalculationException(String message) {
        super(message);
    }
}
