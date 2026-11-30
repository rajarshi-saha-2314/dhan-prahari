package com.dhanprahari.limits.rules;

import java.util.concurrent.atomic.AtomicReference;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * In-memory holder of the active {@link RuleSet}.
 *
 * <p>The whole set is swapped with one atomic reference write, so a request sees either the old rules
 * or the new ones, never a mix. A hot-path read is a single volatile read with no locking. Phase 5's
 * Kafka listener will call {@link #replace(RuleSet)} to hot-reload without a restart.
 */
public class RuleCache {

    private static final Logger log = LoggerFactory.getLogger(RuleCache.class);

    private final AtomicReference<RuleSet> current;

    public RuleCache(RuleSource source, RuleFactory factory) {
        RuleSet initial = RuleSet.of(factory.createAll(source.load()));
        this.current = new AtomicReference<>(initial);
        log.info("Loaded {} counter rules and {} merchant-category rules",
                initial.counterRules().size(), initial.merchantCategoryRules().size());
    }

    public RuleSet current() {
        return current.get();
    }

    public void replace(RuleSet rules) {
        current.set(rules);
    }
}
