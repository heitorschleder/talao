package dev.talao.invoice;

import static dev.talao.invoice.InvoiceFixtures.sale;
import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import dev.talao.PostgresTestBase;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;

class IdempotencyTest extends PostgresTestBase {

    @Autowired
    TestRestTemplate http;

    @Autowired
    JdbcClient jdbc;

    InvoiceFixtures fixtures;
    String issuerId;

    @BeforeEach
    void setUp() {
        fixtures = new InvoiceFixtures(http);
        issuerId = fixtures.newIssuer("SP");
    }

    @Test
    void aRetryReplaysTheSameInvoice() {
        String key = UUID.randomUUID().toString();

        ResponseEntity<JsonNode> first = fixtures.issue(key, sale(issuerId));
        ResponseEntity<JsonNode> retry = fixtures.issue(key, sale(issuerId));

        assertThat(first.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(retry.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(retry.getBody()).isEqualTo(first.getBody());
    }

    @Test
    void theSameKeyWithADifferentBodyIsAConflict() {
        String key = UUID.randomUUID().toString();
        fixtures.issue(key, sale(issuerId));
        Map<String, Object> other = sale(issuerId);
        other.put("series", 2);

        ResponseEntity<JsonNode> response = fixtures.issue(key, other);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(response.getBody().get("type").asText()).isEqualTo("https://talao.dev/problems/idempotency-conflict");
    }

    @Test
    void keysAreScopedToTheIssuer() {
        String key = UUID.randomUUID().toString();
        String otherIssuer = fixtures.newIssuer("SP");

        fixtures.issue(key, sale(issuerId));

        assertThat(fixtures.issue(key, sale(otherIssuer)).getStatusCode()).isEqualTo(HttpStatus.CREATED);
    }

    @Test
    void concurrentDuplicatesCreateOneInvoiceAndConsumeOneNumber() throws Exception {
        String key = UUID.randomUUID().toString();
        int callers = 10;
        CountDownLatch start = new CountDownLatch(1);
        List<Future<ResponseEntity<JsonNode>>> futures = new ArrayList<>();
        try (ExecutorService pool = Executors.newFixedThreadPool(callers)) {
            for (int i = 0; i < callers; i++) {
                futures.add(pool.submit(() -> {
                    start.await();
                    return fixtures.issue(key, sale(issuerId));
                }));
            }
            start.countDown();
            List<ResponseEntity<JsonNode>> responses = new ArrayList<>();
            for (Future<ResponseEntity<JsonNode>> future : futures) {
                responses.add(future.get());
            }

            assertThat(responses).filteredOn(r -> r.getStatusCode() == HttpStatus.CREATED).hasSize(1);
            assertThat(responses).filteredOn(r -> r.getStatusCode() == HttpStatus.OK).hasSize(callers - 1);
            assertThat(responses.stream().map(r -> r.getBody().get("id").asText()).distinct()).hasSize(1);
        }
        Long rows = jdbc.sql("SELECT count(*) FROM invoices WHERE issuer_id = :issuer")
                .param("issuer", UUID.fromString(issuerId)).query(Long.class).single();
        assertThat(rows).isEqualTo(1L);
        assertThat(fixtures.issue(sale(issuerId)).getBody().get("number").asLong()).isEqualTo(2);
    }
}
