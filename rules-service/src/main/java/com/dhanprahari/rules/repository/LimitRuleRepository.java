package com.dhanprahari.rules.repository;

import com.dhanprahari.rules.entity.LimitRuleEntity;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface LimitRuleRepository extends JpaRepository<LimitRuleEntity, String> {

    List<LimitRuleEntity> findByActiveTrueOrderByRuleId();
}
