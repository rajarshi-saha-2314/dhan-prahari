package com.dhanprahari.rules.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/** Current state of one rule. The definition itself lives in {@link RuleVersionEntity} (immutable versions). */
@Entity
@Table(name = "limit_rule")
public class LimitRuleEntity {

    @Id
    @Column(name = "rule_id")
    private String ruleId;

    @Column(name = "current_version", nullable = false)
    private int currentVersion;

    @Column(nullable = false)
    private boolean active;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected LimitRuleEntity() {
        // for JPA
    }

    public LimitRuleEntity(String ruleId, int currentVersion, boolean active, Instant updatedAt) {
        this.ruleId = ruleId;
        this.currentVersion = currentVersion;
        this.active = active;
        this.updatedAt = updatedAt;
    }

    public String getRuleId() {
        return ruleId;
    }

    public int getCurrentVersion() {
        return currentVersion;
    }

    public boolean isActive() {
        return active;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public void newVersion(int version, Instant at) {
        this.currentVersion = version;
        this.active = true;
        this.updatedAt = at;
    }

    public void deactivate(Instant at) {
        this.active = false;
        this.updatedAt = at;
    }
}
