package dev.specbinder.processor.gherkin;

import dev.specbinder.processor.config.GeneratorOptions;
import dev.specbinder.processor.exception.ProcessingException;
import dev.specbinder.processor.gherkin.utils.StepValues;
import dev.specbinder.processor.gherkin.utils.TypeInferenceUtils;
import dev.specbinder.processor.utils.ElementMethodUtils;
import dev.specbinder.processor.utils.MethodNamingUtils;
import dev.specbinder.processor.utils.ParameterConversionUtils;
import dev.specbinder.processor.utils.StepKeywordUtils;
import dev.specbinder.processor.utils.StepKeywordUtils.ResolvedStepKeyword;
import io.cucumber.messages.types.*;

import javax.annotation.processing.ProcessingEnvironment;
import javax.lang.model.element.TypeElement;
import javax.lang.model.type.TypeMirror;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static dev.specbinder.annotations.Gherkin2JUnitOptions.DATA_TABLE_PARAMETER_TYPE.LIST_OF_OBJECT_PARAMS;

/**
 * Works out the types of the values of composite steps before any code is generated, across all uses of each
 * composite step:
 * - a type fixed by a sub-step's step method in the base class, for a value the sub-step receives as
 *   {@code "<$pN>"}, becomes the value's type; when sub-steps fix different types for one value, the type fixed first
 *   in the spec wins
 * - otherwise the type is inferred from the parent step's literals of all uses, widened like for regular steps
 * The columns of a composite step's data table are typed the same way: by the types sub-steps fix for the cells they
 * receive as {@code "<$column>"}, or else from the cells of all uses. With the LIST_OF_OBJECT_PARAMS data table type,
 * sub-steps that fix different types for one column are a generator error.
 * <p>
 * A sub-step whose step method is generated doesn't fix a type: the value or cell it receives as a reference alone
 * is linked to the step method's value, and linked values take one type. So a generated step method is typed across
 * all its uses (the values and cells its sub-steps receive, the literals of its sub-steps and of its regular steps,
 * whatever their keyword), and the type it widens to spreads to every value and cell linked to it.
 */
public class CompositeStepTypeResolver {

    private static final Pattern quotedValuePattern = Pattern.compile("\"(?<value>([^\"\\\\]|\\\\.)*?)\"");
    private static final Pattern wholeParentValueReferencePattern = Pattern.compile("<\\$p(?<number>[1-9]\\d*)>");
    // A reference to a parent step value anywhere in a text, other than an escaped one, \<$p1>
    private static final Pattern parentValueReferencePattern = Pattern.compile("(?<!\\\\)<\\$p(?<number>[1-9]\\d*)>");
    private static final Pattern wholeReferencePattern =
            Pattern.compile("<\\$(?<name>[^<>\\[\\]\"]+?)(?<rowIndex>\\[[^\\]]*])?>");
    // The column types a generated data table row type can have
    private static final Set<String> COLUMN_TYPES =
            Set.of("Boolean", "Integer", "Long", "BigDecimal", "Double", "Character", "String");

    // <$dataTable> standing alone at the end of a sub-step's text, in double quotes or not
    private static final Pattern dataTableReferenceAtEndPattern =
            Pattern.compile("^(?<text>.*?)\\s*(?:\"<\\$dataTable>\"|(?<!\\S)<\\$dataTable>)\\s*$");
    // <$docString> standing alone at the end of a sub-step's text, in double quotes or not
    private static final Pattern docStringReferenceAtEndPattern =
            Pattern.compile("^(?<text>.*?)\\s*(?:\"<\\$docString>\"|(?<!\\S)<\\$docString>)\\s*$");

    private final ProcessingEnvironment processingEnv;
    private final GeneratorOptions options;
    private final Map<String, List<ElementMethodUtils.MethodSignature>> baseClassMethodSignatures;
    // The composite step method name of each sub-step's parent step
    private final Map<Step, String> parentMethodNameBySubStep = new IdentityHashMap<>();
    // The value types of each composite step, by composite step method name
    private final Map<String, List<Class<?>>> valueTypesByMethod = new HashMap<>();
    // The composite step method name of each composite step's parent step
    private final Map<Step, String> parentMethodNameByParentStep = new IdentityHashMap<>();
    // The data table columns of each composite step, the cells of all uses by column, and the types sub-steps fix for
    // the columns, by composite step method name
    private final Map<String, List<String>> columnsByMethod = new HashMap<>();
    private final Map<String, Map<String, List<String>>> columnCellsByMethod = new HashMap<>();
    private final Map<String, Map<String, FixedType>> fixedColumnTypesByMethod = new HashMap<>();
    // The row type of each composite step's data table that sub-steps take as "<$dataTable>", by composite step method name
    private final Map<String, DataTableRowType> dataTableRowTypesByMethod = new HashMap<>();
    // The values of step methods and the data table columns of composite steps, typed together when linked
    private final LinkedValues linkedValues;
    // The number of values of each composite step method, and of each generated step method of sub-steps, by name
    private final Map<String, Integer> valueCountByCompositeMethod = new LinkedHashMap<>();
    // The Examples columns of the scenario outline each step is in, and the column values parent steps are linked to
    private final Map<Step, ExamplesColumns> examplesColumnsByStep = new IdentityHashMap<>();
    private final Map<String, String> columnValueByExamplesColumnTypeKey = new LinkedHashMap<>();
    private final Map<String, List<String>> cellsByExamplesColumnValue = new HashMap<>();
    private final Map<String, Integer> valueCountByGeneratedSubStepMethod = new LinkedHashMap<>();
    private final Map<String, Integer> valueCountByStepMethod = new LinkedHashMap<>();
    // The uses of each step method taking a data table, by singleRecordKey, in spec order; a composite step's own
    // method isn't among them, as it always takes its data table as a List
    private final Map<String, List<DataTableUse>> dataTableUsesByStepMethod = new LinkedHashMap<>();

