package dev.talao.invoice;

import static dev.talao.invoice.InvoiceFixtures.body;
import static dev.talao.invoice.InvoiceFixtures.item;
import static dev.talao.invoice.InvoiceFixtures.sale;
import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import dev.talao.PostgresTestBase;
import dev.talao.TestData;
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

/** Text that cannot go into an XML document, and JSON that does not bind, are 422s with a precise detail. */
class InputHygieneTest extends PostgresTestBase {

    @Autowired
    TestRestTemplate http;

    InvoiceFixtures fixtures;
    String issuerId;

    @BeforeEach
    void setUp() {
        fixtures = new InvoiceFixtures(http);
        issuerId = fixtures.newIssuer("SP");
    }

    private ResponseEntity<JsonNode> issueWithDescription(String description) {
        Map<String, Object> line = item("5102", 1, 100, 0);
        line.put("description", description);
        return fixtures.issue(body(issuerId, "SP", List.of(line)));
    }

    private ResponseEntity<JsonNode> rawPost(String path, String json) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("Idempotency-Key", UUID.randomUUID().toString());
        return http.postForEntity(path, new HttpEntity<>(json, headers), JsonNode.class);
    }

    @Test
    void controlCharactersInTextAre422AndUseNoNumber() {
        ResponseEntity<JsonNode> response = issueWithDescription("a\u0001b");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(response.getBody().get("detail").asText()).contains("items[0].description");
        assertThat(fixtures.issue(sale(issuerId)).getBody().get("number").asLong()).isEqualTo(1);
    }

    @Test
    void nulCharacterIs422Not500() {
        assertThat(issueWithDescription("a\u0000b").getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
    }

    @Test
    void unpairedSurrogateIs422() {
        Map<String, Object> request = sale(issuerId);
        request.put("recipient", Map.of("taxId", "52998224725", "name", "x\ud800y", "uf", "SP"));

        assertThat(fixtures.issue(request).getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
    }

    @Test
    void tabsNewlinesAndAccentsAreFine() {
        assertThat(issueWithDescription("Chave\tcombinada\n13 mm, aço").getStatusCode()).isEqualTo(HttpStatus.CREATED);
    }

    @Test
    void namesThatAreOnlyUnicodeSpacesAre422() {
        Map<String, Object> request = sale(issuerId);
        request.put("recipient", Map.of("taxId", "52998224725", "name", " ", "uf", "SP"));
        ResponseEntity<JsonNode> issuer = http.postForEntity("/issuers", Map.of("cnpj", TestData.cnpj(), "legalName", " ",
                "stateRegistration", "110042490114", "uf", "SP", "regime", "LUCRO_REAL"), JsonNode.class);

        ResponseEntity<JsonNode> invoice = fixtures.issue(request);

        assertThat(invoice.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(invoice.getBody().get("detail").asText()).contains("recipient.name");
        assertThat(issuer.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
    }

    @Test
    void nulInCancellationReasonIs422Not500() {
        String id = fixtures.issue(sale(issuerId)).getBody().get("id").asText();

        ResponseEntity<JsonNode> response = http.postForEntity("/invoices/" + id + "/cancellation",
                Map.of("reason", "Pedido cancelado \u0000 cliente"), JsonNode.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
    }

    @Test
    void missingNumberFieldNamesItsPath() {
        Map<String, Object> line = item("5102", 1, 100, 0);
        line.remove("discountCents");

        ResponseEntity<JsonNode> response = fixtures.issue(body(issuerId, "SP", List.of(line)));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(response.getBody().get("detail").asText()).contains("items[0].discountCents").contains("required");
    }

    @Test
    void fractionalCentsNameThePathAndTheType() {
        String json = """
                {"issuerId":"%s","series":1,"recipient":{"taxId":"52998224725","name":"Maria","uf":"SP"},
                 "items":[{"sku":"A","description":"B","ncm":"73181500","cfop":"5102","quantity":1,"unitPriceCents":19.9,"discountCents":0}]}
                """.formatted(issuerId);

        JsonNode problem = rawPost("/invoices", json).getBody();

        assertThat(problem.get("detail").asText()).contains("items[0].unitPriceCents").contains("whole number");
    }

    @Test
    void unknownStateListsTheAllowedValues() {
        Map<String, Object> request = sale(issuerId);
        request.put("recipient", Map.of("taxId", "52998224725", "name", "Maria", "uf", "XX"));

        ResponseEntity<JsonNode> response = fixtures.issue(request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(response.getBody().get("detail").asText()).contains("recipient.uf").contains("SP");
    }

    @Test
    void invalidUuidNamesTheField() {
        Map<String, Object> request = sale(issuerId);
        request.put("issuerId", "nope");

        assertThat(fixtures.issue(request).getBody().get("detail").asText()).contains("issuerId");
    }

    @Test
    void brokenJsonSaysSo() {
        ResponseEntity<JsonNode> response = rawPost("/invoices", "{\"issuerId\": ");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(response.getBody().get("detail").asText()).contains("not valid JSON");
    }
}
