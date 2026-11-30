package com.dhanprahari.rules.repository;

import com.dhanprahari.rules.entity.RuleAuditEntity;
import java.time.Instant;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface RuleAuditRepository extends JpaRepository<RuleAuditEntity, Long> {

    List<RuleAuditEntity> findByRuleIdOrderByAtDesc(String ruleId);

    /** Recent changes across all rules (used by the incident copilot's read-only tool in Phase 9). */
    List<RuleAuditEntity> findByAtAfterOrderByAtDesc(Instant since);
}
