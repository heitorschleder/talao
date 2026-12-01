package dev.talao.issuer;

import dev.talao.error.TalaoException;
import dev.talao.fiscal.TaxId;
import dev.talao.fiscal.TaxRegime;
import dev.talao.fiscal.Uf;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Optional;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class IssuerRepository {

    private final JdbcClient jdbc;

    IssuerRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<Issuer> find(UUID id) {
        return jdbc.sql("SELECT id, cnpj, legal_name, state_registration, uf, regime FROM issuers WHERE id = :id")
                .param("id", id)
                .query(IssuerRepository::map)
                .optional();
    }

    public Optional<Issuer> findByCnpj(TaxId cnpj) {
        return jdbc.sql("SELECT id, cnpj, legal_name, state_registration, uf, regime FROM issuers WHERE cnpj = :cnpj")
                .param("cnpj", cnpj.value())
                .query(IssuerRepository::map)
                .optional();
    }

    /** @throws TalaoException duplicate-issuer when the CNPJ is already registered */
    public Issuer insert(TaxId cnpj, String legalName, String stateRegistration, Uf uf, TaxRegime regime) {
        Issuer issuer = new Issuer(UUID.randomUUID(), cnpj, legalName, stateRegistration, uf, regime);
        try {
            jdbc.sql("""
                    INSERT INTO issuers (id, cnpj, legal_name, state_registration, uf, regime)
                    VALUES (:id, :cnpj, :legalName, :stateRegistration, :uf, :regime)
                    """)
                    .param("id", issuer.id())
                    .param("cnpj", cnpj.value())
                    .param("legalName", legalName)
                    .param("stateRegistration", stateRegistration)
                    .param("uf", uf.name())
                    .param("regime", regime.name())
                    .update();
        } catch (DuplicateKeyException e) {
            throw TalaoException.duplicateIssuer(cnpj.formatted());
        }
        return issuer;
    }

    private static Issuer map(ResultSet rs, int row) throws SQLException {
        return new Issuer(rs.getObject("id", UUID.class),
                TaxId.parse(rs.getString("cnpj")).orElseThrow(),
                rs.getString("legal_name"),
                rs.getString("state_registration"),
                Uf.valueOf(rs.getString("uf")),
                TaxRegime.valueOf(rs.getString("regime")));
    }
}