    /**
     * The row type of a composite step's data table that sub-steps take as {@code "<$dataTable>"}: named after the
     * first of these sub-steps in the spec, or the custom row type the step method in the base class of one of them
     * takes.
     *
     * @param recordStepText the text of the first sub-step taking the data table, which names a generated row type
     * @param baseRowType the custom row type from the base class, or null
     * @param subStepMethodName the name of the sub-step method in the base class taking the custom row type, or null
     * @param line the line of the sub-step taking the custom row type, or 0
     */
    public record DataTableRowType(String recordStepText, TypeElement baseRowType, String subStepMethodName, long line) {
    }

    /**
     * The Examples columns of a scenario outline, with their values from all its Examples tables.
     *
     * @param outlineNumber the number of the scenario outline among those of the spec files
     * @param cellsByColumn the values of each column
     */
    private record ExamplesColumns(int outlineNumber, Map<String, List<String>> cellsByColumn) {
    }

    /**
     * A type a sub-step's step method in the base class fixes for a value it receives.
     */
    /**
     * A use of a step method taking a data table: the step's text, the line of the table's first row, and the number
     * of records the table holds — data rows, or value columns of a vertical table.
     */
    private record DataTableUse(String methodName, String stepText, long line, int recordCount) {
    }

    private record FixedType(Class<?> type, String methodName, long line) {
    }

    /**
     * The values whose types are worked out together: the values of step methods by position (a composite step
     * method shares them with the regular step method overloading it) and the data table columns of composite steps.
     * Linked values take one type: a value's own fixed type, or else the type fixed first for any value linked to it,
     * or else the type the literals of all of them widen to; a value nothing types has no type.
     * Linked values a sub-step places inside a text whose literals widen to BigDecimal stay a BigDecimal, even where
     * a Double or Float is fixed for them, as those would write 10.60 as 10.6. Linked values placed inside a text whose
     * type would write a literal differently, like "1.50e3" as a Double, 1500.0, stay a String.
     */
    private static final class LinkedValues {
        // Each linked value points to another value of its group, up to the one naming the group
        private final Map<String, String> linkedTo = new HashMap<>();
        private final Set<String> linked = new HashSet<>();
        private final Map<String, List<String>> literals = new HashMap<>();
        // In the order the types are fixed
        private final Map<String, Class<?>> fixedTypes = new LinkedHashMap<>();
        private final Set<String> placedInText = new HashSet<>();
        private Map<String, Class<?>> typesByGroup;
        private Set<String> groupsKeepingDecimals;
        // The groups a text keeps as Strings, with the type that would write their numbers differently
        private Map<String, Class<?>> typesKeptAsText;
        // Whether every decimal is typed BigDecimal, rather than only one ending in a zero
        private final boolean alwaysUseBigDecimal;

        LinkedValues(boolean alwaysUseBigDecimal) {
            this.alwaysUseBigDecimal = alwaysUseBigDecimal;
        }

        void addLiteral(String value, String literal) {
            literals.computeIfAbsent(value, key -> new ArrayList<>()).add(literal);
            typesByGroup = null;
        }

        /**
         * Fixes the type of a value, unless one is fixed for it already; a null type fixes nothing.
         */
        void fix(String value, Class<?> type) {
            if (type != null) {
                fixedTypes.putIfAbsent(value, type);
                typesByGroup = null;
            }
        }

        void placeInText(String value) {
            placedInText.add(value);
            typesByGroup = null;
        }

        void link(String value, String otherValue) {
            linked.add(value);
            linked.add(otherValue);
            String group = group(value);
            String otherGroup = group(otherValue);
            if (!group.equals(otherGroup)) {
                linkedTo.put(otherGroup, group);
            }
            typesByGroup = null;
        }

        boolean isLinked(String value) {
            return linked.contains(value);
        }

        Class<?> typeOf(String value) {
            if (typesByGroup == null) {
                computeTypesByGroup();
            }
            if (typesKeptAsText.containsKey(group(value))) {
                return String.class;
            }
            Class<?> fixedType = fixedTypes.get(value);
            if (fixedType != null) {
                return groupsKeepingDecimals.contains(group(value)) && isFloatingPoint(fixedType)
                        ? BigDecimal.class
                        : fixedType;
            }
            return typesByGroup.get(group(value));
        }

        /**
         * Returns the type a value would have if a text didn't keep it a String, like Double for "1.50e3", or null
         * when it isn't kept a String.
         */
        Class<?> typeKeptAsText(String value) {
            if (typesByGroup == null) {
                computeTypesByGroup();
            }
            return typesKeptAsText.get(group(value));
        }

        private void computeTypesByGroup() {
            Map<String, Class<?>> types = new HashMap<>();
            for (Map.Entry<String, Class<?>> fixedType : fixedTypes.entrySet()) {
                types.putIfAbsent(group(fixedType.getKey()), fixedType.getValue());
            }
            Map<String, List<String>> literalsByGroup = new HashMap<>();
            for (Map.Entry<String, List<String>> valueLiterals : literals.entrySet()) {
                literalsByGroup.computeIfAbsent(group(valueLiterals.getKey()), group -> new ArrayList<>())
                        .addAll(valueLiterals.getValue());
            }
            Set<String> groupsPlacedInText = new HashSet<>();
            for (String value : placedInText) {
                groupsPlacedInText.add(group(value));
            }
            groupsKeepingDecimals = new HashSet<>();
            typesKeptAsText = new HashMap<>();
            for (Map.Entry<String, List<String>> groupLiterals : literalsByGroup.entrySet()) {
                Class<?> widenedType =
                        ParameterConversionUtils.inferTypeForAllValues(groupLiterals.getValue(), alwaysUseBigDecimal);
                String group = groupLiterals.getKey();
                // Only a decimal ending in a zero changes as a Double, so a hand-written Double keeps getting the others
                if (widenedType == BigDecimal.class && groupsPlacedInText.contains(group)
                        && groupLiterals.getValue().stream().anyMatch(ParameterConversionUtils::isDecimalEndingInZero)) {
                    groupsKeepingDecimals.add(group);
                    if (isFloatingPoint(types.get(group))) {
                        types.put(group, BigDecimal.class);
                    }
                }
                types.putIfAbsent(group, widenedType);
                // A number its type would write differently in the text, like "1.50e3" as a Double, 1500.0, or "+5" as
                // an Integer, 5, stays a String, which keeps its text
                Class<?> textType = types.get(group);
                if (groupsPlacedInText.contains(group) && groupLiterals.getValue().stream()
                        .anyMatch(literal -> !ParameterConversionUtils.writtenUnchanged(literal, textType))) {
                    typesKeptAsText.put(group, textType);
                    types.put(group, String.class);
                }
            }
            typesByGroup = types;
        }

