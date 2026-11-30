package dev.talao.invoice;

import dev.talao.fiscal.Uf;
import dev.talao.validation.CleanText;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;

/**
 * An invoice to issue. Shape is checked here (422 before anything is numbered); fiscal rules such as
 * check digits, NCM and CFOP are the sandbox authority's job and produce a numbered REJECTED invoice.
 */
public record IssueInvoiceRequest(
        @NotNull UUID issuerId,
        @Min(1) @Max(999) int series,
        @Valid @NotNull Recipient recipient,
        @NotEmpty @Size(max = 99) List<@Valid @NotNull Item> items) {

    public record Recipient(
            @CleanText @NotBlank @Size(max = 18) String taxId,
            @CleanText @NotBlank @Size(max = 60) String name,
            @NotNull Uf uf) {
    }

    public record Item(
            @CleanText @NotBlank @Size(max = 60) String sku,
            @CleanText @NotBlank @Size(max = 120) String description,
            @CleanText @NotBlank @Size(max = 8) String ncm,
            @CleanText @NotBlank @Size(max = 4) String cfop,
            long quantity,
            long unitPriceCents,
            long discountCents) {
    }
}
