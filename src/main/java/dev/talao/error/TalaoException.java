package dev.talao.error;

import java.util.UUID;
import org.springframework.http.HttpStatus;

/** A business rule violation, rendered as RFC 7807 problem+json by {@link ProblemHandler}. */
public class TalaoException extends RuntimeException {

    private final String slug;
    private final HttpStatus status;

    private TalaoException(String slug, HttpStatus status, String detail) {
        super(detail);
        this.slug = slug;
        this.status = status;
    }

    public String slug() {
        return slug;
    }

    public HttpStatus status() {
        return status;
    }

    public static TalaoException validation(String detail) {
        return new TalaoException("validation", HttpStatus.UNPROCESSABLE_ENTITY, detail);
    }

    public static TalaoException issuerNotFound(UUID id) {
        return new TalaoException("issuer-not-found", HttpStatus.NOT_FOUND, "issuer " + id + " does not exist");
    }

    public static TalaoException issuerNotFound(String formattedCnpj) {
        return new TalaoException("issuer-not-found", HttpStatus.NOT_FOUND, "no issuer with CNPJ " + formattedCnpj);
    }

    public static TalaoException duplicateIssuer(String formattedCnpj) {
        return new TalaoException("duplicate-issuer", HttpStatus.CONFLICT, "an issuer with CNPJ " + formattedCnpj + " already exists");
    }

    public static TalaoException invoiceNotFound(UUID id) {
        return new TalaoException("invoice-not-found", HttpStatus.NOT_FOUND, "invoice " + id + " does not exist");
    }

    public static TalaoException idempotencyConflict(String key) {
        return new TalaoException("idempotency-conflict", HttpStatus.CONFLICT,
                "Idempotency-Key " + key + " was already used with a different request");
    }

    public static TalaoException invalidIdempotencyKey(int maxLength) {
        return new TalaoException("validation", HttpStatus.BAD_REQUEST,
                "Idempotency-Key must be 1 to " + maxLength + " non-blank characters");
    }

    public static TalaoException invoiceNotCancellable(UUID id, String status) {
        return new TalaoException("invoice-not-cancellable", HttpStatus.CONFLICT,
                "invoice " + id + " is " + status + "; only AUTHORIZED invoices can be cancelled");
    }

    public static TalaoException cancellationWindowClosed(UUID id) {
        return new TalaoException("cancellation-window-closed", HttpStatus.UNPROCESSABLE_ENTITY,
                "invoice " + id + " was authorized more than 24 hours ago and can no longer be cancelled");
    }
}
