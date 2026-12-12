package dev.specbinder.reporter;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.specbinder.annotations.output.Description;
import dev.specbinder.annotations.output.ScenarioHash;
import dev.specbinder.reporter.internal.SourceFeatureReader;
import dev.specbinder.reporter.internal.SpecReadingOptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;

import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.*;
import java.util.function.Predicate;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Folds the results of the run that just finished into the report already on disk.
 *
 * <p>Re-running one scenario from the IDE produces a report describing only that scenario.
 * Written as-is it would replace the whole file, discarding every other scenario's outcome.
 * Instead the run's results are merged over what is already recorded: a scenario that ran takes
 * its fresh result, and one that did not keeps the outcome of its last execution.
 *
 * <p>Matching a recorded result to a scenario needs two independent things, because neither
 * survives editing on its own. A <em>position</em> — the generated method name, and the nested
 * class when the scenario sits in a Rule — is unique but shifts whenever a scenario is inserted,
 * deleted or reordered. The <em>content hash</em> is unchanged by those but is not unique, and
 * changes whenever the scenario's own steps do. So a recorded result is placed by looking at
 * both: one still at its position with the same content is kept there; one whose content now
 * lives at a different position is re-keyed to it; one whose position survives but whose content
 * has changed keeps the hash it recorded, so a consumer can still tell it is out of date; and one
 * matching neither is dropped, since it describes a scenario that no longer exists.
 *
 * <p>Merging happens only when the file on disk fits the run — readable, describing this same
 * feature, and carrying the current schema version. A file failing any of those is replaced
 * rather than merged, so a stale or foreign report can never contribute results.
 *
 * <p>A full run needs no special handling: every position that exists takes a fresh result, so
 * nothing is left to carry and the output is what the run alone would have written.
 */
final class ReportMerger {

    private static final Logger LOGGER = Logger.getLogger(ReportMerger.class.getName());

    /** A generated scenario method ends with its ordinal: {@code scenario_1}, {@code ability_2_rule_1_scenario_3}. */
    private static final Pattern SCENARIO_METHOD = Pattern.compile(".*scenario_(\\d+)");
    /** The test the generator gives a spec with neither Scenarios nor Rules. */
    private static final String EMPTY_SPEC_PLACEHOLDER = "noScenariosInSpec";
    /** A generated class ends with its ordinal: {@code Rule_2}, {@code Ability_2}, {@code Ability_2_Rule_1}. */
    private static final Pattern CLASS_ORDINAL = Pattern.compile(".*_(\\d+)");

    private ReportMerger() {
    }

    /**
     * A scenario slot the generated class still declares: a method of the generated class, or of the class of the
     * spec ({@code specClass}) or the Rule ({@code ruleClass}) it sits in, each named by its simple name.
     * {@code key} is the slot's identity, the tail of a report id: {@code method}, or {@code NestedClass#method} for
     * a method of a nested class. {@code exampleRows} is the Examples table the spec declares for it today, empty
     * for a plain scenario or when the spec could not be read.
     */
    private record Position(String key, String method, String specClass, String ruleClass, String ruleDisplayName,
                            String hash, List<Map<String, String>> exampleRows) {

        Position withExampleRows(List<Map<String, String>> rows) {
            return new Position(key, method, specClass, ruleClass, ruleDisplayName, hash, rows);
        }

        boolean isPlaceholder() {
            return EMPTY_SPEC_PLACEHOLDER.equals(method);
        }

        /** The id a result takes at this slot in the report of {@code testClass}. */
        String idIn(String testClass) {
            return classIdIn(testClass) + "#" + method;
        }

        /** The id of the class holding this slot — the Rule's, else the spec's, else the test class. */
        String classIdIn(String testClass) {
            return testClass
                    + (specClass == null ? "" : "$" + specClass)
                    + (ruleClass == null ? "" : "$" + ruleClass);
        }
    }

    /**
     * Returns the report to write: the run's results merged over the existing file when that file
     * fits, otherwise the run's results alone. Either way the summary and the two header time
     * fields are derived from the scenarios actually present.
     */
    static FeatureReport mergeOver(FeatureReport fresh, Path target, ObjectMapper mapper,
                                   Class<?> testClass) {
        FeatureReport previous = readIfUsable(fresh, target, mapper);
        if (previous != null) {
            List<Position> declared = declaredPositions(testClass);
            // With no slot the generated class is known to declare, there is nothing to lay results out against;
            // the run's own results stand rather than a report emptied of them.
            if (!declared.isEmpty()) {
                attachExampleRows(declared, fresh.getSourceFilePath(), SpecReadingOptions.of(testClass),
                        classLoaderOf(testClass));
                carryOver(previous, fresh, declared, testClass);
            }
        }
        return recomputeDerivedFields(fresh);
    }

