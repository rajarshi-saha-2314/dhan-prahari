package com.dhanprahari.history.repository;

import com.datastax.oss.driver.api.core.CqlSession;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import org.springframework.core.io.ClassPathResource;

/** Applies cql/schema.cql at startup. Every statement is IF NOT EXISTS, so running it again is a no-op. */
public final class SchemaInitializer {

    private SchemaInitializer() {
    }

    public static void apply(CqlSession session) {
        try (InputStream in = new ClassPathResource("cql/schema.cql").getInputStream()) {
            String script = new String(in.readAllBytes(), StandardCharsets.UTF_8).replaceAll("(?m)^\\s*--.*$", "");
            Arrays.stream(script.split(";"))
                    .map(String::trim)
                    .filter(statement -> !statement.isEmpty())
                    .forEach(session::execute);
        } catch (IOException e) {
            throw new UncheckedIOException("cql/schema.cql missing", e);
        }
    }
}
