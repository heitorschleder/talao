package dev.talao.fiscal;

/** One invoice line as requested: whole units, prices and discount in cents. */
public record ItemInput(long quantity, long unitPriceCents, long discountCents) {
}
