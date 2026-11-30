package com.dhanprahari.limits.rules;

import java.util.List;

/**
 * Where rule definitions come from. Phase 1: a seed JSON file. Phase 5: the compacted {@code limit.rules}
 * Kafka topic. The engine depends only on this interface.
 */
public interface RuleSource {

    List<RuleDefinition> load();
}
