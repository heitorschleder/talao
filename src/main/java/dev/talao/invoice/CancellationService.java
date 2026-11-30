package dev.talao.invoice;

import dev.talao.error.TalaoException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/** Cancels authorized invoices within 24 hours of authorization. The XML is kept as issued (ADR 0001). */
@Service
class CancellationService {

    static final Duration WINDOW = Duration.ofHours(24);
    static final int MIN_REASON = 15;
    static final int MAX_REASON = 255;

    private final InvoiceRepository invoices;
    private final InvoiceService invoiceService;
    private final SandboxAuthority authority;
    private final TransactionTemplate tx;
    private final Clock clock;

    CancellationService(InvoiceRepository invoices, InvoiceService invoiceService, SandboxAuthority authority,
            TransactionTemplate tx, Clock clock) {
        this.invoices = invoices;
        this.invoiceService = invoiceService;
        this.authority = authority;
        this.tx = tx;
        this.clock = clock;
    }

    InvoiceView cancel(UUID id, String rawReason) {
        String reason = rawReason.strip();
        if (reason.length() < MIN_REASON || reason.length() > MAX_REASON) {
            throw TalaoException.validation("reason must be " + MIN_REASON + " to " + MAX_REASON + " characters, got " + reason.length());
        }
        tx.executeWithoutResult(status -> {
            InvoiceRepository.CancellationTarget target = invoices.lockForCancellation(id)
                    .orElseThrow(() -> TalaoException.invoiceNotFound(id));
            if (target.status() != InvoiceStatus.AUTHORIZED) {
                throw TalaoException.invoiceNotCancellable(id, target.status().name());
            }
            Instant now = clock.instant().truncatedTo(ChronoUnit.MILLIS);
            if (Duration.between(target.authorizedAt(), now).compareTo(WINDOW) > 0) {
                throw TalaoException.cancellationWindowClosed(id);
            }
            invoices.markCancelled(id, now, reason, authority.protocol(target.issuerUf()));
        });
        return invoiceService.get(id);
    }
}
