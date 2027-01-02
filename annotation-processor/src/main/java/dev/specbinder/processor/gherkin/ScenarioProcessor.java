package dev.specbinder.processor.gherkin;

import com.palantir.javapoet.*;
import dev.specbinder.annotations.output.ScenarioHash;
import dev.specbinder.processor.config.GeneratorOptions;
import dev.specbinder.processor.exception.ProcessingException;
import dev.specbinder.processor.gherkin.hash.CanonicalStep;
import dev.specbinder.processor.gherkin.hash.ScenarioHasher;
import dev.specbinder.processor.gherkin.utils.CanonicalStepBuilder;
import dev.specbinder.processor.gherkin.utils.DataTableCollector;
import dev.specbinder.processor.gherkin.utils.EnumImportCollector;
import dev.specbinder.processor.gherkin.utils.RecordMetadata;
import dev.specbinder.processor.support.BaseTypeSupport;
import dev.specbinder.processor.support.LoggingSupport;
import dev.specbinder.processor.support.OptionsSupport;
import dev.specbinder.processor.utils.*;
import dev.specbinder.processor.utils.StepKeywordUtils.ResolvedStepKeyword;
import io.cucumber.messages.types.*;
import io.cucumber.messages.types.Tag;
import org.apache.commons.lang3.StringUtils;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import javax.annotation.processing.ProcessingEnvironment;
import javax.lang.model.element.Modifier;
import javax.lang.model.element.TypeElement;
import javax.lang.model.type.TypeMirror;
import java.math.BigDecimal;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

class ScenarioProcessor implements LoggingSupport, OptionsSupport, BaseTypeSupport {

    private final ProcessingEnvironment processingEnv;
    private final GeneratorOptions options;
    private final TypeElement baseType;
    private final Set<String> baseClassMethodNames;
    private final DataTableCollector dataTableCollector;
    private final EnumImportCollector enumImportCollector;
    private final List<Step> backgroundSteps;

    public ScenarioProcessor(ProcessingEnvironment processingEnv, GeneratorOptions options, TypeElement baseType,
                             DataTableCollector dataTableCollector, EnumImportCollector enumImportCollector) {
        this(processingEnv, options, baseType, dataTableCollector, enumImportCollector, List.of());
    }

    public ScenarioProcessor(ProcessingEnvironment processingEnv, GeneratorOptions options, TypeElement baseType,
                             DataTableCollector dataTableCollector, EnumImportCollector enumImportCollector,
                             List<Step> backgroundSteps) {
        this.processingEnv = processingEnv;
        this.options = options;
        this.baseType = baseType;
        this.dataTableCollector = dataTableCollector;
        this.enumImportCollector = enumImportCollector;
        this.backgroundSteps = backgroundSteps == null ? List.of() : backgroundSteps;

        baseClassMethodNames = ElementMethodUtils.getAllInheritedMethodNames(processingEnv, baseType);
    }

    public ProcessingEnvironment getProcessingEnv() {
        return processingEnv;
    }

    public GeneratorOptions getOptions() {
        return options;
    }

    public TypeElement getBaseType() {
        return baseType;
    }

    MethodSpec.Builder processScenario(int scenarioNumber, Scenario scenario, TypeSpec.Builder classBuilder) {
        return processScenario("", scenarioNumber, scenario, classBuilder, Map.of());
    }