        private static boolean isFloatingPoint(Class<?> type) {
            return type == Double.class || type == Float.class;
        }

        private String group(String value) {
            String group = value;
            while (linkedTo.containsKey(group)) {
                group = linkedTo.get(group);
            }
            return group;
        }
    }

    /**
     * Constructs a resolver for the composite steps of the spec files of a generated class.
     *
     * @param processingEnv the processing environment
     * @param options the generator options
     * @param baseType the base class of the generated class
     */
    public CompositeStepTypeResolver(ProcessingEnvironment processingEnv, GeneratorOptions options, TypeElement baseType) {
        this.processingEnv = processingEnv;
        this.options = options;
        this.linkedValues = new LinkedValues(options.isAlwaysUseBigDecimal());
        this.baseClassMethodSignatures = baseType != null
                ? ElementMethodUtils.getAllInheritedMethodSignatures(processingEnv, baseType)
                : Map.of();
    }

    /**
     * Returns the key under which the value types of a composite step are kept among the pre-computed step types.
     *
     * @param compositeMethodName the name of the composite step method
     * @return the key for the composite step's value types
     */
    static String typesKey(String compositeMethodName) {
        return "composite step method " + compositeMethodName;
    }

    /**
     * Returns the key under which the types a composite step's values would have if a text didn't keep them Strings
     * are kept among the pre-computed step types, with null for a value not kept a String; a step method in the base
     * class taking such a value as a number gets it parsed.
     *
     * @param compositeMethodName the name of the composite step method
     * @return the key for the types of the composite step's values kept as text
     */
    static String typesKeptAsTextKey(String compositeMethodName) {
        return "types kept as text of composite step method " + compositeMethodName;
    }

    /**
     * Returns the key under which the value types of a generated step method that sub-steps call are kept among the
     * pre-computed step types; each type is null when nothing types the value.
     *
     * @param methodName the name of the step method
     * @param valueCount the number of the step's quoted values
     * @return the key for the step method's value types
     */
    static String stepMethodTypesKey(String methodName, int valueCount) {
        return "step method " + methodName + " with " + valueCount + " values";
    }

    /**
     * Returns the key under which a step method taking a data table is marked among the pre-computed step types when
     * every use of it holds one record; without the key, the step method takes its data table as a List.
     *
     * @param methodName the name of the step method
     * @param valueCount the number of the step's quoted values
     * @return the key marking the step method as taking one record
     */
    static String singleRecordKey(String methodName, int valueCount) {
        return "data table of step method " + methodName + " with " + valueCount + " values holding one record";
    }

    /**
     * Returns the name under which a value of a step method, or of a composite step method, is linked to other values.
     */
    private static String stepMethodValue(String methodName, int valueCount, int index) {
        return "value " + index + " of " + methodName + " with " + valueCount + " values";
    }

    /**
     * Returns the name under which a data table column of a composite step is linked to other values.
     */
    private static String columnValue(String compositeMethodName, String column) {
        return "column " + column + " of " + compositeMethodName;
    }

    /**
     * Returns the key under which the type of an Examples column filling a value of a composite step is kept among the
     * pre-computed step types.
     *
     * @param step the step whose quoted value is the column's placeholder
     * @param column the name of the column
     * @return the key for the column's type
     */
    static String examplesColumnTypeKey(Step step, String column) {
        return "Examples column " + column + " filling the step on line " + step.getLocation().getLine() + ": "
                + step.getText();
    }

    /**
     * Returns the key under which the type of an Examples column's own values is kept among the pre-computed step
     * types, for a column filling a value of a step whose type is another one; the column's own type tells whether a
     * step method in the base class taking a number can get the column's value converted.
     *
     * @param step the step whose quoted value is the column's placeholder
     * @param column the name of the column
     * @return the key for the type of the column's own values
     */
    static String examplesColumnOwnTypeKey(Step step, String column) {
        return ownTypeKey(examplesColumnTypeKey(step, column));
    }

    private static String ownTypeKey(String examplesColumnTypeKey) {
        return "own type of " + examplesColumnTypeKey;
    }

    /**
     * Returns the name under which an Examples column of a scenario outline is linked to other values.
     */
    private static String examplesColumnValue(int outlineNumber, String column) {
        return "Examples column " + column + " of scenario outline " + outlineNumber;
    }

    /**
     * Returns the steps of each scenario and background of the given spec files, in spec order.
     *
     * @param features the spec files' features
     * @return the steps of each scenario and background
     */
    public static List<List<Step>> stepListsOf(List<Feature> features) {
        List<List<Step>> stepLists = new ArrayList<>();
        for (FeatureChild child : features.stream().flatMap(feature -> feature.getChildren().stream()).toList()) {
            if (child.getScenario().isPresent()) {
                stepLists.add(child.getScenario().get().getSteps());
            }
            if (child.getRule().isPresent()) {
                for (RuleChild ruleChild : child.getRule().get().getChildren()) {
                    if (ruleChild.getScenario().isPresent()) {
                        stepLists.add(ruleChild.getScenario().get().getSteps());
                    }
                    if (ruleChild.getBackground().isPresent()) {
                        stepLists.add(ruleChild.getBackground().get().getSteps());
                    }
                }
            }
            if (child.getBackground().isPresent()) {
                stepLists.add(child.getBackground().get().getSteps());
            }
        }
        return stepLists;
    }

