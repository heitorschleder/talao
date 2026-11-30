package dev.talao.fiscal;

/** Sums of the item values. Taxes are included in the prices, so the invoice value is products − discount. */
public record InvoiceTotals(long productsCents, long discountCents, long icmsCents, long pisCents, long cofinsCents,
        long invoiceCents) {
}
