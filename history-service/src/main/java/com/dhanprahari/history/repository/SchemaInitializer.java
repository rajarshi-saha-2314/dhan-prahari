package com.dhanprahari.history.repository;

import com.datastax.oss.driver.api.core.CqlSession;
import com.datastax.oss.driver.api.core.cql.SimpleStatement;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Arrays;
import org.springframework.core.io.ClassPathResource;

/** Applies cql/schema.cql at startup. Every statement is IF NOT EXISTS, so running it again is a no-op. */
public final class SchemaInitializer {

    /**
     * DDL waits for schema agreement and is slow on a freshly started node: it exceeded the driver's default 2 s
     * request timeout in the docker-compose stack. Only these statements get the longer budget; regular queries
     * keep the default.
     */
    private static final Duration DDL_TIMEOUT = Duration.ofSeconds(30);

    private SchemaInitializer() {
    }

    public static void apply(CqlSession session) {
        try (InputStream in = new ClassPathResource("cql/schema.cql").getInputStream()) {
            String script = new String(in.readAllBytes(), StandardCharsets.UTF_8).replaceAll("(?m)^\\s*--.*$", "");
            Arrays.stream(script.split(";"))
                    .map(String::trim)
                    .filter(statement -> !statement.isEmpty())
                    .forEach(ddl -> session.execute(SimpleStatement.newInstance(ddl).setTimeout(DDL_TIMEOUT)));
        } catch (IOException e) {
            throw new UncheckedIOException("cql/schema.cql missing", e);
        }
    }
}
