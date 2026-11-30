package dev.talao.issuer;

import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Hands out invoice numbers per issuer and series. The counter row stays locked until the caller's
 * transaction ends, so concurrent invoices queue on it, and a rollback gives the number back (ADR 0002).
 */
@Component
public class SeriesCounter {

    private final JdbcClient jdbc;

    SeriesCounter(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public long next(UUID issuerId, int series) {
        // Creating the row first means the lock below always has a row to lock, even for a new series.
        jdbc.sql("INSERT INTO series_counters (issuer_id, series) VALUES (:issuer, :series) ON CONFLICT DO NOTHING")
                .param("issuer", issuerId)
                .param("series", series)
                .update();
        long number = jdbc.sql("SELECT next_number FROM series_counters WHERE issuer_id = :issuer AND series = :series FOR UPDATE")
                .param("issuer", issuerId)
                .param("series", series)
                .query(Long.class)
                .single();
        jdbc.sql("UPDATE series_counters SET next_number = next_number + 1 WHERE issuer_id = :issuer AND series = :series")
                .param("issuer", issuerId)
                .param("series", series)
                .update();
        return number;
    }
}