    private static ClassLoader classLoaderOf(Class<?> testClass) {
        return testClass == null ? ReportMerger.class.getClassLoader() : testClass.getClassLoader();
    }

    /**
     * Gives each outline position the Examples table the spec declares today.
     *
     * <p>A partial run reports only the rows it ran, so the merged rows have to be laid out
     * against something; the spec is that something. Reading it here rather than off the
     * generated class also means the order survives whatever provider annotation the generator
     * happens to emit. Positions pair with parsed scenarios by generation order — each spec's own
     * scenarios first, then each of its Rules', spec after spec — the same order {@link #declaredPositions}
     * produces. An empty spec's placeholder test has no scenario in the spec to pair with.
     */
    private static void attachExampleRows(List<Position> declared, String sourceFilePath,
                                          SpecReadingOptions options, ClassLoader classLoader) {
        if (declared.isEmpty() || sourceFilePath == null) {
            return;
        }
        List<SourceFeatureReader.ParsedScenario> flat = SourceFeatureReader.scenariosInGenerationOrder(
                SourceFeatureReader.parse(sourceFilePath, options, classLoader));
        List<Integer> scenarioSlots = new ArrayList<>();
        for (int i = 0; i < declared.size(); i++) {
            if (!declared.get(i).isPlaceholder()) {
                scenarioSlots.add(i);
            }
        }
        if (flat.size() != scenarioSlots.size()) {
            return;             // the spec has moved on from the generated class; trust neither
        }
        for (int i = 0; i < scenarioSlots.size(); i++) {
            int slot = scenarioSlots.get(i);
            declared.set(slot, declared.get(slot).withExampleRows(flat.get(i).examplesRows()));
        }
    }

    /** The report on disk, or null when there is none or it does not fit this run. */
    private static FeatureReport readIfUsable(FeatureReport fresh, Path target, ObjectMapper mapper) {
        if (!Files.exists(target)) {
            return null;
        }
        FeatureReport previous;
        try {
            previous = mapper.readValue(Files.readString(target), FeatureReport.class);
        } catch (IOException | RuntimeException e) {
            LOGGER.log(Level.FINE, () -> "SpecBinder reporter: existing report at " + target
                    + " could not be read and will be replaced");
            return null;
        }
        if (previous.getSchemaVersion() != FeatureReport.SCHEMA_VERSION) {
            return null;                    // written by another version; shapes may differ
        }
        if (!Objects.equals(previous.getSourceFilePath(), fresh.getSourceFilePath())
                || !Objects.equals(previous.getTestClass(), fresh.getTestClass())) {
            return null;                    // belongs to a different spec
        }
        return previous;
    }

    /**
     * Every scenario slot the generated class declares, in generation order: a spec's own scenarios first, then each
     * of its Rules', spec after spec when the file holds several.
     */
    private static List<Position> declaredPositions(Class<?> testClass) {
        List<Position> positions = new ArrayList<>();
        if (testClass == null) {
            return positions;
        }
        if (SpecBinderReporter.holdsSeveralSpecs(testClass)) {
            for (Class<?> spec : inOrder(nestedClassesOf(testClass, SpecBinderReporter::isSpecClass))) {
                addSlotsOf(positions, List.of(spec), spec.getSimpleName(), null, null);
                for (Class<?> rule : inOrder(nestedClassesOf(spec, cls -> true))) {
                    addSlotsOf(positions, List.of(rule), spec.getSimpleName(), rule.getSimpleName(), displayNameOf(rule));
                }
            }
            return positions;
        }
        List<Class<?>> chain = new ArrayList<>();
        for (Class<?> cls = testClass; cls != null && cls != Object.class; cls = cls.getSuperclass()) {
            chain.add(cls);
        }
        addSlotsOf(positions, chain, null, null, null);
        for (Class<?> rule : inOrder(nestedClassesOf(testClass, cls -> true))) {
            addSlotsOf(positions, List.of(rule), null, rule.getSimpleName(), displayNameOf(rule));
        }
        return positions;
    }