    MethodSpec.Builder processScenario(String methodNamePrefix, int scenarioNumber, Scenario scenario, TypeSpec.Builder classBuilder,
                                       Map<String, List<Class<?>>> preComputedStepTypes) {

        List<Step> scenarioSteps = scenario.getSteps();
        List<MethodSpec> scenarioStepsMethodSpecs = new ArrayList<>(scenarioSteps.size());
        List<ResolvedStepKeyword> resolvedStepKeywords = new ArrayList<>(scenarioSteps.size());
        List<ParameterSpec> allResolvedExtras = new ArrayList<>();

        String scenarioMethodName = methodNamePrefix + "scenario_" + scenarioNumber;
        MethodSpec.Builder scenarioMethodBuilder = MethodSpec
                .methodBuilder(scenarioMethodName)
                //                .addParameter(TestInfo.class, "testInfo")
                .addModifiers(Modifier.PUBLIC);

        List<Examples> examples = scenario.getExamples();
        List<String> scenarioParameterNames;
        List<String> testMethodParameterNames;
        List<Class<?>> scenarioParameterTypes;
        Map<Integer, TypeMirror> enumParameterTypes;

        if (examples != null && !examples.isEmpty()) {

            scenarioParameterNames = addJUnitAnnotationsForParameterizedTest(scenarioMethodBuilder, scenario);
            testMethodParameterNames = new ArrayList<>(scenarioParameterNames.size());

            // Extract parameter class field types from data tables (if any)
            Map<String, TypeMirror> allParameterClassFieldTypes = extractParameterClassFieldTypes(scenarioSteps);

            // Filter to only include field types for columns actually used as placeholders in data tables
            Map<String, TypeMirror> parameterClassFieldTypes = allParameterClassFieldTypes;
            if (allParameterClassFieldTypes != null && !allParameterClassFieldTypes.isEmpty()) {
                Set<String> columnsUsedAsPlaceholders = findColumnsUsedAsPlaceholders(scenarioSteps);
                if (!columnsUsedAsPlaceholders.isEmpty()) {
                    parameterClassFieldTypes = new HashMap<>();
                    for (Map.Entry<String, TypeMirror> entry : allParameterClassFieldTypes.entrySet()) {
                        if (columnsUsedAsPlaceholders.contains(entry.getKey())) {
                            parameterClassFieldTypes.put(entry.getKey(), entry.getValue());
                        }
                    }
                }
            }

            // Infer types for each column in the Examples tables
            ParameterConversionUtils.InferredColumnTypes inferredTypes = ParameterConversionUtils.inferColumnTypes(examples,
                    baseType, processingEnv, parameterClassFieldTypes, getOptions().isAlwaysUseBigDecimal());
            enumParameterTypes = inferredTypes.enumTypes;

            // Convert map to list for easier access in processStep
            scenarioParameterTypes = new ArrayList<>(scenarioParameterNames.size());

            for (int i = 0; i < scenarioParameterNames.size(); i++) {
                String scenarioParameterName = scenarioParameterNames.get(i);
                // A column name giving no Java name, like "%", gives a parameter with no name, which the steps
                // using the column pass on as it is: the class doesn't compile
                String methodParameterName = ParameterNamingUtils.toDeclaredName(scenarioParameterName);
                testMethodParameterNames.add(methodParameterName);

                // Use inferred type instead of hardcoded String.class
                TypeName parameterType = inferredTypes.typeNames.getOrDefault(i, TypeName.get(String.class));

                // A column filling a composite step's value is typed with it
                Class<?> compositeValueColumnType =
                        compositeValueColumnType(scenarioSteps, scenarioParameterName, preComputedStepTypes);
                if (compositeValueColumnType != null && !inferredTypes.enumTypes.containsKey(i)) {
                    parameterType = ClassName.get(compositeValueColumnType);
                }

                // A column filling a field of a generated object type is passed in the field's type, which is typed
                // with the column's values, so each of them converts to it
                Class<?> generatedFieldColumnType = compositeValueColumnType == null
                        ? generatedFieldColumnType(scenarioSteps, scenarioParameterName)
                        : null;
                if (generatedFieldColumnType != null && !inferredTypes.enumTypes.containsKey(i)) {
                    parameterType = ClassName.get(generatedFieldColumnType);
                }

                // When useQualifiedEnumConstants is true, customize the parameter type for enums
                if (getOptions().isUseQualifiedEnumConstants() && inferredTypes.enumTypes.containsKey(i)) {
                    TypeMirror enumType = inferredTypes.enumTypes.get(i);
                    String enumSimpleName = ParameterConversionUtils.getEnumSimpleName(enumType);

                    if (isEnumExternal(enumType)) {
                        // For external enums: register in EnumImportCollector and use simple name
                        // The import will be added via addEnumTypeImportsToSource() to avoid duplicates
                        String enumQualifiedName = ParameterConversionUtils.getEnumQualifiedName(enumType);
                        if (enumImportCollector != null) {
                            enumImportCollector.registerEnumType(enumQualifiedName);
                        }
                        parameterType = com.palantir.javapoet.ClassName.bestGuess(enumSimpleName);
                    } else {
                        // For internal enums: use simple name without package qualification
                        // JavaPoet will not add an import for this
                        parameterType = com.palantir.javapoet.ClassName.bestGuess(enumSimpleName);
                    }
                }

                ParameterConversionUtils.EnumFactoryConversion factoryConversion =
                        inferredTypes.enumFactoryConversions.get(i);
                if (factoryConversion != null) {
                    // JUnit converts text to an enum only by the constant's exact name: the test takes the column
                    // as text and converts it with the enum's factory method, under the column's own name, which
                    // the steps use
                    String textParameterName =
                            ParameterNamingUtils.toMethodParameterName(scenarioParameterName + " text");
                    scenarioMethodBuilder.addParameter(String.class, textParameterName);
                    if (factoryConversion.hasEmptyValues()) {
                        scenarioMethodBuilder.addStatement("$T $N = $N == null ? null : $T.$N($N)", parameterType,
                                methodParameterName, textParameterName, parameterType,
                                factoryConversion.factoryMethodName(), textParameterName);
                    } else {
                        scenarioMethodBuilder.addStatement("$T $N = $T.$N($N)", parameterType, methodParameterName,
                                parameterType, factoryConversion.factoryMethodName(), textParameterName);
                    }
                } else {
                    scenarioMethodBuilder.addParameter(parameterType, methodParameterName);
                }

                // For scenarioParameterTypes, use String.class as a placeholder for enums
                // The actual enum type checking will happen via hasCompatibleBaseMethod() using TypeMirror
                if (inferredTypes.enumTypes.containsKey(i)) {
                    // Use String.class as a placeholder - the actual type checking will use TypeMirror
                    scenarioParameterTypes.add(String.class);
                } else {
                    // For primitives, extract the Class from TypeName
                    Class<?> parameterClass = typeNameToClass(parameterType);
                    scenarioParameterTypes.add(parameterClass);
                }
            }
        } else {
            scenarioParameterNames = null;
            testMethodParameterNames = null;
            scenarioParameterTypes = null;
            enumParameterTypes = null;

            addJUnitAnnotationsForSingleTest(scenarioMethodBuilder, scenario);
        }

        addOrderAnnotation(scenarioMethodBuilder, scenarioNumber);

        addScenarioHashAnnotationIfEnabled(scenarioMethodBuilder, scenarioSteps);

        List<Tag> tags = scenario.getTags();

        // Collect tags from Examples sections and combine with Scenario Outline tags
        List<Examples> examplesForTags = scenario.getExamples();
        if (examplesForTags != null && !examplesForTags.isEmpty()) {
            List<Tag> allTags = new ArrayList<>();
            if (tags != null) {
                allTags.addAll(tags);
            }
            // Collect tags from all Examples sections, deduplicating by tag name
            Set<String> seenTagNames = new LinkedHashSet<>();
            for (Tag t : allTags) {
                String name = t.getName().trim();
                seenTagNames.add(name.startsWith("@") ? name.substring(1) : name);
            }
            for (Examples ex : examplesForTags) {
                List<Tag> exTags = ex.getTags();
                if (exTags != null) {
                    for (Tag t : exTags) {
                        String name = t.getName().trim();
                        String normalizedName = name.startsWith("@") ? name.substring(1) : name;
                        if (seenTagNames.add(normalizedName)) {
                            allTags.add(t);
                        }
                    }
                }
            }
            tags = allTags;
        }

        if (tags != null && !tags.isEmpty()) {
            AnnotationSpec jUnitTagsAnnotation = TagUtils.toJUnitTagsAnnotation(tags);
            scenarioMethodBuilder.addAnnotation(jUnitTagsAnnotation);
        }

        // Add tag for empty scenarios before @DisplayName
        if (scenarioSteps.isEmpty()) {
            String tagForEmptyScenarios = options.getTagForEmptyScenarios();
            if (StringUtils.isNotBlank(tagForEmptyScenarios)) {
                AnnotationSpec jUnitTagsAnnotation = TagUtils.toJUnitTagsAnnotation(tagForEmptyScenarios);
                scenarioMethodBuilder.addAnnotation(jUnitTagsAnnotation);
            }
        }

        addDisplayNameAnnotation(scenarioMethodBuilder, scenario);

        DescriptionEmitter.emit(scenarioMethodBuilder, scenario.getDescription(), options);

        if (scenarioSteps.isEmpty()) {

            if ("ABORT".equals(options.getEmptyScenarioBehavior())) {
                scenarioMethodBuilder.addStatement("$T.assumeTrue(false, \"Scenario has no steps\")", Assumptions.class);
            } else if ("COMPILATION_ERROR".equals(options.getEmptyScenarioBehavior())) {
                scenarioMethodBuilder.addCode("Scenario has no steps\n");
            } else {
                // Default to FAIL behavior
                scenarioMethodBuilder.addStatement("$T.fail(\"Scenario has no steps\")", Assertions.class);
            }

        } else {

            // Detect composite step patterns if enabled
            if (options.isEnableCompositeSteps()) {
                List<Object> stepGroups = detectCompositeStepGroups(scenarioSteps);

                for (Object item : stepGroups) {
                    if (item instanceof CompositeStepGroup compositeGroup) {
                        // Process composite step
                        CompositeStepProcessor compositeProcessor = new CompositeStepProcessor(
                                processingEnv, options, dataTableCollector, enumImportCollector, baseType,
                                preComputedStepTypes);
                        compositeProcessor.processCompositeStep(
                                compositeGroup, scenarioMethodBuilder, scenarioStepsMethodSpecs,
                                resolvedStepKeywords,
                                classBuilder, baseClassMethodNames,
                                scenarioParameterNames, testMethodParameterNames, scenarioParameterTypes, enumParameterTypes
                        );
                    } else if (item instanceof Step regularStep) {
                        // Process regular step
                        StepProcessor stepProcessor = new StepProcessor(processingEnv, options, dataTableCollector, enumImportCollector, baseType, preComputedStepTypes);
                        MethodSpec stepMethodSpec = stepProcessor.processStep(
                                regularStep, scenarioMethodBuilder, scenarioStepsMethodSpecs,
                                resolvedStepKeywords,
                                scenarioParameterNames, testMethodParameterNames, scenarioParameterTypes, enumParameterTypes
                        );
                        scenarioStepsMethodSpecs.add(stepMethodSpec);
                        allResolvedExtras.addAll(stepProcessor.getResolvedExtras());

                        // A composite step method of the same name doesn't count: a use of the step without
                        // sub-steps gets a regular step method as an overload of it
                        String stepMethodName = stepMethodSpec.name();
                        MethodSpec existingMethodSpec = JavaPoetUtils.methodsOf(classBuilder).stream()
                                .filter(methodSpec -> methodSpec.name().equals(stepMethodName)
                                        && !CompositeStepProcessor.isCompositeStepMethod(methodSpec))
                                .findFirst()
                                .orElse(null);

                        if (existingMethodSpec == null) {
                            // Check if base class has a compatible method (not just by name, but by signature)
                            boolean baseClassHasCompatibleMethod = stepProcessor.hasCompatibleBaseMethod(regularStep, scenarioParameterNames, scenarioParameterTypes, enumParameterTypes);
                            // Also check if we need an overloaded method (inherited type incompatible)
                            boolean needsOverloadedMethod = stepNeedsOverloadedMethod(regularStep);
                            if (baseClassHasCompatibleMethod && !needsOverloadedMethod) {
                                logDebug("Skipping generation of method '" + stepMethodName + "', as base class already contains it");
                            } else {
                                classBuilder.addMethod(stepMethodSpec);
                            }
                        }
                    }
                }
            } else {
                // Original logic without composite steps
                for (Step scenarioStep : scenarioSteps) {

                    StepProcessor stepProcessor = new StepProcessor(processingEnv, options, dataTableCollector, enumImportCollector, baseType, preComputedStepTypes);
                    MethodSpec stepMethodSpec = stepProcessor.processStep(
                            scenarioStep, scenarioMethodBuilder, scenarioStepsMethodSpecs,
                            resolvedStepKeywords,
                            scenarioParameterNames, testMethodParameterNames, scenarioParameterTypes, enumParameterTypes
                    );
                    scenarioStepsMethodSpecs.add(stepMethodSpec);
                    allResolvedExtras.addAll(stepProcessor.getResolvedExtras());

                    String stepMethodName = stepMethodSpec.name();
                    MethodSpec existingMethodSpec = JavaPoetUtils.methodsOf(classBuilder).stream()
                            .filter(methodSpec -> methodSpec.name().equals(stepMethodName))
                            .findFirst()
                            .orElse(null);

                    if (existingMethodSpec == null) {
                        // Check if base class has a compatible method (not just by name, but by signature)
                        boolean baseClassHasCompatibleMethod = stepProcessor.hasCompatibleBaseMethod(scenarioStep, scenarioParameterNames, scenarioParameterTypes, enumParameterTypes);
                        // Also check if we need an overloaded method (inherited type incompatible)
                        boolean needsOverloadedMethod = stepNeedsOverloadedMethod(scenarioStep);
                        if (baseClassHasCompatibleMethod && !needsOverloadedMethod) {
                            logDebug("Skipping generation of method '" + stepMethodName + "', as base class already contains it");
                        } else {
                            classBuilder.addMethod(stepMethodSpec);
                        }
                    }
                }
            }

        }

        // Aggregate JUnit-resolved parameters across all steps, deduped by name,
        // and add them to the scenario method's parameter list. JavaPoet preserves
        // any @TempDir annotation carried by the ParameterSpec.
        Set<String> existingParamNames = new HashSet<>();
        for (ParameterSpec p : JavaPoetUtils.parametersOf(scenarioMethodBuilder)) {
            existingParamNames.add(p.name());
        }
        for (ParameterSpec extra : allResolvedExtras) {
            if (existingParamNames.add(extra.name())) {
                scenarioMethodBuilder.addParameter(extra);
            }
        }

        return scenarioMethodBuilder;
    }

