package dev.talao.invoice;

import static dev.talao.invoice.InvoiceFixtures.body;
import static dev.talao.invoice.InvoiceFixtures.item;
import static dev.talao.invoice.InvoiceFixtures.sale;
import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import dev.talao.PostgresTestBase;
import dev.talao.fiscal.AccessKey;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

class InvoiceApiTest extends PostgresTestBase {

    @Autowired
    TestRestTemplate http;

    InvoiceFixtures fixtures;
    String issuerId;

    @BeforeEach
    void setUp() {
        fixtures = new InvoiceFixtures(http);
        issuerId = fixtures.newIssuer("SP");
    }

    @Test
    void issuesAnAuthorizedInvoiceWithTaxesAndAccessKey() {
        ResponseEntity<JsonNode> response = fixtures.issue(sale(issuerId));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        JsonNode invoice = response.getBody();
        assertThat(response.getHeaders().getLocation()).hasPath("/invoices/" + invoice.get("id").asText());
        assertThat(invoice.get("status").asText()).isEqualTo("AUTHORIZED");
        assertThat(invoice.get("series").asInt()).isEqualTo(1);
        assertThat(invoice.get("number").asLong()).isEqualTo(1);
        assertThat(invoice.get("protocol").asText()).hasSize(15).startsWith("135");
        assertThat(invoice.get("rejection").isNull()).isTrue();
        String key = invoice.get("accessKey").asText();
        assertThat(AccessKey.isValid(key)).isTrue();
        String issuerCnpj = invoice.at("/issuer/cnpj").asText().replaceAll("\\D", "");
        assertThat(key.substring(6, 20)).isEqualTo(issuerCnpj);
        assertThat(invoice.at("/recipient/taxId").asText()).isEqualTo("529.982.247-25");
        JsonNode totals = invoice.get("totals");
        assertThat(totals.get("productsCents").asLong()).isEqualTo(15970);
        assertThat(totals.get("discountCents").asLong()).isEqualTo(2000);
        assertThat(totals.get("icmsCents").asLong()).isEqualTo(2515);
        assertThat(totals.get("pisCents").asLong()).isEqualTo(231);
        assertThat(totals.get("cofinsCents").asLong()).isEqualTo(1062);
        assertThat(totals.get("invoiceCents").asLong()).isEqualTo(13970);
        assertThat(invoice.get("items")).hasSize(2);
        assertThat(invoice.at("/items/0/icmsCents").asLong()).isEqualTo(1075);
        assertThat(invoice.at("/items/1/netCents").asLong()).isEqualTo(8000);
    }

    @Test
    void numbersFollowEachOther() {
        fixtures.issue(sale(issuerId));

        assertThat(fixtures.issue(sale(issuerId)).getBody().get("number").asLong()).isEqualTo(2);
    }

