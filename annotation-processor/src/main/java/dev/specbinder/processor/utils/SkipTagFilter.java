package dev.specbinder.processor.utils;

import io.cucumber.messages.types.Feature;
import io.cucumber.messages.types.FeatureChild;
import io.cucumber.messages.types.Rule;
import io.cucumber.messages.types.RuleChild;

import java.util.ArrayList;
import java.util.List;

/**
 * The part of a parsed spec that generates code: the spec with every Rule and Scenario carrying a skip tag (one the
 * {@code skipGenerationForTags} option names) left out. Everything generated afterwards — the numbers of scenarios and
 * Rules, whether a Rule or spec is empty, the class annotations — then counts only what is generated, as if the
 * skipped elements were not in the file. A tag on an Examples table never skips anything: its rows only supply the
 * parameters of the outline's one test method.
 */
public final class SkipTagFilter {

    private SkipTagFilter() {
    }

    /**
     * Whether {@code spec} itself carries a skip tag, and so generates nothing at all.
     *
     * @param spec         the parsed spec
     * @param skipPatterns the skip-tag patterns the {@code skipGenerationForTags} option names
     * @return true when a tag on the spec matches one of the patterns
     */
    public static boolean isSkipped(Feature spec, String[] skipPatterns) {
        return TagUtils.shouldSkipElement(spec.getTags(), skipPatterns);
    }

    /**
     * {@code spec} without its skip-tagged Rules and Scenarios.
     *
     * @param spec         the parsed spec
     * @param skipPatterns the skip-tag patterns the {@code skipGenerationForTags} option names
     * @return a copy of the spec without the Rules and Scenarios a skip tag is on, or the spec itself when no pattern
     *         is given
     */
    public static Feature generatedPartOf(Feature spec, String[] skipPatterns) {
        if (skipPatterns == null || skipPatterns.length == 0) {
            return spec;
        }
        List<FeatureChild> kept = new ArrayList<>();
        for (FeatureChild child : spec.getChildren()) {
            if (child.getRule().isPresent()) {
                Rule rule = child.getRule().get();
                if (!TagUtils.shouldSkipElement(rule.getTags(), skipPatterns)) {
                    kept.add(new FeatureChild(generatedPartOf(rule, skipPatterns), null, null));
                }
            } else if (child.getScenario().isPresent()) {
                if (!TagUtils.shouldSkipElement(child.getScenario().get().getTags(), skipPatterns)) {
                    kept.add(child);
                }
            } else {
                kept.add(child);
            }
        }
        return new Feature(spec.getLocation(), spec.getTags(), spec.getLanguage(), spec.getKeyword(), spec.getName(),
                spec.getDescription(), kept);
    }

    private static Rule generatedPartOf(Rule rule, String[] skipPatterns) {
        List<RuleChild> kept = new ArrayList<>();
        for (RuleChild child : rule.getChildren()) {
            if (child.getScenario().isPresent()
                    && TagUtils.shouldSkipElement(child.getScenario().get().getTags(), skipPatterns)) {
                continue;
            }
            kept.add(child);
        }
        return new Rule(rule.getLocation(), rule.getTags(), rule.getKeyword(), rule.getName(), rule.getDescription(),
                kept, rule.getId());
    }
}
