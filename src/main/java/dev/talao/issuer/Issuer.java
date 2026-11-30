package dev.talao.issuer;

import dev.talao.fiscal.TaxId;
import dev.talao.fiscal.TaxRegime;
import dev.talao.fiscal.Uf;
import java.util.UUID;

/** A company that issues invoices. */
public record Issuer(UUID id, TaxId cnpj, String legalName, String stateRegistration, Uf uf, TaxRegime regime) {
}