    @Test
    void readsTheInvoiceAndItsXml() {
        JsonNode invoice = fixtures.issue(sale(issuerId)).getBody();
        String id = invoice.get("id").asText();

        JsonNode read = http.getForObject("/invoices/" + id, JsonNode.class);
        ResponseEntity<String> xml = http.getForEntity("/invoices/" + id + "/xml", String.class);

        assertThat(read).isEqualTo(invoice);
        assertThat(xml.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(xml.getHeaders().getContentType().isCompatibleWith(MediaType.APPLICATION_XML)).isTrue();
        assertThat(xml.getBody()).contains("Id=\"NFe" + invoice.get("accessKey").asText() + "\"");
    }

    @Test
    void aRejectedInvoiceKeepsItsNumberAndTheNextOneContinues() {
        ResponseEntity<JsonNode> rejected = fixtures.issue(body(issuerId, "SP", List.of(item("6102", 1, 100, 0))));

        assertThat(rejected.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(rejected.getBody().get("status").asText()).isEqualTo("REJECTED");
        assertThat(rejected.getBody().at("/rejection/code").asInt()).isEqualTo(205);
        assertThat(rejected.getBody().get("protocol").isNull()).isTrue();
        assertThat(rejected.getBody().get("number").asLong()).isEqualTo(1);
        assertThat(fixtures.issue(sale(issuerId)).getBody().get("number").asLong()).isEqualTo(2);
    }

    @Test
    void invalidRecipientCheckDigitsAreARejectionNotA422() {
        Map<String, Object> request = sale(issuerId);
        request.put("recipient", Map.of("taxId", "529.982.247-24", "name", "Maria", "uf", "SP"));

        ResponseEntity<JsonNode> response = fixtures.issue(request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(response.getBody().at("/rejection/code").asInt()).isEqualTo(201);
    }

    @Test
    void missingIdempotencyKeyIs400() {
        ResponseEntity<JsonNode> response = fixtures.issue(null, sale(issuerId));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    void overlongIdempotencyKeyIs400() {
        ResponseEntity<JsonNode> response = fixtures.issue("k".repeat(65), sale(issuerId));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody().get("detail").asText()).contains("Idempotency-Key");
    }

    @Test
    void unknownIssuerIs404() {
        ResponseEntity<JsonNode> response = fixtures.issue(sale(UUID.randomUUID().toString()));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(response.getBody().get("type").asText()).isEqualTo("https://talao.dev/problems/issuer-not-found");
    }

    @Test
    void fractionalCentsAre422() {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("Idempotency-Key", UUID.randomUUID().toString());
        String json = """
                {"issuerId":"%s","series":1,"recipient":{"taxId":"52998224725","name":"Maria","uf":"SP"},
                 "items":[{"sku":"A","description":"B","ncm":"73181500","cfop":"5102","quantity":1,"unitPriceCents":19.9,"discountCents":0}]}
                """.formatted(issuerId);

        ResponseEntity<JsonNode> response = http.postForEntity("/invoices", new HttpEntity<>(json, headers), JsonNode.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
    }

    @Test
    void overflowIs422AndConsumesNoNumber() {
        ResponseEntity<JsonNode> overflow = fixtures.issue(body(issuerId, "SP", List.of(item("5102", Long.MAX_VALUE / 2, 3, 0))));

        assertThat(overflow.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(overflow.getBody().get("detail").asText()).contains("items[0]");
        assertThat(fixtures.issue(sale(issuerId)).getBody().get("number").asLong()).isEqualTo(1);
    }

    @Test
    void shapeErrorsAre422() {
        assertThat(fixtures.issue(body(issuerId, "SP", List.of())).getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        Map<String, Object> badSeries = sale(issuerId);
        badSeries.put("series", 1000);
        assertThat(fixtures.issue(badSeries).getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        Map<String, Object> missingQuantity = item("5102", 1, 100, 0);
        missingQuantity.remove("quantity");
        assertThat(fixtures.issue(body(issuerId, "SP", List.of(missingQuantity))).getStatusCode())
                .isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
    }

    @Test
    void unknownInvoiceIs404() {
        ResponseEntity<JsonNode> response = http.getForEntity("/invoices/" + UUID.randomUUID(), JsonNode.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(response.getBody().get("type").asText()).isEqualTo("https://talao.dev/problems/invoice-not-found");
    }

    @Test
    void listsAnIssuersInvoicesNewestFirstAndFiltersByStatus() {
        fixtures.issue(sale(issuerId));
        fixtures.issue(body(issuerId, "SP", List.of(item("6102", 1, 100, 0))));
        fixtures.issue(sale(issuerId));

        JsonNode all = http.getForObject("/invoices?issuerId=" + issuerId, JsonNode.class);
        JsonNode rejected = http.getForObject("/invoices?issuerId=" + issuerId + "&status=REJECTED", JsonNode.class);
        JsonNode secondPage = http.getForObject("/invoices?issuerId=" + issuerId + "&page=1&size=2", JsonNode.class);

        assertThat(all.get("total").asLong()).isEqualTo(3);
        assertThat(all.get("items").findValuesAsText("number")).containsExactly("3", "2", "1");
        assertThat(rejected.get("total").asLong()).isEqualTo(1);
        assertThat(rejected.at("/items/0/number").asLong()).isEqualTo(2);
        assertThat(secondPage.get("items")).hasSize(1);
        assertThat(secondPage.at("/items/0/number").asLong()).isEqualTo(1);
        assertThat(secondPage.get("page").asInt()).isEqualTo(1);
        assertThat(secondPage.get("size").asInt()).isEqualTo(2);
    }

    @Test
    void listRejectsAnOversizedPage() {
        ResponseEntity<JsonNode> response = http.getForEntity("/invoices?issuerId=" + issuerId + "&size=101", JsonNode.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
    }
}
