package dev.talao.issuer;

import dev.talao.fiscal.TaxRegime;
import dev.talao.fiscal.Uf;
import dev.talao.validation.CleanText;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record CreateIssuerRequest(
        @NotBlank @CleanText String cnpj,
        @NotBlank @CleanText @Size(max = 60) String legalName,
        @NotNull @Pattern(regexp = "\\d{2,14}", message = "must be 2 to 14 digits") String stateRegistration,
        @NotNull Uf uf,
        @NotNull TaxRegime regime) {
}
