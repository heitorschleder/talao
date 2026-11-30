package dev.talao.fiscal;

/** One line's values: gross = quantity × unit price, net = gross − discount; taxes are computed on net. */
public record ItemTaxes(long grossCents, long netCents, int icmsRateBp, long icmsCents, long pisCents, long cofinsCents) {
}