    /**
     * Returns the value types of each composite step in the given step lists, keyed by {@link #typesKey(String)}.
     *
     * @param stepLists the steps of each scenario and background, in spec order
     * @return the value types of each composite step
     */
    public Map<String, List<Class<?>>> resolve(List<List<Step>> stepLists) {
        for (List<Step> steps : stepLists) {
            collectCompositeSteps(steps);
        }

        Map<String, List<Class<?>>> result = new HashMap<>();
        // A value nothing else types is a String, like a regular step's value without literals
        for (Map.Entry<String, Integer> compositeMethod : valueCountByCompositeMethod.entrySet()) {
            List<Class<?>> types = new ArrayList<>();
            for (Class<?> type : valueTypesOf(compositeMethod.getKey(), compositeMethod.getValue())) {
                types.add(type != null ? type : String.class);
            }
            valueTypesByMethod.put(compositeMethod.getKey(), types);
            result.put(typesKey(compositeMethod.getKey()), types);
            List<Class<?>> typesKeptAsText = new ArrayList<>();
            for (int i = 0; i < compositeMethod.getValue(); i++) {
                typesKeptAsText.add(linkedValues.typeKeptAsText(
                        stepMethodValue(compositeMethod.getKey(), compositeMethod.getValue(), i)));
            }
            if (typesKeptAsText.stream().anyMatch(Objects::nonNull)) {
                result.put(typesKeptAsTextKey(compositeMethod.getKey()), typesKeptAsText);
            }
        }
        // A step method is typed across all its uses, whatever their keyword, the Examples columns filling it included
        Map<String, Integer> valueCountByMethod = new LinkedHashMap<>(valueCountByGeneratedSubStepMethod);
        valueCountByStepMethod.forEach(valueCountByMethod::putIfAbsent);
        for (Map.Entry<String, Integer> stepMethod : valueCountByMethod.entrySet()) {
            result.put(stepMethodTypesKey(stepMethod.getKey(), stepMethod.getValue()),
                    valueTypesOf(stepMethod.getKey(), stepMethod.getValue()));
        }
        // An Examples column takes the type of the values it fills, unless a value of the column can't be converted to
        // it, as a type fixed by a step method in the base class may be: then it keeps its own type, and the call
        // passing it fails to compile. A column taking its own type is left to be typed like any Examples column.
        for (Map.Entry<String, String> examplesColumn : columnValueByExamplesColumnTypeKey.entrySet()) {
            String columnValue = examplesColumn.getValue();
            Class<?> linkedType = linkedValues.typeOf(columnValue);
            List<String> cells = cellsByExamplesColumnValue.get(columnValue);
            Class<?> ownType = ParameterConversionUtils.inferTypeForAllValues(cells, options.isAlwaysUseBigDecimal());
            Class<?> type = linkedType != null
                    && cells.stream().allMatch(cell -> ParameterConversionUtils.canConvert(cell, linkedType))
                    ? linkedType
                    : ownType;
            if (type != ownType) {
                result.put(examplesColumn.getKey(), List.of(type));
                result.put(ownTypeKey(examplesColumn.getKey()), List.of(ownType));
            }
        }
        // A step method whose data table holds one record in every use may take that record as one object
        for (Map.Entry<String, List<DataTableUse>> stepMethod : dataTableUsesByStepMethod.entrySet()) {
            if (stepMethod.getValue().stream().allMatch(use -> use.recordCount() == 1)) {
                result.put(stepMethod.getKey(), List.of());
            }
        }
        return result;
    }

    /**
     * Returns the value types of each composite step in the given spec files, keyed by {@link #typesKey(String)}, and
     * the types of the Examples columns filling their values, keyed by {@link #examplesColumnTypeKey(Step, String)}.
     *
     * @param features the spec files' features
     * @return the value types of each composite step and of the Examples columns filling them
     */
    public Map<String, List<Class<?>>> resolveFeatures(List<Feature> features) {
        List<Scenario> scenarios = new ArrayList<>();
        for (FeatureChild child : features.stream().flatMap(feature -> feature.getChildren().stream()).toList()) {
            child.getScenario().ifPresent(scenarios::add);
            child.getRule().ifPresent(rule -> rule.getChildren().forEach(ruleChild ->
                    ruleChild.getScenario().ifPresent(scenarios::add)));
        }
        for (Scenario scenario : scenarios) {
            if (scenario.getExamples().isEmpty()) {
                continue;
            }
            Map<String, List<String>> cellsByColumn = new LinkedHashMap<>();
            for (Examples examples : scenario.getExamples()) {
                if (examples.getTableHeader().isEmpty()) {
                    continue;
                }
                List<TableCell> header = examples.getTableHeader().get().getCells();
                for (TableRow row : examples.getTableBody()) {
                    for (int i = 0; i < header.size() && i < row.getCells().size(); i++) {
                        cellsByColumn.computeIfAbsent(header.get(i).getValue().trim(), column -> new ArrayList<>())
                                .add(row.getCells().get(i).getValue().trim());
                    }
                }
            }
            ExamplesColumns examplesColumns = new ExamplesColumns(examplesColumnsByStep.size(), cellsByColumn);
            for (Step step : scenario.getSteps()) {
                examplesColumnsByStep.put(step, examplesColumns);
            }
        }
        return resolve(stepListsOf(features));
    }

    /**
     * Returns the types of the values of a step method, or of a composite step method, with null for a value nothing
     * types.
     */
    private List<Class<?>> valueTypesOf(String methodName, int valueCount) {
        List<Class<?>> types = new ArrayList<>();
        for (int i = 0; i < valueCount; i++) {
            types.add(linkedValues.typeOf(stepMethodValue(methodName, valueCount, i)));
        }
        return types;
    }

    /**
     * Returns the type a data table column of a composite step shares with the values linked to it, or null when no
     * value is linked to it.
     */
    private Class<?> linkedColumnType(String compositeMethodName, String column) {
        String value = columnValue(compositeMethodName, column);
        return linkedValues.isLinked(value) ? linkedValues.typeOf(value) : null;
    }

