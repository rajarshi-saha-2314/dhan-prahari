package com.dhanprahari.rules.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/** Append-only audit trail: who changed which rule, when. */
@Entity
@Table(name = "rule_audit")
public class RuleAuditEntity {

    public enum Action { CREATED, UPDATED, DELETED }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "rule_id", nullable = false)
    private String ruleId;

    @Column(nullable = false)
    private int version;

    @Column(nullable = false)
    private String action;

    @Column(nullable = false)
    private String actor;

    @Column(nullable = false)
    private Instant at;

    protected RuleAuditEntity() {
        // for JPA
    }

    public RuleAuditEntity(String ruleId, int version, Action action, String actor, Instant at) {
        this.ruleId = ruleId;
        this.version = version;
        this.action = action.name();
        this.actor = actor;
        this.at = at;
    }

    public String getRuleId() {
        return ruleId;
    }

    public int getVersion() {
        return version;
    }

    public String getAction() {
        return action;
    }

    public String getActor() {
        return actor;
    }

    public Instant getAt() {
        return at;
    }
}
