package dev.talao.fiscal;

import java.util.EnumSet;
import java.util.Set;

/**
 * Sandbox rates in basis points, not tax advice. Real internal ICMS rates differ per state and product;
 * the sandbox uses one flat internal rate and the two interstate rates of Senate Resolution 22/1989.
 */
public final class TaxRates {

    static final int ICMS_INTERNAL_BP = 1800;
    static final int ICMS_INTERSTATE_BP = 1200;
    static final int ICMS_INTERSTATE_REDUCED_BP = 700;
    static final int PIS_BP = 165;
    static final int COFINS_BP = 760;

    private static final Set<Uf.Region> REDUCED_DESTINATION_REGIONS =
            EnumSet.of(Uf.Region.NORTH, Uf.Region.NORTHEAST, Uf.Region.CENTER_WEST);

    private TaxRates() {
    }

    /**
     * 18% inside a state. Between states, 7% from the South and Southeast (except Espírito Santo)
     * to the North, Northeast, Center-West and Espírito Santo; 12% otherwise.
     */
    static int icmsRateBp(Uf origin, Uf destination) {
        if (origin == destination) {
            return ICMS_INTERNAL_BP;
        }
        boolean richOrigin = (origin.region() == Uf.Region.SOUTH || origin.region() == Uf.Region.SOUTHEAST) && origin != Uf.ES;
        boolean reducedDestination = REDUCED_DESTINATION_REGIONS.contains(destination.region()) || destination == Uf.ES;
        return richOrigin && reducedDestination ? ICMS_INTERSTATE_REDUCED_BP : ICMS_INTERSTATE_BP;
    }
}