    /**
     * Returns the known column type of a data table cell of a composite step:
     * - for a parent step's cell, the type sub-steps fix for its column, or else the type its column shares with the
     *   generated step method values linked to it
     * - for a sub-step's cell that holds only a reference to its parent step, the type of the value or column it
     *   refers to, e.g. "Integer" for {@code <$p2>} when the parent step's second value is an Integer
     * Returns null for other cells, for the cells of other steps, and for types a data table column can't have.
     *
     * @param step the step the data table belongs to
     * @param column the cell's column
     * @param cellValue the cell's value
     * @return the cell's column type, or null
     */
    public String knownCellType(Step step, String column, String cellValue) {
        String parentMethodName = parentMethodNameByParentStep.get(step);
        if (parentMethodName != null) {
            FixedType fixedType = fixedColumnTypesByMethod.getOrDefault(parentMethodName, Map.of()).get(column);
            return columnTypeName(fixedType != null ? fixedType.type() : linkedColumnType(parentMethodName, column));
        }

        parentMethodName = parentMethodNameBySubStep.get(step);
        Matcher reference = wholeReferencePattern.matcher(cellValue.trim());
        if (parentMethodName == null || !reference.matches()) {
            return null;
        }
        Integer valueNumber = parentValueNumber(cellValue.trim());
        List<Class<?>> valueTypes = valueTypesByMethod.getOrDefault(parentMethodName, List.of());
        if (valueNumber != null && valueNumber <= valueTypes.size()) {
            return columnTypeName(valueTypes.get(valueNumber - 1));
        }
        String referredColumn = reference.group("name");
        FixedType fixedType = fixedColumnTypesByMethod.getOrDefault(parentMethodName, Map.of()).get(referredColumn);
        if (fixedType != null) {
            return columnTypeName(fixedType.type());
        }
        Class<?> linkedColumnType = linkedColumnType(parentMethodName, referredColumn);
        if (linkedColumnType != null) {
            return columnTypeName(linkedColumnType);
        }
        List<String> cells = columnCellsByMethod.getOrDefault(parentMethodName, Map.of()).get(referredColumn);
        return cells != null ? TypeInferenceUtils.inferTypeForColumn(cells, options.isAlwaysUseBigDecimal()) : null;
    }

    /**
     * Returns the composite step method name of a composite step's parent step, or null for other steps.
     *
     * @param step the step
     * @return the composite step method name, or null
     */
    public String compositeMethodNameOf(Step step) {
        return parentMethodNameByParentStep.get(step);
    }

    /**
     * Returns the row type of a composite step's data table that sub-steps take as {@code "<$dataTable>"}, or null
     * when no sub-step takes it.
     *
     * @param compositeMethodName the composite step method name
     * @return the row type of the composite step's data table, or null
     */
    public DataTableRowType dataTableRowTypeOf(String compositeMethodName) {
        return dataTableRowTypesByMethod.get(compositeMethodName);
    }

    /**
     * Returns the text of a sub-step that ends with <$dataTable> standing alone, in double quotes or not, without the
     * reference, or null for other sub-steps.
     *
     * @param subStep the sub-step
     * @return the sub-step's text without "<$dataTable>", or null
     */
    static String textWithoutDataTableReference(Step subStep) {
        Matcher reference = dataTableReferenceAtEndPattern.matcher(subStep.getText());
        return reference.matches() ? reference.group("text") : null;
    }

    /**
     * Returns the text of a sub-step that ends with "<$docString>" and has no DocString of its own, without the
     * reference, or null for other sub-steps.
     *
     * @param subStep the sub-step
     * @return the sub-step's text without "<$docString>", or null
     */
    static String textWithoutDocStringReference(Step subStep) {
        Matcher reference = docStringReferenceAtEndPattern.matcher(subStep.getText());
        return reference.matches() && subStep.getDocString().isEmpty() ? reference.group("text") : null;
    }

    private static String columnTypeName(Class<?> type) {
        return type != null && COLUMN_TYPES.contains(type.getSimpleName()) ? type.getSimpleName() : null;
    }

    /**
     * Returns the number N of a text that is only a reference to a parent step value, written as <$pN>, or null.
     *
     * @param text the quoted value or data table cell
     * @return the number of the parent step value, or null
     */
    static Integer parentValueNumber(String text) {
        Matcher reference = wholeParentValueReferencePattern.matcher(text);
        return reference.matches() ? Integer.valueOf(reference.group("number")) : null;
    }

    /**
     * Returns the numbers of the parent step values a sub-step places inside a text: in a quoted value together with
     * other text, in a cell of its data table or in its DocString.
     *
     * @param subStep the sub-step
     * @return the numbers of the parent step values, from 1
     */
    static Set<Integer> parentValuesPlacedInText(Step subStep) {
        Set<Integer> valueNumbers = new HashSet<>();
        Matcher quotedValue = quotedValuePattern.matcher(subStep.getText());
        while (quotedValue.find()) {
            if (parentValueNumber(quotedValue.group("value")) == null) {
                addReferencedValueNumbers(quotedValue.group("value"), valueNumbers);
            }
        }
        subStep.getDataTable().ifPresent(dataTable -> dataTable.getRows().forEach(row ->
                row.getCells().forEach(cell -> addReferencedValueNumbers(cell.getValue(), valueNumbers))));
        subStep.getDocString().ifPresent(docString -> addReferencedValueNumbers(docString.getContent(), valueNumbers));
        return valueNumbers;
    }

    private static void addReferencedValueNumbers(String text, Set<Integer> valueNumbers) {
        Matcher reference = parentValueReferencePattern.matcher(text);
        while (reference.find()) {
            valueNumbers.add(Integer.valueOf(reference.group("number")));
        }
    }

