package com.dhanprahari.history;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

/** Context smoke test: connects to Cassandra and applies cql/schema.cql (idempotent). */
@SpringBootTest
class HistoryServiceApplicationTest extends HistoryTestSupport {

    @Test
    void contextLoadsAndSchemaIsApplied() {
    }
}