    private void addDisplayNameAnnotation(MethodSpec.Builder scenarioMethodBuilder, Scenario scenario) {

        String scenarioKeyword = scenario.getKeyword().trim();
        String scenarioName = scenario.getName();
        if (scenarioName != null) {
            scenarioName = scenarioName.replaceAll("\"", "\\\\\"");
            if (!scenarioName.isEmpty()) {
                scenarioName = " " + scenarioName;
            }
        }
        String displayNameValue = scenarioKeyword + ":" + scenarioName;
        AnnotationSpec displayNameAnnotation = AnnotationSpec
                .builder(DisplayName.class)
                .addMember("value", "\"" + JavaDocUtils.escapeForJavaPoet(displayNameValue) + "\"")
                .build();
        scenarioMethodBuilder.addAnnotation(displayNameAnnotation);
    }

    private void addOrderAnnotation(MethodSpec.Builder scenarioMethodBuilder, int scenarioNumber) {

        AnnotationSpec orderAnnotation = AnnotationSpec
                .builder(Order.class)
                .addMember("value", "" + scenarioNumber)
                .build();
        scenarioMethodBuilder.addAnnotation(orderAnnotation);
    }

    private void addScenarioHashAnnotationIfEnabled(MethodSpec.Builder scenarioMethodBuilder, List<Step> scenarioSteps) {
        if (!options.isEmitScenarioHash()) {
            return;
        }
        List<CanonicalStep> canonicalSteps = new ArrayList<>(backgroundSteps.size() + scenarioSteps.size());
        for (Step step : backgroundSteps) {
            canonicalSteps.add(CanonicalStepBuilder.canonicalize(step));
        }
        for (Step step : scenarioSteps) {
            canonicalSteps.add(CanonicalStepBuilder.canonicalize(step));
        }
        String hashValue = ScenarioHasher.hash(canonicalSteps);
        AnnotationSpec scenarioHashAnnotation = AnnotationSpec
                .builder(ScenarioHash.class)
                .addMember("value", "$S", hashValue)
                .build();
        scenarioMethodBuilder.addAnnotation(scenarioHashAnnotation);
    }

