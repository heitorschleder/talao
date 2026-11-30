package dev.talao.invoice;

import jakarta.validation.constraints.NotNull;

/** @param reason 15 to 255 characters after trimming, as the NF-e cancellation event requires */
public record CancelInvoiceRequest(@NotNull String reason) {
}
