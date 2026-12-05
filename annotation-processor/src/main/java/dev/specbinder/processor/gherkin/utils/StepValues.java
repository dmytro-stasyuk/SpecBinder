package dev.specbinder.processor.gherkin.utils;

import io.cucumber.messages.types.*;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Finds the values of a step: its quoted values, the Examples placeholders of a Scenario Outline written outside double
 * quotes, and a composite sub-step's references to its parent step written outside double quotes, numbered in the
 * order they are written.
 */
public final class StepValues {

    private static final String QUOTED_VALUE = "\"(?<quoted>(?:[^\"\\\\]|\\\\.)*?)\"";
    // A composite sub-step's reference to its parent step, like <$p1>, <$email> or <$name[2]>, other than an escaped
    // one, \<$p1>; <$dataTable>, which passes the parent step's data table, isn't a value
    private static final String PARENT_STEP_REFERENCE =
            "(?<!\\\\)<\\$(?!dataTable>)[^<>\\[\\]\"]+?(?:\\[[^\\]]*])?>";
    private static final Map<PatternKey, Pattern> PATTERNS = new ConcurrentHashMap<>();

    private StepValues() {
    }

    private record PatternKey(List<String> examplesColumns, boolean parentStepReferences) {
    }

    /**
     * Returns a step's text with each of its values replaced by $p1, $p2 and so on, in the order they are written,
     * adding the values to the given list: a quoted value without its double quotes and escapes, and an Examples
     * placeholder outside double quotes as written, like {@code <qty>}, wherever it stands, even touching other text.
     * A word in angle brackets that names no Examples column is plain step text.
     *
     * @param stepFirstLine   the first line of the step's text
     * @param examplesColumns the Examples columns of the step's Scenario Outline, or null for a step of another scenario
     * @param values          the list the step's values are added to
     * @return the step's text with its values replaced, like {@code I add $p1 items of $p2}
     */
    public static String extract(String stepFirstLine, Collection<String> examplesColumns, List<String> values) {
        return extract(stepFirstLine, examplesColumns, false, values);
    }

    /**
     * Returns a step's text with each of its values replaced, as {@link #extract(String, Collection, List)} does; for
     * a composite sub-step, its references to the parent step outside double quotes, like {@code <$p1>}, are values
     * too, wherever they stand.
     *
     * @param stepFirstLine        the first line of the step's text
     * @param examplesColumns      the Examples columns of the step's Scenario Outline, or null for a step of another
     *                             scenario
     * @param parentStepReferences whether the step is a composite sub-step, whose references to its parent step are
     *                             values
     * @param values               the list the step's values are added to
     * @return the step's text with its values replaced
     */
    public static String extract(String stepFirstLine, Collection<String> examplesColumns,
                                 boolean parentStepReferences, List<String> values) {
        Matcher matcher = pattern(examplesColumns, parentStepReferences).matcher(stepFirstLine);
        StringBuilder stepPattern = new StringBuilder();
        int lastEnd = 0;
        while (matcher.find()) {
            stepPattern.append(stepFirstLine, lastEnd, matcher.start()).append("$p").append(values.size() + 1);
            String quotedValue = matcher.group("quoted");
            values.add(quotedValue != null ? quotedValue.replaceAll("\\\\([\"\\\\])", "$1") : matcher.group());
            lastEnd = matcher.end();
        }
        stepPattern.append(stepFirstLine.substring(lastEnd));
        return stepPattern.toString();
    }

    /**
     * Returns the Examples columns of the Scenario Outline each step of the given spec files is in, from all its
     * Examples tables; steps of other scenarios and of backgrounds have none.
     *
     * @param features the spec files' features
     * @return the Examples columns by step
     */
    public static Map<Step, Set<String>> examplesColumnsByStep(List<Feature> features) {
        List<Scenario> scenarios = new ArrayList<>();
        for (FeatureChild child : features.stream().flatMap(feature -> feature.getChildren().stream()).toList()) {
            child.getScenario().ifPresent(scenarios::add);
            child.getRule().ifPresent(rule -> rule.getChildren().forEach(ruleChild ->
                    ruleChild.getScenario().ifPresent(scenarios::add)));
        }
        Map<Step, Set<String>> examplesColumnsByStep = new IdentityHashMap<>();
        for (Scenario scenario : scenarios) {
            Set<String> columns = new LinkedHashSet<>();
            for (Examples examples : scenario.getExamples()) {
                examples.getTableHeader().ifPresent(header ->
                        header.getCells().stream().map(TableCell::getValue).map(String::trim).forEach(columns::add));
            }
            if (!columns.isEmpty()) {
                scenario.getSteps().forEach(step -> examplesColumnsByStep.put(step, columns));
            }
        }
        return examplesColumnsByStep;
    }

    private static Pattern pattern(Collection<String> examplesColumns, boolean parentStepReferences) {
        List<String> columns = examplesColumns == null ? List.of()
                : examplesColumns.stream().filter(column -> !column.isEmpty()).toList();
        return PATTERNS.computeIfAbsent(new PatternKey(columns, parentStepReferences), key -> {
            StringBuilder pattern = new StringBuilder(QUOTED_VALUE);
            if (key.parentStepReferences()) {
                pattern.append('|').append(PARENT_STEP_REFERENCE);
            }
            if (!key.examplesColumns().isEmpty()) {
                pattern.append("|<(?:").append(key.examplesColumns().stream().map(Pattern::quote)
                        .collect(Collectors.joining("|"))).append(")>");
            }
            return Pattern.compile(pattern.toString());
        });
    }
}