    private void addJUnitAnnotationsForSingleTest(MethodSpec.Builder scenarioMethodBuilder, Scenario scenario) {

        AnnotationSpec testAnnotation = AnnotationSpec
                .builder(Test.class)
                .build();
        scenarioMethodBuilder.addAnnotation(testAnnotation);
    }

    private List<String> addJUnitAnnotationsForParameterizedTest(
            MethodSpec.Builder scenarioMethodBuilder,
            Scenario scenario) {

        List<Examples> examples = scenario.getExamples();

        // Add @ParameterizedTest annotation once
        AnnotationSpec parameterizedTestAnnotation = AnnotationSpec
                .builder(ParameterizedTest.class)
                .addMember("name", "\"Example: [{arguments}]\"")
                .build();
        scenarioMethodBuilder.addAnnotation(parameterizedTestAnnotation);

        // Validate that all Examples sections have the same header columns in the same order
        List<String> headerCells = null;
        for (int exampleIndex = 0; exampleIndex < examples.size(); exampleIndex++) {
            Examples examplesTable = examples.get(exampleIndex);
            List<String> currentHeaderCells = examplesTable.getTableHeader().get().getCells().stream()
                    .map(TableCell::getValue)
                    .toList();

            if (headerCells == null) {
                headerCells = currentHeaderCells;
            } else {
                // Validate headers match exactly (same columns in same order)
                if (!headerCells.equals(currentHeaderCells)) {
                    // Provide detailed error message
                    String errorMsg = "ERROR: All Examples sections must have identical header columns in the same order. ";
                    
                    if (headerCells.size() != currentHeaderCells.size()) {
                        errorMsg += "Expected " + headerCells.size() + " columns " + headerCells + 
                                    ", but found " + currentHeaderCells.size() + " columns " + currentHeaderCells +
                                    " in Examples section " + (exampleIndex + 1) + ".";
                    } else {
                        errorMsg += "Expected columns " + headerCells + 
                                    ", but found " + currentHeaderCells +
                                    " in Examples section " + (exampleIndex + 1) + 
                                    " (columns are in different order or have different names).";
                    }
                    
                    throw new ProcessingException(errorMsg);
                }
            }
        }

        // Add a @CsvSource annotation for each Examples section
        for (Examples examplesTable : examples) {

            // Add a marker annotation for Examples name/description that will be
            // post-processed into a block comment by GeneratedFileResult.writeTo()
            String examplesName = examplesTable.getName();
            String examplesDescription = examplesTable.getDescription();
            if (StringUtils.isNotBlank(examplesName)) {
                StringBuilder commentContent = new StringBuilder();
                commentContent.append("Examples: ").append(examplesName);
                if (StringUtils.isNotBlank(examplesDescription)) {
                    for (String line : examplesDescription.split("\n")) {
                        String trimmedLine = line.trim();
                        if (!trimmedLine.isEmpty()) {
                            commentContent.append("__NL__  ").append(trimmedLine);
                        }
                    }
                }
                AnnotationSpec commentMarker = AnnotationSpec
                        .builder(SuppressWarnings.class)
                        .addMember("value", "$S", "__EXAMPLES_COMMENT__:" + commentContent)
                        .build();
                scenarioMethodBuilder.addAnnotation(commentMarker);
            }

            /**
             * convert Examples into data table so that we can format it easily with pipe characters, each value
             * written so that it arrives as a data table cell written alike passes: null is left blank, "" becomes ''
             * and "null" becomes 'null'
             */
            TableRow tableHeader = examplesTable.getTableHeader().get();
            List<TableRow> tableBody = examplesTable.getTableBody();
            List<TableRow> allRows = new ArrayList<>(tableBody.size() + 1);
            allRows.add(tableHeader);
            for (TableRow row : tableBody) {
                List<TableCell> csvSourceCells = row.getCells().stream()
                        .map(cell -> new TableCell(cell.getLocation(),
                                NullAndEmptyCells.csvSourceValueOf(cell.getValue())))
                        .toList();
                allRows.add(new TableRow(row.getLocation(), csvSourceCells, row.getId()));
            }

            Location examplesTableLocation = examplesTable.getLocation();
            DataTable examplesDataTable = new DataTable(examplesTableLocation, allRows);

            List<Integer> maxColumnLengths = TableUtils.workOutMaxColumnLength(examplesDataTable);

            StringBuilder textBlockSB = new StringBuilder();
            textBlockSB.append("\"\"\"\n");

            for (TableRow row : allRows) {

                List<TableCell> rowCells = row.getCells();
                List<String> cellValues = new ArrayList<>(rowCells.size());

                for (int i = 0; i < rowCells.size(); i++) {
                    TableCell cell = rowCells.get(i);
                    String value = cell.getValue();

                    // Pad all columns except the last one to avoid trailing spaces
                    if (i < rowCells.size() - 1) {
                        int maxColumnLength = maxColumnLengths.get(i);
                        String paddedValue = StringUtils.rightPad(value, maxColumnLength);
                        cellValues.add(paddedValue);
                    } else {
                        // Last column - don't pad to avoid trailing spaces
                        cellValues.add(value);
                    }
                }

                String rowLine = String.join(" | ", cellValues);
                // If the last cell is empty, remove the trailing space after the last separator
                if (!cellValues.isEmpty() && cellValues.get(cellValues.size() - 1).isEmpty()) {
                    rowLine = rowLine.substring(0, rowLine.length() - 1);
                }
                textBlockSB.append(rowLine);
                textBlockSB.append("\n");
            }

            textBlockSB.append("\"\"\"");

            String textBlock = JavaDocUtils.escapeForJavaPoet(textBlockSB.toString());

            AnnotationSpec csvSourceAnnotation = AnnotationSpec
                    .builder(CsvSource.class)
                    .addMember("useHeadersInDisplayName", "true")
                    .addMember("delimiter", "'|'")
                    .addMember("textBlock", textBlock)
                    .build();
            scenarioMethodBuilder.addAnnotation(csvSourceAnnotation);
        }

        return headerCells;
    }