    /** Adds the scenario slots the {@code classes} declare, by ordinal, as slots of the given spec and Rule. */
    private static void addSlotsOf(List<Position> positions, List<Class<?>> classes, String specClass,
                                   String ruleClass, String ruleDisplayName) {
        Map<String, Method> methods = new LinkedHashMap<>();
        for (Class<?> cls : classes) {
            for (Method method : cls.getDeclaredMethods()) {
                if (isScenarioMethod(method.getName())) {
                    methods.putIfAbsent(method.getName(), method);
                }
            }
        }
        List<Method> ordered = new ArrayList<>(methods.values());
        ordered.sort(Comparator.comparingInt(method -> methodOrdinal(method.getName())));
        String owner = ruleClass != null ? ruleClass : specClass;
        for (Method method : ordered) {
            String key = owner == null ? method.getName() : owner + "#" + method.getName();
            positions.add(new Position(key, method.getName(), specClass, ruleClass, ruleDisplayName,
                    hashOn(method), List.of()));
        }
    }

    /** The {@code @Nested} classes declared on {@code outer} or on its superclasses that {@code wanted} accepts. */
    private static List<Class<?>> nestedClassesOf(Class<?> outer, Predicate<Class<?>> wanted) {
        Map<String, Class<?>> nested = new LinkedHashMap<>();
        for (Class<?> cls = outer; cls != null && cls != Object.class; cls = cls.getSuperclass()) {
            for (Class<?> declared : cls.getDeclaredClasses()) {
                if (declared.isAnnotationPresent(Nested.class) && wanted.test(declared)) {
                    nested.putIfAbsent(declared.getSimpleName(), declared);
                }
            }
        }
        return new ArrayList<>(nested.values());
    }

    /** Generated classes by the ordinal their name ends with: {@code Feature_1} before {@code Ability_2}. */
    private static List<Class<?>> inOrder(List<Class<?>> classes) {
        List<Class<?>> ordered = new ArrayList<>(classes);
        ordered.sort(Comparator.comparingInt(cls -> ordinalOf(CLASS_ORDINAL, cls.getSimpleName())));
        return ordered;
    }

    private static boolean isScenarioMethod(String name) {
        return EMPTY_SPEC_PLACEHOLDER.equals(name) || SCENARIO_METHOD.matcher(name).matches();
    }

    /** A scenario method's ordinal; an empty spec's placeholder, the only test of its class, comes first. */
    private static int methodOrdinal(String name) {
        return EMPTY_SPEC_PLACEHOLDER.equals(name) ? 0 : ordinalOf(SCENARIO_METHOD, name);
    }

    private static int ordinalOf(Pattern pattern, String name) {
        Matcher m = pattern.matcher(name);
        return m.matches() ? Integer.parseInt(m.group(1)) : Integer.MAX_VALUE;
    }

    private static String displayNameOf(Class<?> cls) {
        DisplayName name = cls.getAnnotation(DisplayName.class);
        return name != null ? name.value() : cls.getSimpleName();
    }

    private static String hashOn(Method method) {
        ScenarioHash annotation = method.getAnnotation(ScenarioHash.class);
        return annotation == null ? null : annotation.value();
    }

    /** The position part of a node id: {@code Rule_1#method}, or just {@code method}. */
    private static String positionOf(String id) {
        int hash = id.indexOf('#');
        if (hash < 0) {
            return id;
        }
        String method = id.substring(hash + 1);
        int dollar = id.lastIndexOf('$', hash);
        return dollar < 0 ? method : id.substring(dollar + 1, hash) + "#" + method;
    }

