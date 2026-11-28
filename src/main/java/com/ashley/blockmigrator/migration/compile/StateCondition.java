package com.ashley.blockmigrator.migration.compile;

import com.ashley.blockmigrator.migration.state.BlockStateTag;
import java.util.Map;

/**
 * Exact-match condition on serialized properties (the "when" clause). A rule with a condition
 * only matches states whose serialized property values equal <em>all</em> the condition entries.
 * Missing properties never match (the condition requires the property to be present).
 */
public final class StateCondition {
    private final Map<String, String> exact;

    private StateCondition(Map<String, String> exact) {
        this.exact = exact;
    }

    public static StateCondition of(Map<String, String> exact) {
        if (exact == null || exact.isEmpty()) {
            return null;
        }
        return new StateCondition(Map.copyOf(exact));
    }

    public boolean matches(BlockStateTag tag) {
        for (Map.Entry<String, String> e : exact.entrySet()) {
            String actual = tag.propertyValue(e.getKey());
            if (actual == null || !actual.equals(e.getValue())) {
                return false;
            }
        }
        return true;
    }

    public Map<String, String> exact() {
        return exact;
    }

    /** Deterministic string form for conflict reporting. */
    public String canonical() {
        return exact.entrySet().stream()
                .sorted(java.util.Comparator.comparing(Map.Entry::getKey))
                .map(e -> e.getKey() + "=" + e.getValue())
                .reduce((a, b) -> a + "," + b)
                .orElse("");
    }
}