    private void collectCompositeSteps(List<Step> steps) {
        List<ResolvedStepKeyword> resolvedStepKeywords = new ArrayList<>();
        // Without composite steps, a step with the * keyword is a regular step like any other
        List<Object> items = options.isEnableCompositeSteps()
                ? ScenarioProcessor.detectCompositeStepGroups(steps)
                : new ArrayList<>(steps);
        for (Object item : items) {
            if (item instanceof CompositeStepGroup group) {
                Step parentStep = group.getParentStep();
                ResolvedStepKeyword parentKeyword = resolveKeyword(parentStep, resolvedStepKeywords);
                if (parentKeyword == null) {
                    return;
                }
                List<String> literals = new ArrayList<>();
                String parentMethodName = stepMethodName(parentStep.getKeyword(), parentStep.getText(),
                        examplesColumnNames(parentStep), false, parentKeyword, literals);
                parentMethodNameByParentStep.put(parentStep, parentMethodName);
                valueCountByCompositeMethod.putIfAbsent(parentMethodName, literals.size());
                addLiterals(parentMethodName, literals);
                linkExamplesColumns(parentStep, parentMethodName, literals);
                placeExamplesColumnsInText(parentStep);
                collectColumnCells(parentStep, parentMethodName);

                for (Step subStep : group.getSubSteps()) {
                    parentMethodNameBySubStep.put(subStep, parentMethodName);
                    ResolvedStepKeyword subStepKeyword = resolveKeyword(subStep, resolvedStepKeywords);
                    if (subStepKeyword == null) {
                        return;
                    }
                    collectSubStep(subStep, subStepKeyword, parentStep, parentMethodName, literals.size());
                    placeExamplesColumnsInText(subStep);
                }
            } else if (item instanceof Step step) {
                ResolvedStepKeyword stepKeyword = resolveKeyword(step, resolvedStepKeywords);
                if (stepKeyword == null) {
                    return;
                }
                // A regular step may be a use of a composite step without sub-steps, whose values widen with the
                // composite step's so that both overloads take the same types, or a use of a sub-step's step method
                List<String> literals = new ArrayList<>();
                String methodName = stepMethodName(step.getKeyword(), step.getText(), examplesColumnNames(step), false,
                        stepKeyword, literals);
                valueCountByStepMethod.putIfAbsent(methodName, literals.size());
                addLiterals(methodName, literals);
                linkExamplesColumns(step, methodName, literals);
                placeExamplesColumnsInText(step);
                addDataTableUse(methodName, literals.size(), step.getText(), step.getDataTable().orElse(null));
            }
        }
    }

    /**
     * Records a use of a step method with the given data table, when it has one, for whether the step method takes
     * one record or a List.
     */
    private void addDataTableUse(String methodName, int valueCount, String stepText, DataTable dataTable) {
        if (dataTable == null || dataTable.getRows().isEmpty()) {
            return;
        }
        List<TableRow> rows = dataTable.getRows();
        dataTableUsesByStepMethod.computeIfAbsent(singleRecordKey(methodName, valueCount), key -> new ArrayList<>())
                .add(new DataTableUse(methodName, stepText.trim(), rows.get(0).getLocation().getLine(),
                        rows.size() - 1));
    }

    /**
     * Returns a line for the build log for each step method taking its data table as a List because some of its uses
     * hold one record and others don't, naming the first use that doesn't hold one; a step method in the base class is
     * left out, as it decides for itself. To be called after the step types are resolved.
     *
     * @return the lines for the build log, in the order the steps first appear in the spec
     */
    public List<String> singleRecordFallbacks() {
        List<String> fallbacks = new ArrayList<>();
        for (List<DataTableUse> uses : dataTableUsesByStepMethod.values()) {
            if (baseClassMethodSignatures.containsKey(uses.get(0).methodName())
                    || uses.stream().noneMatch(use -> use.recordCount() == 1)) {
                continue;
            }
            uses.stream()
                    .filter(use -> use.recordCount() != 1)
                    .findFirst()
                    .ifPresent(use -> fallbacks.add("Step '" + use.stepText() + "' takes a List: its data table at line "
                            + use.line() + " has " + (use.recordCount() == 0 ? "no" : use.recordCount()) + " records"));
        }
        return fallbacks;
    }

    /**
     * Records the literals of a use of a step method, or of a composite step method, for the types of its values;
     * scenario outline placeholders are left out, as their Examples type them.
     */
    private void addLiterals(String methodName, List<String> literals) {
        for (int i = 0; i < literals.size(); i++) {
            if (!isPlaceholder(literals.get(i))) {
                linkedValues.addLiteral(stepMethodValue(methodName, literals.size(), i), literals.get(i));
            }
        }
    }

    /**
     * Links the values of a step that are Examples placeholders, like "<id>", to their columns, typed by the column's
     * values.
     */
    private void linkExamplesColumns(Step step, String methodName, List<String> literals) {
        ExamplesColumns examplesColumns = examplesColumnsByStep.get(step);
        if (examplesColumns == null) {
            return;
        }
        for (int i = 0; i < literals.size(); i++) {
            String literal = literals.get(i);
            String column = isPlaceholder(literal) ? literal.substring(1, literal.length() - 1) : null;
            List<String> cells = column != null ? examplesColumns.cellsByColumn().get(column) : null;
            if (cells == null) {
                continue;
            }
            String columnValue = examplesColumnValue(examplesColumns, column);
            linkedValues.link(stepMethodValue(methodName, literals.size(), i), columnValue);
            columnValueByExamplesColumnTypeKey.put(examplesColumnTypeKey(step, column), columnValue);
        }
    }

    /**
     * Returns the name under which an Examples column is linked to other values, recording the column's values as its
     * literals the first time.
     */
    private String examplesColumnValue(ExamplesColumns examplesColumns, String column) {
        String columnValue = examplesColumnValue(examplesColumns.outlineNumber(), column);
        if (!cellsByExamplesColumnValue.containsKey(columnValue)) {
            // An empty cell is null, so it doesn't type its column
            List<String> nonEmptyCells = examplesColumns.cellsByColumn().get(column).stream()
                    .filter(cell -> !cell.isEmpty())
                    .toList();
            cellsByExamplesColumnValue.put(columnValue, nonEmptyCells);
            nonEmptyCells.forEach(cell -> linkedValues.addLiteral(columnValue, cell));
        }
        return columnValue;
    }