    /**
     * Places every result — fresh and carried — at the position it now belongs to, and rebuilds
     * the report's structure around them.
     */
    private static void carryOver(FeatureReport previous, FeatureReport fresh, List<Position> declared,
                                  Class<?> testClass) {
        Map<String, ScenarioNode> placed = new LinkedHashMap<>();
        for (ScenarioNode node : SpecBinderReporter.allScenarios(fresh)) {
            placed.put(positionOf(node.getId()), node);         // a fresh result always wins
        }
        Map<String, Position> byKey = new LinkedHashMap<>();
        for (Position position : declared) {
            byKey.put(position.key(), position);
        }

        // An outline that ran only some of its rows reports only those. Fold the rest in from
        // the record first, so what gets placed describes the whole Examples table rather than
        // just this run's slice of it.
        foldRowsIntoPartialOutlines(previous, placed, byKey);

        // Every recorded result is a candidate, including one whose position a fresh result has
        // just taken: its content may now live at a different position, and discarding it here
        // would lose the outcome of a scenario that merely moved.
        List<ScenarioNode> carryable = SpecBinderReporter.allScenarios(previous);

        // Exact matches first — still at their position, still the same content. Only once those
        // hold their slots can a moved result be matched on content alone, or a scenario sharing
        // content with another could take a slot that belongs to an unchanged one.
        Set<String> claimed = new HashSet<>();
        List<ScenarioNode> unmatched = new ArrayList<>();
        for (ScenarioNode node : carryable) {
            Position at = byKey.get(positionOf(node.getId()));
            if (at != null && !placed.containsKey(at.key()) && sameContent(at, node)) {
                place(placed, claimed, at, node, fresh.getTestClass());
            } else {
                unmatched.add(node);
            }
        }

        // Then results whose content has moved to another position. This runs as its own pass so
        // that a genuinely moved result is not beaten to a free slot by one that merely happens
        // to be processed first.
        List<ScenarioNode> stillUnplaced = new ArrayList<>();
        for (ScenarioNode node : unmatched) {
            Position moved = firstFreeWithHash(declared, placed, claimed, node.getScenarioHash());
            if (moved != null) {
                place(placed, claimed, moved, node, fresh.getTestClass());
            } else {
                stillUnplaced.add(node);
            }
        }

        // Finally results whose position survives but whose content has changed: the scenario was
        // edited since it ran. It keeps the hash it recorded, so a consumer can still tell the
        // outcome describes an older version of the scenario.
        for (ScenarioNode node : stillUnplaced) {
            Position at = byKey.get(positionOf(node.getId()));
            if (at != null && !placed.containsKey(at.key())) {
                place(placed, claimed, at, node, fresh.getTestClass());
            }
            // otherwise the scenario is gone from the spec, so its result goes with it
        }
        rebuild(fresh, declared, placed, testClass);
    }

    /**
     * Whether a recorded result describes the scenario now at {@code position}: the same content, or — for an empty
     * spec's placeholder test, which carries no content to compare — the same placeholder.
     */
    private static boolean sameContent(Position position, ScenarioNode node) {
        if (position.hash() == null) {
            return position.isPlaceholder() && node.getScenarioHash() == null;
        }
        return position.hash().equals(node.getScenarioHash());
    }

    /**
     * For each freshly-run outline, brings forward the recorded outcome of every row the run did
     * not cover.
     *
     * <p>Only a recorded outline describing the same scenario contributes — same position and
     * same content — because a row's outcome means nothing once the steps around it have changed.
     */
    private static void foldRowsIntoPartialOutlines(FeatureReport previous,
                                                    Map<String, ScenarioNode> placed,
                                                    Map<String, Position> byKey) {
        Map<String, ScenarioNode> recorded = new LinkedHashMap<>();
        for (ScenarioNode node : SpecBinderReporter.allScenarios(previous)) {
            recorded.put(positionOf(node.getId()), node);
        }
        for (Map.Entry<String, ScenarioNode> entry : placed.entrySet()) {
            ScenarioNode fresh = entry.getValue();
            ScenarioNode previousNode = recorded.get(entry.getKey());
            Position position = byKey.get(entry.getKey());
            if (!isOutline(fresh) || previousNode == null || !isOutline(previousNode)
                    || position == null
                    || !Objects.equals(fresh.getScenarioHash(), previousNode.getScenarioHash())) {
                continue;
            }
            fresh.setExamples(mergeRows(fresh, previousNode, position));
            rollUp(fresh);
        }
    }

    private static boolean isOutline(ScenarioNode node) {
        return node.getType() == ScenarioNode.Kind.SCENARIO_OUTLINE;
    }

