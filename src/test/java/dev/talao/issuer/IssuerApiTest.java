package dev.talao.issuer;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import dev.talao.PostgresTestBase;
import dev.talao.TestData;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

class IssuerApiTest extends PostgresTestBase {

    @Autowired
    TestRestTemplate http;

    private static Map<String, Object> body(String cnpj) {
        return Map.of("cnpj", cnpj, "legalName", "Ferragens Teste Ltda", "stateRegistration", "110042490114",
                "uf", "SP", "regime", "LUCRO_REAL");
    }

    @Test
    void createsAndReadsAnIssuer() {
        String cnpj = TestData.cnpj();

        ResponseEntity<JsonNode> created = http.postForEntity("/issuers", body(cnpj), JsonNode.class);

        assertThat(created.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        String id = created.getBody().get("id").asText();
        assertThat(created.getHeaders().getLocation()).hasPath("/issuers/" + id);
        JsonNode read = http.getForObject("/issuers/" + id, JsonNode.class);
        assertThat(read.get("cnpj").asText())
                .isEqualTo(cnpj.substring(0, 2) + "." + cnpj.substring(2, 5) + "." + cnpj.substring(5, 8) + "/0001-" + cnpj.substring(12));
        assertThat(read.get("legalName").asText()).isEqualTo("Ferragens Teste Ltda");
        assertThat(read.get("uf").asText()).isEqualTo("SP");
        assertThat(read.get("regime").asText()).isEqualTo("LUCRO_REAL");
    }

    @Test
    void rejectsAnInvalidCnpj() {
        ResponseEntity<JsonNode> response = http.postForEntity("/issuers", body("11222333000182"), JsonNode.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(response.getBody().get("type").asText()).isEqualTo("https://talao.dev/problems/validation");
        assertThat(response.getBody().get("detail").asText()).contains("cnpj");
    }

    @Test
    void rejectsAnAlphanumericCnpjBecauseTheAccessKeyIsNumeric() {
        ResponseEntity<JsonNode> response = http.postForEntity("/issuers", body("12ABC34501DE35"), JsonNode.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(response.getBody().get("detail").asText()).contains("access key");
    }

    @Test
    void rejectsACpfAsIssuer() {
        ResponseEntity<JsonNode> response = http.postForEntity("/issuers", body("52998224725"), JsonNode.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
    }

    @Test
    void rejectsMissingFieldsAndUnknownStates() {
        ResponseEntity<JsonNode> missing = http.postForEntity("/issuers", Map.of("cnpj", TestData.cnpj()), JsonNode.class);
        Map<String, Object> badUf = new java.util.HashMap<>(body(TestData.cnpj()));
        badUf.put("uf", "XX");
        ResponseEntity<JsonNode> unknownUf = http.postForEntity("/issuers", badUf, JsonNode.class);

        assertThat(missing.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(missing.getBody().get("detail").asText()).contains("legalName");
        assertThat(unknownUf.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
    }

    @Test
    void rejectsADuplicateCnpj() {
        String cnpj = TestData.cnpj();
        http.postForEntity("/issuers", body(cnpj), JsonNode.class);

        ResponseEntity<JsonNode> again = http.postForEntity("/issuers", body(cnpj), JsonNode.class);

        assertThat(again.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(again.getBody().get("type").asText()).isEqualTo("https://talao.dev/problems/duplicate-issuer");
    }

    @Test
    void unknownIssuerIsAProblem404() {
        ResponseEntity<JsonNode> response = http.getForEntity("/issuers/" + UUID.randomUUID(), JsonNode.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(response.getBody().get("type").asText()).isEqualTo("https://talao.dev/problems/issuer-not-found");
    }

    @Test
    void seededSampleIssuerExists() {
        ResponseEntity<JsonNode> response =
                http.getForEntity("/issuers/00000000-0000-0000-0000-00000000a001", JsonNode.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody().get("legalName").asText()).contains("sample data");
    }

    @Test
    void findsAnIssuerByItsCnpjFormattedOrNot() {
        String cnpj = TestData.cnpj();
        String id = http.postForEntity("/issuers", body(cnpj), JsonNode.class).getBody().get("id").asText();
        String formatted = cnpj.substring(0, 2) + "." + cnpj.substring(2, 5) + "." + cnpj.substring(5, 8) + "/"
                + cnpj.substring(8, 12) + "-" + cnpj.substring(12);

        ResponseEntity<JsonNode> byDigits = http.getForEntity("/issuers?cnpj={c}", JsonNode.class, cnpj);
        ResponseEntity<JsonNode> byFormatted = http.getForEntity("/issuers?cnpj={c}", JsonNode.class, formatted);

        assertThat(byDigits.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(byDigits.getBody().get("id").asText()).isEqualTo(id);
        assertThat(byFormatted.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(byFormatted.getBody().get("id").asText()).isEqualTo(id);
    }

    @Test
    void unknownCnpjIs404WithIssuerNotFound() {
        ResponseEntity<JsonNode> response = http.getForEntity("/issuers?cnpj={c}", JsonNode.class, TestData.cnpj());

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(response.getBody().get("type").asText()).isEqualTo("https://talao.dev/problems/issuer-not-found");
    }

    @Test
    void lookupWithAnInvalidCnpjIs422() {
        ResponseEntity<JsonNode> response = http.getForEntity("/issuers?cnpj={c}", JsonNode.class, "11222333000182");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(response.getBody().get("detail").asText()).contains("cnpj");
    }
}