    /**
     * Detects composite step patterns in a list of steps.
     * A composite step is a Given/When/Then/And/But step followed by one or more '*' steps.
     *
     * @param steps the list of steps to analyze
     * @return a list where each element is either a CompositeStepGroup or a single Step
     */
    static List<Object> detectCompositeStepGroups(List<Step> steps) {
        List<Object> result = new ArrayList<>();

        for (int i = 0; i < steps.size(); i++) {
            Step step = steps.get(i);
            String keyword = step.getKeyword().trim();

            // Check if this is a potential composite step parent (not *)
            if (!"*".equals(keyword)) {
                // Look ahead to see if there are * steps following
                List<Step> subSteps = new ArrayList<>();
                int j = i + 1;
                while (j < steps.size() && "*".equals(steps.get(j).getKeyword().trim())) {
                    subSteps.add(steps.get(j));
                    j++;
                }

                if (!subSteps.isEmpty()) {
                    // This is a composite step
                    CompositeStepGroup group = new CompositeStepGroup(step);
                    for (Step subStep : subSteps) {
                        group.addSubStep(subStep);
                    }
                    result.add(group);
                    i = j - 1;  // Skip the sub-steps we just processed
                } else {
                    // Regular step
                    result.add(step);
                }
            }
            // Note: * steps that aren't part of a composite group are skipped
            // (they would be orphaned * steps, which shouldn't happen in valid Gherkin)
        }

        return result;
    }