    /**
     * The outline's rows after merging: this run's result for a row that ran, the recorded one
     * for a row that did not, and nothing at all for a row the Examples table no longer holds.
     *
     * <p>Rows are matched on their values rather than their place in the table, so a row keeps
     * its outcome when the table is reordered. The merged list follows the table's current order,
     * which is what a reader of the spec sees.
     */
    private static List<ExampleReport> mergeRows(ScenarioNode fresh, ScenarioNode previous,
                                                 Position position) {
        Map<String, ExampleReport> freshRows = byRowIdentity(fresh);
        Map<String, ExampleReport> recordedRows = byRowIdentity(previous);
        List<ExampleReport> merged = new ArrayList<>();
        for (Map<String, String> declaredRow : position.exampleRows()) {
            String identity = identityOf(declaredRow);
            ExampleReport row = freshRows.get(identity);
            if (row == null) {
                row = recordedRows.get(identity);
            }
            if (row != null) {
                merged.add(row);
            }
        }
        if (merged.isEmpty()) {
            // No usable Examples table to lay the rows out against — keep what ran rather than
            // dropping results on the floor.
            return fresh.getExamples();
        }
        return merged;
    }

    private static Map<String, ExampleReport> byRowIdentity(ScenarioNode outline) {
        Map<String, ExampleReport> rows = new LinkedHashMap<>();
        for (ExampleReport row : nullToEmpty(outline.getExamples())) {
            rows.putIfAbsent(identityOf(row.getExamplesRow()), row);
        }
        return rows;
    }

    /**
     * A row's identity, taken from its values. The row hash is not used: it is absent whenever
     * hash emission is off, and it carries no more information than the values it is derived from.
     */
    private static String identityOf(Map<String, String> values) {
        if (values == null || values.isEmpty()) {
            return "";
        }
        List<String> cells = new ArrayList<>(values.size());
        values.forEach((key, value) -> cells.add(key + "=" + value));
        cells.sort(String::compareTo);
        return String.join("\n", cells);
    }

    /** Re-derives an outline's own status and duration from the rows it now holds. */
    private static void rollUp(ScenarioNode outline) {
        long total = 0L;
        Status worst = null;
        for (ExampleReport row : nullToEmpty(outline.getExamples())) {
            total += row.getDurationMs();
            worst = worstOf(worst, row.getStatus());
        }
        outline.setTotalDurationMs(total);
        outline.setStatus(worst);
    }

    private static Status worstOf(Status current, Status candidate) {
        if (candidate == null) {
            return current;
        }
        return current == null || severity(candidate) > severity(current) ? candidate : current;
    }

    private static int severity(Status status) {
        return switch (status) {
            case FAILED -> 3;
            case ABORTED -> 2;
            case SKIPPED -> 1;
            case PASSED -> 0;
        };
    }

    private static Position firstFreeWithHash(List<Position> declared, Map<String, ScenarioNode> placed,
                                              Set<String> claimed, String hash) {
        if (hash == null) {
            return null;                                        // nothing to match content on
        }
        for (Position position : declared) {
            if (hash.equals(position.hash()) && !claimed.contains(position.key())
                    && !placed.containsKey(position.key())) {
                return position;
            }
        }
        return null;
    }

    /** Re-keys the node's id onto the position it now occupies and records the placement. */
    private static void place(Map<String, ScenarioNode> placed, Set<String> claimed,
                              Position position, ScenarioNode node, String testClass) {
        node.setId(position.idIn(testClass));
        placed.put(position.key(), node);
        claimed.add(position.key());
    }

    /**
     * Lays the placed results back out spec by spec, each spec's own scenarios first and then its Rule groups. A spec
     * or a Rule is listed only when some result sits in it; one that did not run keeps the name its class declares.
     */
    private static void rebuild(FeatureReport fresh, List<Position> declared,
                                Map<String, ScenarioNode> placed, Class<?> testClass) {
        Map<String, SpecReport> freshSpecs = new LinkedHashMap<>();
        Map<String, RuleReport> freshRules = new LinkedHashMap<>();
        for (SpecReport spec : nullToEmpty(fresh.getSpecs())) {
            freshSpecs.put(lastSegmentOf(spec.getId()), spec);
            for (RuleReport rule : nullToEmpty(spec.getRules())) {
                freshRules.put(lastSegmentOf(rule.getId()), rule);
            }
        }
        // a file holding one spec has that spec's entry from the run; it holds every slot
        SpecReport onlySpec = fresh.getSpecs().isEmpty() ? null : fresh.getSpecs().get(0);

        Map<String, SpecReport> specs = new LinkedHashMap<>();
        Map<String, RuleReport> rules = new LinkedHashMap<>();
        for (Position position : declared) {
            ScenarioNode node = placed.get(position.key());
            if (node == null) {
                continue;
            }
            String specKey = position.specClass() == null ? "" : position.specClass();
            SpecReport spec = specs.computeIfAbsent(specKey, key -> {
                SpecReport existing = key.isEmpty() ? onlySpec : freshSpecs.get(key);
                SpecReport out = existing != null ? existing : specOfClass(fresh, testClass, key);
                out.setScenarios(new ArrayList<>());
                out.setRules(new ArrayList<>());
                return out;
            });
            if (position.ruleClass() == null) {
                spec.getScenarios().add(node);
                continue;
            }
            RuleReport rule = rules.computeIfAbsent(position.ruleClass(), key -> {
                RuleReport existing = freshRules.get(key);
                RuleReport out = existing != null ? existing : new RuleReport();
                out.setId(position.classIdIn(fresh.getTestClass()));
                out.setDisplayName(position.ruleDisplayName());
                out.setScenarios(new ArrayList<>());
                spec.getRules().add(out);
                return out;
            });
            rule.getScenarios().add(node);
        }
        fresh.setSpecs(new ArrayList<>(specs.values()));
    }

