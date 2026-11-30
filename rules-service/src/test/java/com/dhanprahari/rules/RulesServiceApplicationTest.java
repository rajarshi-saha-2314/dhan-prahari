package com.dhanprahari.rules;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

/** Context smoke test: Flyway migrates and Hibernate validates the entities against the real schema. */
@SpringBootTest
class RulesServiceApplicationTest extends RulesTestSupport {

    @Test
    void contextLoadsAndSchemaMatchesEntities() {
    }
}
