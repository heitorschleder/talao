package dev.talao.fiscal;

/** Brazilian federative units with their IBGE codes (the first two digits of an NF-e access key). */
public enum Uf {
    RO(11, Region.NORTH), AC(12, Region.NORTH), AM(13, Region.NORTH), RR(14, Region.NORTH),
    PA(15, Region.NORTH), AP(16, Region.NORTH), TO(17, Region.NORTH),
    MA(21, Region.NORTHEAST), PI(22, Region.NORTHEAST), CE(23, Region.NORTHEAST), RN(24, Region.NORTHEAST),
    PB(25, Region.NORTHEAST), PE(26, Region.NORTHEAST), AL(27, Region.NORTHEAST), SE(28, Region.NORTHEAST),
    BA(29, Region.NORTHEAST),
    MG(31, Region.SOUTHEAST), ES(32, Region.SOUTHEAST), RJ(33, Region.SOUTHEAST), SP(35, Region.SOUTHEAST),
    PR(41, Region.SOUTH), SC(42, Region.SOUTH), RS(43, Region.SOUTH),
    MS(50, Region.CENTER_WEST), MT(51, Region.CENTER_WEST), GO(52, Region.CENTER_WEST), DF(53, Region.CENTER_WEST);

    public enum Region { NORTH, NORTHEAST, CENTER_WEST, SOUTHEAST, SOUTH }

    private final int ibgeCode;
    private final Region region;

    Uf(int ibgeCode, Region region) {
        this.ibgeCode = ibgeCode;
        this.region = region;
    }

    public int ibgeCode() {
        return ibgeCode;
    }

    public Region region() {
        return region;
    }
}