    /**
     * The entry of a spec that did not run: named, and described, by the class it was generated into, or for a file
     * holding one spec by the test class.
     */
    private static SpecReport specOfClass(FeatureReport fresh, Class<?> testClass, String specClass) {
        SpecReport spec = new SpecReport();
        if (specClass.isEmpty()) {
            spec.setId(fresh.getTestClass());
            return spec;
        }
        spec.setId(fresh.getTestClass() + "$" + specClass);
        for (Class<?> cls = testClass; cls != null && cls != Object.class; cls = cls.getSuperclass()) {
            for (Class<?> declared : cls.getDeclaredClasses()) {
                if (declared.getSimpleName().equals(specClass)) {
                    spec.setDisplayName(displayNameOf(declared));
                    Description description = declared.getAnnotation(Description.class);
                    spec.setDescription(description == null ? null : description.value().strip());
                    return spec;
                }
            }
        }
        return spec;
    }

    /** The last segment of an id naming a class: {@code Ability_2_Rule_1} of {@code pkg.OrdersTest$Ability_2$…}. */
    private static String lastSegmentOf(String id) {
        int dollar = id.lastIndexOf('$');
        return dollar < 0 ? "" : id.substring(dollar + 1);
    }

    private static FeatureReport recomputeDerivedFields(FeatureReport report) {
        List<ScenarioNode> all = SpecBinderReporter.allScenarios(report);
        Summary summary = new Summary();
        Instant newest = null;
        long total = 0;
        for (ScenarioNode node : all) {
            // An outline counts once per example row, not once for the outline: that is what the
            // reporter records during a full run, and a merged report must read the same way.
            if (isOutline(node)) {
                for (ExampleReport row : nullToEmpty(node.getExamples())) {
                    if (row.getStatus() != null) {
                        summary.increment(row.getStatus());
                    }
                }
            } else if (node.getStatus() != null) {
                summary.increment(node.getStatus());
            }
            Instant started = startedAt(node);
            if (started != null && (newest == null || started.isAfter(newest))) {
                newest = started;
            }
            total += durationOf(node);
        }
        report.setSummary(summary);
        // The most recent moment, so the header says when the report was last brought up to date.
        // Any run's own scenarios are newer than anything carried over, so this is effectively the
        // moment the last scenario of this run started.
        if (newest != null) {
            report.setExecutedAt(newest);
        }
        report.setTotalDurationMs(total);
        return report;
    }

    /** A plain scenario carries its own moment; an outline's is the latest of its rows. */
    private static Instant startedAt(ScenarioNode node) {
        if (node.getStartedAt() != null) {
            return node.getStartedAt();
        }
        Instant latest = null;
        for (ExampleReport row : nullToEmpty(node.getExamples())) {
            if (row.getStartedAt() != null && (latest == null || row.getStartedAt().isAfter(latest))) {
                latest = row.getStartedAt();
            }
        }
        return latest;
    }

    private static long durationOf(ScenarioNode node) {
        if (node.getDurationMs() != null) {
            return node.getDurationMs();
        }
        return node.getTotalDurationMs() != null ? node.getTotalDurationMs() : 0L;
    }


    private static <T> List<T> nullToEmpty(List<T> list) {
        return list == null ? List.of() : list;
    }
}
