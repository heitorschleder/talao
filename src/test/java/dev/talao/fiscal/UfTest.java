package dev.talao.fiscal;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class UfTest {

    @Test
    void hasAllStatesWithIbgeCodesAndRegions() {
        assertThat(Uf.values()).hasSize(27);
        assertThat(Uf.SP.ibgeCode()).isEqualTo(35);
        assertThat(Uf.AC.ibgeCode()).isEqualTo(12);
        assertThat(Uf.DF.ibgeCode()).isEqualTo(53);
        assertThat(Uf.RS.region()).isEqualTo(Uf.Region.SOUTH);
        assertThat(Uf.DF.region()).isEqualTo(Uf.Region.CENTER_WEST);
        assertThat(Uf.ES.region()).isEqualTo(Uf.Region.SOUTHEAST);
        assertThat(Uf.BA.region()).isEqualTo(Uf.Region.NORTHEAST);
    }
}
