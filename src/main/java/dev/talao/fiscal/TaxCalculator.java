package dev.talao.fiscal;

import java.util.List;
import java.util.function.LongSupplier;

/**
 * Item taxes in integer cents. Each tax is rounded half-up to the cent per item, and invoice totals
 * are sums of the item values, so the lines always add up to the totals printed on the invoice.
 */
public final class TaxCalculator {

    private TaxCalculator() {
    }

    public static ItemTaxes item(TaxRegime regime, Uf origin, Uf destination, ItemInput in) {
        if (in.quantity() < 1) {
            throw new TaxCalculationException("quantity must be at least 1, got " + in.quantity());
        }
        if (in.unitPriceCents() < 1) {
            throw new TaxCalculationException("unit price must be at least 1 cent, got " + in.unitPriceCents());
        }
        long gross = exact(() -> Math.multiplyExact(in.quantity(), in.unitPriceCents()), "quantity × unit price");
        if (in.discountCents() < 0 || in.discountCents() > gross) {
            throw new TaxCalculationException("discount must be between 0 and the item value " + gross + ", got " + in.discountCents());
        }
        long net = gross - in.discountCents();
        if (regime == TaxRegime.SIMPLES_NACIONAL) {
            return new ItemTaxes(gross, net, 0, 0, 0, 0);
        }
        int icmsRate = TaxRates.icmsRateBp(origin, destination);
        return new ItemTaxes(gross, net, icmsRate, percent(net, icmsRate), percent(net, TaxRates.PIS_BP), percent(net, TaxRates.COFINS_BP));
    }

    public static InvoiceTotals totals(List<ItemTaxes> items) {
        long products = 0;
        long discount = 0;
        long icms = 0;
        long pis = 0;
        long cofins = 0;
        try {
            for (ItemTaxes item : items) {
                products = Math.addExact(products, item.grossCents());
                discount = Math.addExact(discount, item.grossCents() - item.netCents());
                icms = Math.addExact(icms, item.icmsCents());
                pis = Math.addExact(pis, item.pisCents());
                cofins = Math.addExact(cofins, item.cofinsCents());
            }
        } catch (ArithmeticException e) {
            throw new TaxCalculationException("invoice total is too large");
        }
        return new InvoiceTotals(products, discount, icms, pis, cofins, products - discount);
    }

    /** base × rate / 10000, half-up. */
    private static long percent(long base, int rateBp) {
        long scaled = exact(() -> Math.addExact(Math.multiplyExact(base, rateBp), 5000), "tax on " + base);
        return scaled / 10_000;
    }

    private static long exact(LongSupplier computation, String what) {
        try {
            return computation.getAsLong();
        } catch (ArithmeticException e) {
            throw new TaxCalculationException(what + " is too large");
        }
    }
}