    /**
     * Places the Examples columns a step holds inside a longer text in that text: a placeholder with other text around
     * it in a quoted value or a data table cell, like "44=<price>", or a placeholder in a DocString.
     */
    private void placeExamplesColumnsInText(Step step) {
        ExamplesColumns examplesColumns = examplesColumnsByStep.get(step);
        if (examplesColumns == null) {
            return;
        }
        List<String> values = new ArrayList<>();
        Matcher quotedValue = quotedValuePattern.matcher(step.getText());
        while (quotedValue.find()) {
            values.add(quotedValue.group("value"));
        }
        step.getDataTable().ifPresent(dataTable -> dataTable.getRows().forEach(row ->
                row.getCells().forEach(cell -> values.add(cell.getValue()))));
        String docString = step.getDocString().map(DocString::getContent).orElse(null);
        for (String column : examplesColumns.cellsByColumn().keySet()) {
            String placeholder = "<" + column + ">";
            boolean placedInText = docString != null && docString.contains(placeholder)
                    || values.stream().anyMatch(value -> value.contains(placeholder) && !value.equals(placeholder));
            if (placedInText) {
                String columnValue = examplesColumnValue(examplesColumns, column);
                linkedValues.placeInText(columnValue);
                columnValueByExamplesColumnTypeKey.put(examplesColumnTypeKey(step, column), columnValue);
            }
        }
    }

    /**
     * Returns the Examples columns of the Scenario Outline a step is in, or null for a step of another scenario.
     */
    private Collection<String> examplesColumnNames(Step step) {
        ExamplesColumns examplesColumns = examplesColumnsByStep.get(step);
        return examplesColumns != null ? examplesColumns.cellsByColumn().keySet() : null;
    }

    private static boolean isPlaceholder(String literal) {
        return literal.startsWith("<") && literal.endsWith(">");
    }

    /**
     * Resolves a step's keyword, or returns null when it can't be resolved; such a step is reported when its scenario
     * is generated.
     */
    private static ResolvedStepKeyword resolveKeyword(Step step, List<ResolvedStepKeyword> resolvedStepKeywords) {
        try {
            ResolvedStepKeyword resolvedStepKeyword = StepKeywordUtils.resolve(step, resolvedStepKeywords);
            resolvedStepKeywords.add(resolvedStepKeyword);
            return resolvedStepKeyword;
        } catch (ProcessingException e) {
            return null;
        }
    }

    /**
     * Records the columns of a parent step's data table, and its cells by column.
     */
    private void collectColumnCells(Step parentStep, String parentMethodName) {
        if (parentStep.getDataTable().isEmpty()) {
            return;
        }
        List<TableRow> rows = parentStep.getDataTable().get().getRows();
        List<String> columns = rows.get(0).getCells().stream().map(cell -> cell.getValue().trim()).toList();
        columnsByMethod.putIfAbsent(parentMethodName, columns);
        Map<String, List<String>> columnCells = columnCellsByMethod.computeIfAbsent(parentMethodName, name -> new HashMap<>());
        for (TableRow row : rows.subList(1, rows.size())) {
            for (int i = 0; i < columns.size() && i < row.getCells().size(); i++) {
                String cell = row.getCells().get(i).getValue().trim();
                columnCells.computeIfAbsent(columns.get(i), column -> new ArrayList<>()).add(cell);
                // An empty cell is null, so it doesn't type its column
                if (!cell.isEmpty() && !isPlaceholder(cell)) {
                    linkedValues.addLiteral(columnValue(parentMethodName, columns.get(i)), cell);
                }
            }
        }
        // Only with the LIST_OF_OBJECT_PARAMS data table type do the cells have types of their own
        if (!LIST_OF_OBJECT_PARAMS.name().equals(options.getDataTableParameterType())) {
            for (String column : columns) {
                linkedValues.fix(columnValue(parentMethodName, column), String.class);
            }
        }
    }

    /**
     * Records what a sub-step tells of the types of the values and data table cells it receives from its parent step:
     * - the step method in the base class of a sub-step fixes their types
     * - the generated step method of a sub-step is linked to them, and is typed by the sub-step's own literals
     */
    private void collectSubStep(Step subStep, ResolvedStepKeyword subStepKeyword, Step parentStep,
                                String parentMethodName, int parentValueCount) {
        // A sub-step taking "<$dataTable>" has the step method of the same step written with a data table of its own,
        // and one taking the parent step's "<$docString>" that of the same step written with a DocString of its own
        String textWithoutDataTable = textWithoutDataTableReference(subStep);
        String textWithoutDocString = parentStep.getDocString().isPresent()
                ? textWithoutDocStringReference(subStep)
                : null;
        String text = textWithoutDataTable != null ? textWithoutDataTable
                : textWithoutDocString != null ? textWithoutDocString
                : subStep.getText();
        boolean takesDataTable = textWithoutDataTable != null || textWithoutDocString != null
                || subStep.getDataTable().isPresent() || subStep.getDocString().isPresent();

        List<String> values = new ArrayList<>();
        String methodName = stepMethodName(subStep.getKeyword(), text, examplesColumnNames(subStep), true,
                subStepKeyword, values);
        int parameterCount = values.size() + (takesDataTable ? 1 : 0);

        ElementMethodUtils.MethodSignature baseMethod = baseClassMethodSignatures.getOrDefault(methodName, List.of())
                .stream()
                .filter(signature -> signature.getParameterCount() == parameterCount)
                .findFirst()
                .orElse(null);
        if (textWithoutDataTable != null) {
            collectDataTableRowType(parentMethodName, subStep.getKeyword() + textWithoutDataTable, baseMethod,
                    methodName, subStep.getLocation().getLine());
            // A sub-step taking "<$dataTable>" holds as many records as its parent step's data table
            addDataTableUse(methodName, values.size(), textWithoutDataTable, parentStep.getDataTable().orElse(null));
        } else {
            addDataTableUse(methodName, values.size(), subStep.getText(), subStep.getDataTable().orElse(null));
        }
        if (baseMethod == null) {
            valueCountByGeneratedSubStepMethod.putIfAbsent(methodName, values.size());
        }

        for (int valueNumber : parentValuesPlacedInText(subStep)) {
            if (valueNumber <= parentValueCount) {
                linkedValues.placeInText(stepMethodValue(parentMethodName, parentValueCount, valueNumber - 1));
            }
        }

        List<String> columns = columnsByMethod.getOrDefault(parentMethodName, List.of());
        for (int i = 0; i < values.size(); i++) {
            String value = values.get(i);
            // The parent step value or column the sub-step's value refers to, as a reference alone
            String referredValue = null;
            String referredColumn = null;
            Matcher reference = wholeReferencePattern.matcher(value);
            if (reference.matches()) {
                String name = reference.group("name");
                Integer valueNumber = parentValueNumber(value);
                if (valueNumber != null && valueNumber <= parentValueCount) {
                    // A name that is both a value and a column is reported as ambiguous when the sub-step is generated
                    if (!columns.contains(name)) {
                        referredValue = stepMethodValue(parentMethodName, parentValueCount, valueNumber - 1);
                    }
                } else if (columns.contains(name)) {
                    referredColumn = name;
                    referredValue = columnValue(parentMethodName, name);
                }
            }

            if (baseMethod != null) {
                Class<?> type = classOf(baseMethod.getParameterType(i));
                if (referredColumn != null) {
                    fixColumnType(parentMethodName, referredColumn,
                            new FixedType(type, methodName, subStep.getLocation().getLine()));
                } else if (referredValue != null) {
                    linkedValues.fix(referredValue, type);
                }
            } else if (referredValue != null) {
                linkedValues.link(stepMethodValue(methodName, values.size(), i), referredValue);
            } else if (!isPlaceholder(value) || value.contains("<$")) {
                // References inside a value's text make it text, like "CUST-<$p1>"
                linkedValues.addLiteral(stepMethodValue(methodName, values.size(), i), value);
            }
        }
    }