    /**
     * Checks if a step requires an overloaded method to be generated.
     * This happens when an inherited method exists but its List parameter type
     * doesn't have a constructor that can accept all data table columns.
     *
     * @param step the step to check
     * @return true if an overloaded method should be generated
     */
    private boolean stepNeedsOverloadedMethod(Step step) {
        if (dataTableCollector == null) {
            return false;
        }

        if (step.getDataTable().isEmpty()) {
            return false;
        }

        String stepText = step.getKeyword() + step.getText();
        String recordName = dataTableCollector.deriveRecordNameFromStepText(stepText);
        RecordMetadata recordMetadata = dataTableCollector.getRecordMetadataMap().get(recordName);

        return recordMetadata != null && recordMetadata.needsOverloadedMethod();
    }

    /**
     * Returns the type of an Examples column that fills a value of a composite step, typed with that value across the
     * uses of the composite step, or null for a column that fills no composite step's value.
     */
    private static Class<?> compositeValueColumnType(List<Step> steps, String column,
                                                     Map<String, List<Class<?>>> preComputedStepTypes) {
        if (preComputedStepTypes == null) {
            return null;
        }
        for (Step step : steps) {
            List<Class<?>> type = preComputedStepTypes.get(CompositeStepTypeResolver.examplesColumnTypeKey(step, column));
            if (type != null) {
                return type.get(0);
            }
        }
        return null;
    }

