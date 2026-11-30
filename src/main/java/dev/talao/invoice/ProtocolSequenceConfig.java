package dev.talao.invoice;

import java.util.function.LongSupplier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.simple.JdbcClient;

@Configuration
class ProtocolSequenceConfig {

    /** Sandbox authority protocol numbers come from a database sequence, so they stay unique across restarts. */
    @Bean
    LongSupplier protocolSequence(JdbcClient jdbc) {
        return () -> jdbc.sql("SELECT nextval('authority_protocol_seq')").query(Long.class).single();
    }
}
