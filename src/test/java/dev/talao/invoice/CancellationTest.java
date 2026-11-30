package dev.talao.invoice;

import static dev.talao.invoice.InvoiceFixtures.body;
import static dev.talao.invoice.InvoiceFixtures.item;
import static dev.talao.invoice.InvoiceFixtures.sale;
import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import dev.talao.MutableClock;
import dev.talao.PostgresTestBase;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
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
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

@Import(CancellationTest.ClockOverride.class)
class CancellationTest extends PostgresTestBase {

    private static final String REASON = "Pedido cancelado pelo cliente";

    @TestConfiguration
    static class ClockOverride {
        @Bean
        @Primary
        Clock mutableClock() {
            return new MutableClock(Instant.parse("2026-11-30T12:00:00Z"));
        }
    }

    @Autowired
    TestRestTemplate http;

    @Autowired
    Clock clock;

    InvoiceFixtures fixtures;
    String issuerId;

    @BeforeEach
    void setUp() {
        ((MutableClock) clock).set(Instant.parse("2026-11-30T12:00:00Z"));
        fixtures = new InvoiceFixtures(http);
        issuerId = fixtures.newIssuer("SP");
    }

    private String authorizedInvoice() {
        return fixtures.issue(sale(issuerId)).getBody().get("id").asText();
    }

    private ResponseEntity<JsonNode> cancel(String id, String reason) {
        return http.postForEntity("/invoices/" + id + "/cancellation", Map.of("reason", reason), JsonNode.class);
    }

    private void advance(Duration duration) {
        ((MutableClock) clock).advance(duration);
    }

    @Test
    void cancelsWithinTheWindow() {
        String id = authorizedInvoice();
        advance(Duration.ofHours(1));

        ResponseEntity<JsonNode> response = cancel(id, "  " + REASON + "  ");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        JsonNode invoice = response.getBody();
        assertThat(invoice.get("status").asText()).isEqualTo("CANCELLED");
        assertThat(invoice.at("/cancellation/reason").asText()).isEqualTo(REASON);
        assertThat(invoice.at("/cancellation/at").asText()).isEqualTo("2026-11-30T13:00:00Z");
        assertThat(invoice.at("/cancellation/protocol").asText()).hasSize(15).startsWith("135");
        assertThat(invoice.at("/cancellation/protocol").asText()).isNotEqualTo(invoice.get("protocol").asText());
        assertThat(http.getForObject("/invoices/" + id, JsonNode.class)).isEqualTo(invoice);
    }

    @Test
    void exactlyTwentyFourHoursIsStillAllowed() {
        String id = authorizedInvoice();
        advance(Duration.ofHours(24));

        assertThat(cancel(id, REASON).getStatusCode()).isEqualTo(HttpStatus.OK);
    }

    @Test
    void oneSecondLaterTheWindowIsClosed() {
        String id = authorizedInvoice();
        advance(Duration.ofHours(24).plusSeconds(1));

        ResponseEntity<JsonNode> response = cancel(id, REASON);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(response.getBody().get("type").asText()).isEqualTo("https://talao.dev/problems/cancellation-window-closed");
    }

    @Test
    void cancellingTwiceIsAConflict() {
        String id = authorizedInvoice();
        cancel(id, REASON);

        ResponseEntity<JsonNode> again = cancel(id, REASON);

        assertThat(again.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(again.getBody().get("type").asText()).isEqualTo("https://talao.dev/problems/invoice-not-cancellable");
        assertThat(again.getBody().get("detail").asText()).contains("CANCELLED");
    }

    @Test
    void aRejectedInvoiceCannotBeCancelled() {
        String id = fixtures.issue(body(issuerId, "SP", List.of(item("6102", 1, 100, 0)))).getBody().get("id").asText();

        ResponseEntity<JsonNode> response = cancel(id, REASON);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(response.getBody().get("detail").asText()).contains("REJECTED");
    }

    @Test
    void reasonMustBe15To255CharactersAfterTrimming() {
        String id = authorizedInvoice();

        assertThat(cancel(id, "   " + "x".repeat(14) + "   ").getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(cancel(id, "x".repeat(256)).getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(cancel(id, "x".repeat(255)).getStatusCode()).isEqualTo(HttpStatus.OK);
    }

    @Test
    void unknownInvoiceIs404() {
        assertThat(cancel(UUID.randomUUID().toString(), REASON).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    void concurrentCancellationsSucceedOnce() throws Exception {
        String id = authorizedInvoice();
        CountDownLatch start = new CountDownLatch(1);
        List<Future<ResponseEntity<JsonNode>>> futures = new ArrayList<>();
        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            for (int i = 0; i < 2; i++) {
                futures.add(pool.submit(() -> {
                    start.await();
                    return cancel(id, REASON);
                }));
            }
            start.countDown();
            List<HttpStatus> statuses = new ArrayList<>();
            for (Future<ResponseEntity<JsonNode>> future : futures) {
                statuses.add((HttpStatus) future.get().getStatusCode());
            }
            assertThat(statuses).containsExactlyInAnyOrder(HttpStatus.OK, HttpStatus.CONFLICT);
        }
    }
}