    /**
     * Returns the type of the field of a generated object type that an Examples column fills, as the whole of a data
     * table cell, or null for a column that fills no such field. A row type of the base class's own is left out: its
     * fields keep the types declared there.
     */
    private Class<?> generatedFieldColumnType(List<Step> steps, String column) {
        if (dataTableCollector == null) {
            return null;
        }
        String placeholder = "<" + column + ">";
        for (Step step : steps) {
            if (step.getDataTable().isEmpty()) {
                continue;
            }
            RecordMetadata recordMetadata = dataTableCollector.getRecordMetadataMap()
                    .get(dataTableCollector.deriveRecordNameFromStepText(step.getKeyword() + step.getText()));
            if (recordMetadata == null || recordMetadata.hasExistingType()) {
                continue;
            }
            List<TableRow> rows = step.getDataTable().get().getRows();
            List<TableCell> headers = rows.get(0).getCells();
            for (TableRow row : rows.subList(1, rows.size())) {
                List<TableCell> cells = row.getCells();
                for (int c = 0; c < cells.size() && c < headers.size(); c++) {
                    if (!cells.get(c).getValue().trim().equals(placeholder)) {
                        continue;
                    }
                    int fieldIndex = recordMetadata.indexOfColumn(headers.get(c).getValue().trim());
                    if (fieldIndex >= 0) {
                        return columnTypeClass(recordMetadata.getColumnTypes().get(fieldIndex));
                    }
                }
            }
        }
        return null;
    }