    /**
     * Records the row type of the parent step's data table for a sub-step taking it as "<$dataTable>": the first such
     * sub-step names the row type, and a custom row type its step method in the base class takes wins over a generated
     * one.
     */
    private void collectDataTableRowType(String parentMethodName, String recordStepText,
                                         ElementMethodUtils.MethodSignature baseMethod, String methodName, long line) {
        TypeElement baseRowType = null;
        if (baseMethod != null) {
            TypeMirror dataTableType = baseMethod.getParameterType(baseMethod.getParameterCount() - 1);
            if (ElementMethodUtils.isListOfCustomObjectType(dataTableType, processingEnv)) {
                baseRowType = ElementMethodUtils.extractListTypeArgument(dataTableType);
            } else if (LIST_OF_OBJECT_PARAMS.name().equals(options.getDataTableParameterType())) {
                // A step method taking one record takes the row type itself
                baseRowType = ElementMethodUtils.customObjectTypeOf(dataTableType);
            }
        }
        DataTableRowType rowTypeBefore = dataTableRowTypesByMethod.get(parentMethodName);
        if (rowTypeBefore == null) {
            dataTableRowTypesByMethod.put(parentMethodName, baseRowType != null
                    ? new DataTableRowType(recordStepText, baseRowType, methodName, line)
                    : new DataTableRowType(recordStepText, null, null, 0));
        } else if (rowTypeBefore.baseRowType() == null && baseRowType != null) {
            dataTableRowTypesByMethod.put(parentMethodName,
                    new DataTableRowType(rowTypeBefore.recordStepText(), baseRowType, methodName, line));
        }
    }

    /**
     * Records the type a sub-step fixes for a data table column of its parent step; with the LIST_OF_OBJECT_PARAMS data
     * table type, a different type than one fixed before is a generator error.
     */
    private void fixColumnType(String parentMethodName, String column, FixedType fixedType) {
        Map<String, FixedType> fixedColumnTypes =
                fixedColumnTypesByMethod.computeIfAbsent(parentMethodName, name -> new HashMap<>());
        FixedType fixedBefore = fixedColumnTypes.putIfAbsent(column, fixedType);
        linkedValues.fix(columnValue(parentMethodName, column), fixedType.type());
        if (fixedBefore != null && fixedBefore.type() != fixedType.type()
                && LIST_OF_OBJECT_PARAMS.name().equals(options.getDataTableParameterType())) {
            throw new ProcessingException("<$" + column + "> of the composite step " + parentMethodName
                    + " needs two different types: " + typeName(fixedBefore) + " and " + typeName(fixedType));
        }
    }

    private static String typeName(FixedType fixedType) {
        String type = fixedType.type() != null ? fixedType.type().getSimpleName() : "an unsupported type";
        return type + " (" + fixedType.methodName() + ", line - " + fixedType.line() + ")";
    }

    /**
     * Returns the name of a step's method, collecting the step's values: its quoted values, the given Examples columns'
     * placeholders outside double quotes and, for a sub-step, its references to its parent step outside double quotes,
     * in the order they are written.
     */
    private String stepMethodName(String keyword, String text, Collection<String> examplesColumns,
                                  boolean parentStepReferences, ResolvedStepKeyword resolvedStepKeyword,
                                  List<String> values) {
        String stepFirstLine = (keyword + " " + text).trim().split("\\n")[0].trim();
        String pattern = StepValues.extract(stepFirstLine, examplesColumns, parentStepReferences, values);
        return MethodNamingUtils.getStepMethodName(pattern, keyword, resolvedStepKeyword,
                options.isUseStepKeywordInStepMethodName());
    }

    /**
     * Returns the class of a step method parameter type that a composite step value can take, or null for other types.
     *
     * @param type the parameter type of a step method
     * @return the class for the type, boxed for primitive types, or null
     */
    static Class<?> classOf(TypeMirror type) {
        return switch (type.getKind()) {
            case INT -> Integer.class;
            case LONG -> Long.class;
            case DOUBLE -> Double.class;
            case FLOAT -> Float.class;
            case BOOLEAN -> Boolean.class;
            case CHAR -> Character.class;
            case BYTE -> Byte.class;
            case SHORT -> Short.class;
            default -> switch (type.toString()) {
                case "java.lang.String" -> String.class;
                case "java.lang.Integer" -> Integer.class;
                case "java.lang.Long" -> Long.class;
                case "java.lang.Double" -> Double.class;
                case "java.lang.Float" -> Float.class;
                case "java.lang.Boolean" -> Boolean.class;
                case "java.lang.Character" -> Character.class;
                case "java.lang.Byte" -> Byte.class;
                case "java.lang.Short" -> Short.class;
                case "java.math.BigDecimal" -> BigDecimal.class;
                case "java.math.BigInteger" -> BigInteger.class;
                default -> null;
            };
        };
    }
}
