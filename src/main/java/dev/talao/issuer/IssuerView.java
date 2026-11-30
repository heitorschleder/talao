package dev.talao.issuer;

import dev.talao.fiscal.TaxRegime;
import dev.talao.fiscal.Uf;
import java.util.UUID;

public record IssuerView(UUID id, String cnpj, String legalName, String stateRegistration, Uf uf, TaxRegime regime) {

    static IssuerView of(Issuer issuer) {
        return new IssuerView(issuer.id(), issuer.cnpj().formatted(), issuer.legalName(), issuer.stateRegistration(),
                issuer.uf(), issuer.regime());
    }
}
