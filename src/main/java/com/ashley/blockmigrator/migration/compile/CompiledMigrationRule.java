package com.ashley.blockmigrator.migration.compile;

import com.ashley.blockmigrator.migration.EncounterPolicy;
import com.ashley.blockmigrator.migration.MigrationAction;
import com.ashley.blockmigrator.migration.MigrationClass;
import java.util.Map;

/**
 * An immutable, fully validated and compiled migration rule: everything the hot path needs,
 * precomputed (target metadata, compiled transform, policy, classification).
 */
public final class CompiledMigrationRule {
    private final String sourceId;
    private final StateCondition condition; // null = matches the state regardless of properties
    private final MigrationAction action;
    private final MigrationClass classification;
    private final String packId;
    private final int ruleIndex;
    private final String targetId; // null unless action == MIGRATE
    private final TargetStateMetadata target; // null unless action == MIGRATE
    private final CompiledPropertyTransform transform; // null unless action == MIGRATE
    private final EncounterPolicy policy; // for REMOVED/REPORT actions
    private final Map<String, Object> metadata; // audit metadata from the pack (immutable)

    private CompiledMigrationRule(
            String sourceId,
            StateCondition condition,
            MigrationAction action,
            MigrationClass classification,
            String packId,
            int ruleIndex,
            String targetId,
            TargetStateMetadata target,
            CompiledPropertyTransform transform,
            EncounterPolicy policy,
            Map<String, Object> metadata) {
        this.sourceId = sourceId;
        this.condition = condition;
        this.action = action;
        this.classification = classification;
        this.packId = packId;
        this.ruleIndex = ruleIndex;
        this.targetId = targetId;
        this.target = target;
        this.transform = transform;
        this.policy = policy;
        this.metadata = metadata;
    }

    public static CompiledMigrationRule of(
            String sourceId,
            StateCondition condition,
            MigrationAction action,
            MigrationClass classification,
            String packId,
            int ruleIndex,
            String targetId,
            TargetStateMetadata target,
            CompiledPropertyTransform transform,
            EncounterPolicy policy,
            Map<String, Object> metadata) {
        return new CompiledMigrationRule(
                sourceId, condition, action, classification, packId, ruleIndex, targetId, target, transform, policy, metadata);
    }

    public String sourceId() {
        return sourceId;
    }

    public StateCondition condition() {
        return condition;
    }

    public boolean isConditional() {
        return condition != null;
    }

    public MigrationAction action() {
        return action;
    }

    public MigrationClass classification() {
        return classification;
    }

    public String packId() {
        return packId;
    }

    public int ruleIndex() {
        return ruleIndex;
    }

    public String targetId() {
        return targetId;
    }

    public TargetStateMetadata target() {
        return target;
    }

    public CompiledPropertyTransform transform() {
        return transform;
    }

    public EncounterPolicy policy() {
        return policy;
    }

    public Map<String, Object> metadata() {
        return metadata;
    }

    @Override
    public String toString() {
        String base = sourceId + (condition != null ? "[" + condition.canonical() + "]" : "");
        return switch (action) {
            case MIGRATE -> base + " -> " + targetId;
            case REMOVED -> base + " (removed, policy=" + policy + ")";
            case REPORT -> base + " (report, policy=" + policy + ")";
        };
    }
}