    /**
     * Returns the class of a generated object type's field type, as the data table collector names it.
     */
    private static Class<?> columnTypeClass(String columnType) {
        return switch (columnType) {
            case "Boolean" -> Boolean.class;
            case "Integer" -> Integer.class;
            case "Long" -> Long.class;
            case "Double" -> Double.class;
            case "BigDecimal" -> BigDecimal.class;
            case "Character" -> Character.class;
            default -> String.class;
        };
    }

    /**
     * Converts a TypeName to a Class<?> for primitive wrapper types.
     * Returns String.class for any non-primitive types.
     */
    private Class<?> typeNameToClass(TypeName typeName) {
        String typeNameStr = typeName.toString();
        return switch (typeNameStr) {
            case "java.lang.Boolean" -> Boolean.class;
            case "java.lang.Integer" -> Integer.class;
            case "java.lang.Long" -> Long.class;
            case "java.lang.Double" -> Double.class;
            case "java.math.BigDecimal" -> BigDecimal.class;
            case "java.lang.Character" -> Character.class;
            case "java.lang.String" -> String.class;
            default -> String.class; // Fallback for unknown types
        };
    }

    /**
     * Checks if an enum type is defined outside the base class hierarchy.
     * External enums require regular imports, while internal enums do not.
     */
    private boolean isEnumExternal(TypeMirror enumType) {
        if (baseType == null) {
            return true;
        }

        String enumQualifiedName = ParameterConversionUtils.getEnumQualifiedName(enumType);
        String baseQualifiedName = baseType.getQualifiedName().toString();

        // Check if enum is defined in the base class
        if (enumQualifiedName.startsWith(baseQualifiedName + ".")) {
            return false;
        }

        // Check superclass hierarchy
        TypeMirror superclass = baseType.getSuperclass();
        while (superclass != null && superclass.getKind() == javax.lang.model.type.TypeKind.DECLARED) {
            javax.lang.model.type.DeclaredType declaredSuperclass = (javax.lang.model.type.DeclaredType) superclass;
            TypeElement superclassElement = (TypeElement) declaredSuperclass.asElement();
            String superclassQualifiedName = superclassElement.getQualifiedName().toString();

            if (enumQualifiedName.startsWith(superclassQualifiedName + ".")) {
                return false;
            }

            superclass = superclassElement.getSuperclass();
        }

        return true;
    }

    /**
     * Extracts parameter class field types from data tables in the scenario steps.
     * Looks for the first step with a data table and finds its corresponding parameter class.
     *
     * @param scenarioSteps the list of steps in the scenario
     * @return a map of field name to TypeMirror, or null if no data table found
     */
    private Set<String> findColumnsUsedAsPlaceholders(List<Step> scenarioSteps) {
        Set<String> columnsUsedAsPlaceholders = new HashSet<>();

        if (scenarioSteps == null) {
            return columnsUsedAsPlaceholders;
        }

        // Pattern to match placeholders like <columnName>
        Pattern placeholderPattern = Pattern.compile("<([^>]+)>");

        for (Step step : scenarioSteps) {
            if (step.getDataTable().isEmpty()) {
                continue;
            }

            // Parse all cells in the data table
            DataTable dataTable = step.getDataTable().get();
            for (TableRow row : dataTable.getRows()) {
                for (TableCell cell : row.getCells()) {
                    String cellValue = cell.getValue();
                    Matcher matcher = placeholderPattern.matcher(cellValue);
                    while (matcher.find()) {
                        String columnName = matcher.group(1);
                        columnsUsedAsPlaceholders.add(columnName);
                    }
                }
            }
        }

        return columnsUsedAsPlaceholders;
    }

    private Map<String, TypeMirror> extractParameterClassFieldTypes(List<Step> scenarioSteps) {
        if (dataTableCollector == null || scenarioSteps == null) {
            return null;
        }

        // Find the first step with a data table
        for (Step step : scenarioSteps) {
            if (step.getDataTable().isEmpty()) {
                continue;
            }

            // Get the record name for this step
            String stepText = step.getKeyword() + step.getText();
            String recordName = dataTableCollector.deriveRecordNameFromStepText(stepText);

            // Get the record metadata
            RecordMetadata recordMetadata = dataTableCollector.getRecordMetadataMap().get(recordName);
            if (recordMetadata == null || !recordMetadata.hasExistingType()) {
                continue;
            }

            // Extract field types from the parameter class
            TypeElement parameterClass = recordMetadata.getExistingType();
            return ParameterConversionUtils.extractParameterClassFieldTypes(parameterClass, processingEnv);
        }

        return null;
    }

}
