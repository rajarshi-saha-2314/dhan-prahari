package com.dhanprahari.rules.repository;

import com.dhanprahari.rules.entity.RuleVersionEntity;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface RuleVersionRepository extends JpaRepository<RuleVersionEntity, Long> {

    Optional<RuleVersionEntity> findByRuleIdAndVersion(String ruleId, int version);

    List<RuleVersionEntity> findByRuleIdOrderByVersionDesc(String ruleId);
}
