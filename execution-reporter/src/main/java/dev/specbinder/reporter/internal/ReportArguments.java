package dev.specbinder.reporter.internal;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.specbinder.reporter.*;

import java.lang.reflect.Method;
import java.util.*;
import java.util.function.Consumer;

/**
 * Keeps the step arguments of a report writable, so no single value costs a test class its whole report: the report is
 * written in one piece, and one value the writer can't handle would otherwise stop it being written at all.
 */
public final class ReportArguments {

    private static final String CUCUMBER_DATA_TABLE = "io.cucumber.datatable.DataTable";

    /** The kinds of the typed {@code {type, value, ...}} entries the reporter wraps a step's arguments in. */
    private static final Set<String> ENTRY_TYPES = Set.of("simple", "docString", "dataTable");

    private ReportArguments() {
    }

    /**
     * Whether a step argument is a Cucumber DataTable, as with the CUCUMBER_DATA_TABLE data table type.
     */
    public static boolean isCucumberDataTable(Object value) {
        return value != null && CUCUMBER_DATA_TABLE.equals(value.getClass().getName());
    }

    /**
     * Replaces each Cucumber DataTable among the steps' arguments with its rows, each keyed by the names in the table's
     * first row, in column order: the shape a data table of objects or maps has there. A DataTable is left only in a
     * scenario whose hash is missing or doesn't match the spec; where it matches, the table is already a
     * {@code dataTable} entry built from the spec. The DataTable itself can't be written: it holds Cucumber's table
     * converter. When a name appears twice in the first row, a row holds the value of the last column with that name.
     */
    public static void recordDataTablesAsRows(FeatureReport report) {
        forEachStep(report, step -> {
            List<Object> args = step.getArguments();
            if (args == null || args.stream().noneMatch(ReportArguments::isCucumberDataTable)) {
                return;
            }
            List<Object> replaced = new ArrayList<>(args.size());
            for (Object arg : args) {
                replaced.add(isCucumberDataTable(arg) ? rowsOf(arg) : arg);
            }
            step.setArguments(replaced);
        });
    }

    /**
     * A Cucumber DataTable's rows after the first, each keyed by the names in the first. Its cells are read through its
     * public {@code cells()} method: the reporter doesn't depend on Cucumber's data table library, which only some
     * projects have. A table whose cells can't be read is returned as it is.
     */
    private static Object rowsOf(Object dataTable) {
        List<?> cells;
        try {
            Method cellsMethod = dataTable.getClass().getMethod("cells");
            cells = (List<?>) cellsMethod.invoke(dataTable);
        } catch (ReflectiveOperationException | RuntimeException e) {
            return dataTable;
        }
        List<Map<String, Object>> rows = new ArrayList<>();
        if (cells == null || cells.isEmpty()) {
            return rows;
        }
        List<?> names = (List<?>) cells.get(0);
        for (int r = 1; r < cells.size(); r++) {
            List<?> values = (List<?>) cells.get(r);
            Map<String, Object> row = new LinkedHashMap<>();
            for (int c = 0; c < names.size() && c < values.size(); c++) {
                row.put(String.valueOf(names.get(c)), values.get(c));
            }
            rows.add(row);
        }
        return rows;
    }

    /**
     * Replaces each step argument {@code mapper} can't write with its text, what its {@code toString()} gives. Of a
     * typed entry, only the {@code value} becomes text, and the entry keeps its type. Returns whether any argument was
     * replaced. Meant for after writing the report failed: checking every argument on its own costs a second write of
     * it, which a report that writes doesn't need.
     */
    public static boolean writeUnwritableValuesAsText(FeatureReport report, ObjectMapper mapper) {
        boolean[] replacedAny = {false};
        forEachStep(report, step -> {
            List<Object> args = step.getArguments();
            if (args == null || args.isEmpty()) {
                return;
            }
            List<Object> replaced = new ArrayList<>(args.size());
            boolean changed = false;
            for (Object arg : args) {
                Object writable = writable(arg, mapper);
                changed |= writable != arg;
                replaced.add(writable);
            }
            if (changed) {
                step.setArguments(replaced);
                replacedAny[0] = true;
            }
        });
        return replacedAny[0];
    }

    private static Object writable(Object arg, ObjectMapper mapper) {
        if (canWrite(arg, mapper)) {
            return arg;
        }
        if (isTypedEntry(arg)) {
            Map<Object, Object> entry = new LinkedHashMap<>((Map<?, ?>) arg);
            entry.put("value", asText(entry.get("value")));
            return entry;
        }
        return asText(arg);
    }

    private static boolean canWrite(Object value, ObjectMapper mapper) {
        try {
            mapper.writeValueAsBytes(value);
            return true;
        } catch (JsonProcessingException e) {
            return false;
        }
    }

    private static boolean isTypedEntry(Object arg) {
        return arg instanceof Map<?, ?> map
                && map.get("type") instanceof String type
                && ENTRY_TYPES.contains(type)
                && map.containsKey("value");
    }

    /**
     * A value's text; its class name when even {@code toString()} fails, so writing the report never does.
     */
    private static String asText(Object value) {
        try {
            return String.valueOf(value);
        } catch (RuntimeException e) {
            return value.getClass().getName();
        }
    }

    /**
     * Every step of the report, sub-steps included: the Background and scenario steps of each scenario, an outline's
     * template steps and the steps of each of its example rows.
     */
    private static void forEachStep(FeatureReport report, Consumer<StepReport> action) {
        for (SpecReport spec : orEmpty(report.getSpecs())) {
            forEachStepOf(spec.getScenarios(), action);
            for (RuleReport rule : orEmpty(spec.getRules())) {
                forEachStepOf(rule.getScenarios(), action);
            }
        }
    }

    private static void forEachStepOf(List<ScenarioNode> scenarios, Consumer<StepReport> action) {
        for (ScenarioNode scenario : orEmpty(scenarios)) {
            forEachStepIn(scenario.getBackgroundSteps(), action);
            forEachStepIn(scenario.getSteps(), action);
            forEachStepIn(scenario.getTemplateSteps(), action);
            for (ExampleReport row : orEmpty(scenario.getExamples())) {
                forEachStepIn(row.getBackgroundSteps(), action);
                forEachStepIn(row.getSteps(), action);
            }
        }
    }

    private static void forEachStepIn(List<StepReport> steps, Consumer<StepReport> action) {
        for (StepReport step : orEmpty(steps)) {
            action.accept(step);
            forEachStepIn(step.getSubSteps(), action);
        }
    }

    private static <T> List<T> orEmpty(List<T> list) {
        return list == null ? List.of() : list;
    }
}
