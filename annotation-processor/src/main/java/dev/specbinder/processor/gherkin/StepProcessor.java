package dev.specbinder.processor.gherkin;

import com.palantir.javapoet.*;
import dev.specbinder.annotations.output.datatable.DeclaredColumns;
import dev.specbinder.processor.config.GeneratorOptions;
import dev.specbinder.processor.exception.ProcessingException;
import dev.specbinder.processor.gherkin.utils.*;
import dev.specbinder.processor.support.LoggingSupport;
import dev.specbinder.processor.support.OptionsSupport;
import dev.specbinder.processor.utils.*;
import dev.specbinder.processor.utils.StepKeywordUtils.ResolvedStepKeyword;
import dev.specbinder.specreader.VerticalTables;
import io.cucumber.datatable.DataTable;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import io.cucumber.messages.types.DocString;
import io.cucumber.messages.types.Step;
import io.cucumber.messages.types.TableCell;
import io.cucumber.messages.types.TableRow;
import org.apache.commons.lang3.StringUtils;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Assumptions;

import javax.annotation.processing.ProcessingEnvironment;
import javax.lang.model.element.*;
import javax.lang.model.type.DeclaredType;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import javax.lang.model.util.Types;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static dev.specbinder.annotations.Gherkin2JUnitOptions.DATA_TABLE_PARAMETER_TYPE.LIST_OF_MAPS;

class StepProcessor implements LoggingSupport, OptionsSupport {

    private final ProcessingEnvironment processingEnv;
    private final GeneratorOptions options;
    private final DataTableCollector dataTableCollector;
    private final EnumImportCollector enumImportCollector;
    private final TypeElement baseType;
    private final Map<String, List<ElementMethodUtils.MethodSignature>> baseClassMethodSignatures;
    private final Map<String, List<ExecutableElement>> baseClassMethodExecutables;
    private final List<ElementMethodUtils.CucumberAnnotationEntry> cucumberAnnotationEntries;
    private final Map<String, List<Class<?>>> preComputedStepTypes;

    private List<ParameterSpec> resolvedExtras = List.of();
    // Types used instead of the inferred types of the step's quoted values, by position; a null entry keeps the inferred one
    private List<Class<?>> parameterTypeOverrides = List.of();
    // The references of a composite sub-step to its parent step; null for other steps
    private ParentStepReferences parentStepReferences;
    // The row type to build the step's data table with, e.g. from a composite step method in the base class; null to
    // find it from the step's own method
    private TypeElement dataTableRowType;
    // The record name of the step's data table, when it isn't named after the step's own text
    private String dataTableRecordName;
    // The type of the step method's data table parameter, when it isn't the one of the step's own data table
    private TypeName dataTableParameterType;
    // The expression passed for the step's data table, when the call doesn't build it
    private String dataTableArgument;
    // The expression passed for the step's DocString, when the call doesn't build it
    private String docStringArgument;
    // The call to the step method built by the most recent call to processStep
    private CodeBlock stepCall;
    // Whether the step method of the step being processed takes the one record of its data table as one object
    private boolean takesOneRecord;
    private boolean lastBaseMatchValid = true;
    private ResolvedStepKeyword resolvedStepKeyword;

    /** The {@code $pN} marker standing in for a quoted parameter value in a step pattern. */
    // The start of a line of a constructor argument of a data table row, each argument being on a line of its own
    private static final String CONSTRUCTOR_ARGUMENT_INDENT = "\n                ";
    private static final Pattern PARAMETER_MARKER_PATTERN = Pattern.compile("\\$p(?<parameterIndex>[0-9]{1,2})");

    public StepProcessor(ProcessingEnvironment processingEnv, GeneratorOptions options,
                         DataTableCollector dataTableCollector, EnumImportCollector enumImportCollector,
                         TypeElement baseType) {
        this(processingEnv, options, dataTableCollector, enumImportCollector, baseType, Map.of());
    }

    public StepProcessor(ProcessingEnvironment processingEnv, GeneratorOptions options,
                         DataTableCollector dataTableCollector, EnumImportCollector enumImportCollector,
                         TypeElement baseType, Map<String, List<Class<?>>> preComputedStepTypes) {
        this.processingEnv = processingEnv;
        this.options = options;
        this.dataTableCollector = dataTableCollector;
        this.enumImportCollector = enumImportCollector;
        this.baseType = baseType;
        this.preComputedStepTypes = preComputedStepTypes;
        this.baseClassMethodSignatures = baseType != null
                ? ElementMethodUtils.getAllInheritedMethodSignatures(processingEnv, baseType)
                : Map.of();
        this.baseClassMethodExecutables = baseType != null
                ? ElementMethodUtils.getAllInheritedExecutables(processingEnv, baseType)
                : Map.of();
        this.cucumberAnnotationEntries = baseType != null && options.isUseCucumberAnnotationsForStepMatching()
                ? ElementMethodUtils.getCucumberAnnotationStepEntries(processingEnv, baseType)
                : List.of();
    }

    /**
     * Returns the JUnit-resolved trailing parameters detected on the matched base step method
     * during the most recent call to {@link #processStep}. Empty if no base method matched or
     * the matched method declared no recognized JUnit-resolved trailing parameters.
     * <p>
     * Callers (Scenario/Background processors) use this to aggregate the union of extras across
     * all their steps and add them to the enclosing test method's parameter list.
     *
     * @return the resolved extras for the last processed step
     */
    public List<ParameterSpec> getResolvedExtras() {
        return resolvedExtras;
    }

    /**
     * Sets the types to use for some of the step's quoted values instead of the inferred ones, e.g. the types of the
     * parent step values that a composite sub-step receives.
     *
     * @param parameterTypeOverrides the types by position of the quoted value; a null entry keeps the inferred type
     * @return this step processor
     */
    StepProcessor withParameterTypeOverrides(List<Class<?>> parameterTypeOverrides) {
        this.parameterTypeOverrides = parameterTypeOverrides;
        return this;
    }

    /**
     * Sets the references of a composite sub-step to its parent step, used when building the sub-step's call.
     *
     * @param parentStepReferences the sub-step's references to its parent step
     * @return this step processor
     */
    StepProcessor withParentStepReferences(ParentStepReferences parentStepReferences) {
        this.parentStepReferences = parentStepReferences;
        return this;
    }

    /**
     * Sets the row type to build the step's data table with, in LIST_OF_OBJECT_PARAMS mode.
     *
     * @param dataTableRowType the row type, or null to find it from the step's own method
     * @return this step processor
     */
    StepProcessor withDataTableRowType(TypeElement dataTableRowType) {
        this.dataTableRowType = dataTableRowType;
        return this;
    }

    /**
     * Sets the record name of the step's data table, in LIST_OF_OBJECT_PARAMS mode, e.g. for a composite step whose
     * data table is named after the sub-step taking it.
     *
     * @param dataTableRecordName the record name, or null for the one named after the step's own text
     * @return this step processor
     */
    StepProcessor withDataTableRecordName(String dataTableRecordName) {
        this.dataTableRecordName = dataTableRecordName;
        return this;
    }

    /**
     * Makes the step method's data table parameter of the given type and the step's call pass the given expression for
     * it, e.g. for a composite sub-step that takes its parent step's data table.
     *
     * @param dataTableParameterType the type of the data table parameter
     * @param dataTableArgument the expression passed for the data table
     * @return this step processor
     */
    StepProcessor withDataTablePassedAs(TypeName dataTableParameterType, String dataTableArgument) {
        this.dataTableParameterType = dataTableParameterType;
        this.dataTableArgument = dataTableArgument;
        return this;
    }

    /**
     * Makes the step's call pass the given expression for its DocString, e.g. for a composite sub-step that takes its
     * parent step's DocString.
     *
     * @param docStringArgument the expression passed for the DocString
     * @return this step processor
     */
    StepProcessor withDocStringPassedAs(String docStringArgument) {
        this.docStringArgument = docStringArgument;
        return this;
    }

    /**
     * Returns the call to the step method built by the most recent call to {@link #processStep}, without the
     * trailing semicolon, e.g. for placing the call of a composite sub-step in the composite step's lambda.
     *
     * @return the call to the step method
     */
    CodeBlock getStepCall() {
        return stepCall;
    }

    /**
     * Turns the references that a composite sub-step makes to its parent step, such as "<$p1>", into Java expressions.
     */
    interface ParentStepReferences {

        /**
         * Returns the Java expression for a quoted value or data table cell that holds references to the parent step
         * or escaped references, or null when it holds neither.
         *
         * @param value the quoted value or data table cell
         * @return the Java expression, or null
         */
        ValueExpression expressionFor(String value);

        /**
         * Returns a DocString or a data table passed as text, ready to be written as a text block, with the calls that
         * replace the references it holds at runtime, or null when it holds no references, escaped or not.
         *
         * @param text the DocString content or the data table text
         * @return the text with its replacement calls, or null
         */
        TextReplacements textReplacementsFor(String text);
    }

    /**
     * A DocString or a data table passed as text, with the calls that replace its references at runtime.
     *
     * @param text the text to write in the text block, with escaped references written as the text they stand for
     * @param replacementCalls the calls chained after the text block, each on a line of its own
     */
    record TextReplacements(String text, CodeBlock replacementCalls) {
    }

    /**
     * The Java expression for a quoted value or data table cell of a composite sub-step.
     *
     * @param code the Java expression, e.g. p1 or "CUST-<$p1>".replace("<$p1>", p1)
     * @param replacesReferences whether the expression replaces references in the value's text
     * @param keptDecimal whether the expression is a decimal kept a BigDecimal for its text, which a step method in
     *                    the base class taking a double gets as its double value
     * @param typeKeptAsText the type a number kept a String for its text would have otherwise, like Double for
     *                       "1.50e3", which a step method in the base class taking a number gets parsed, or null
     */
    record ValueExpression(CodeBlock code, boolean replacesReferences, boolean keptDecimal, Class<?> typeKeptAsText) {

        ValueExpression(CodeBlock code, boolean replacesReferences) {
            this(code, replacesReferences, false, null);
        }
    }

    /**
     * Result of matching a step text against Cucumber annotation entries.
     *
     * @param methodName the matched method name
     * @param entry the matched annotation entry (contains Cucumber expression info)
     */
    private record AnnotationMatchResult(
            String methodName,
            ElementMethodUtils.CucumberAnnotationEntry entry
    ) {}

    /**
     * Finds a matching annotation entry by matching the step text against compiled patterns
     * from Cucumber annotation values (both regex and Cucumber expressions).
     *
     * @param stepText the step text from the feature file
     * @return the match result if a pattern matches, null otherwise
     */
    private AnnotationMatchResult findAnnotationMatch(String stepText) {
        for (ElementMethodUtils.CucumberAnnotationEntry entry : cucumberAnnotationEntries) {
            if (entry.pattern().matcher(stepText).matches()) {
                return new AnnotationMatchResult(entry.methodName(), entry);
            }
        }
        return null;
    }

    public ProcessingEnvironment getProcessingEnv() {
        return processingEnv;
    }

    public GeneratorOptions getOptions() {
        return options;
    }

    private record MethodSignatureAttributes(
            String stepPattern,
            String methodName,
            List<String> parameterValues,
            List<Class<?>> parameterTypes
    ) {

    }

    MethodSpec processStep(
            Step step, MethodSpec.Builder scenarioMethodBuilder,
            List<MethodSpec> scenarioStepsMethodSpecs,
            List<ResolvedStepKeyword> resolvedStepKeywords) {

        return processStep(step, scenarioMethodBuilder, scenarioStepsMethodSpecs, resolvedStepKeywords, null, null, null, null);
    }

    public MethodSpec processStep(
            Step step,
            MethodSpec.Builder scenarioMethodBuilder,
            List<MethodSpec> scenarioStepsMethodSpecs,
            List<ResolvedStepKeyword> resolvedStepKeywords,
            List<String> scenarioParameterNames,
            List<String> testMethodParameterNames,
            List<Class<?>> scenarioParameterTypes,
            Map<Integer, TypeMirror> enumParameterTypes
    ) {

        // resolved before the method name is built, since an And/But/* step takes its keyword from the step before it
        resolvedStepKeyword = StepKeywordUtils.resolve(step, resolvedStepKeywords);

        /**
         * use only the first line of the step text for creating a method name
         */
        String stepText = step.getKeyword() + " " + step.getText();
        String[] lines = stepText.trim().split("\\n");
        String stepFirstLine = lines[0].trim();

        /**
         * create a potential new method to add to the test class
         * it won't be actually added if a method with exactly the same signature already exists
         */
        MethodSignatureAttributes stepMethodSignatureAttributes = extractMethodSignature(
                stepFirstLine, step.getKeyword(), scenarioParameterNames, scenarioParameterTypes
        );
        String stepMethodName = stepMethodSignatureAttributes.methodName;

        // Check if a Cucumber annotation pattern matches the step text
        AnnotationMatchResult annotationMatch = findAnnotationMatch(step.getText());
        if (annotationMatch != null) {
            stepMethodName = annotationMatch.methodName();

            // For Cucumber expression matches, override parameter values and types
            if (annotationMatch.entry().isCucumberExpression()) {
                String cucumberExpr = annotationMatch.entry().cucumberExpression();
                List<String> ceValues = CucumberExpressionUtils.extractParameterValues(cucumberExpr, step.getText());
                List<String> ceTypeNames = CucumberExpressionUtils.extractParameterTypeNames(cucumberExpr);
                if (!ceValues.isEmpty()) {
                    stepMethodSignatureAttributes = new MethodSignatureAttributes(
                            stepMethodSignatureAttributes.stepPattern(),
                            stepMethodName,
                            ceValues,
                            ceTypeNames.stream().map(CucumberExpressionUtils::toJavaClass).collect(Collectors.toList())
                    );
                }
            }
        }

        MethodSpec.Builder stepMethodBuilder = MethodSpec
                .methodBuilder(stepMethodName)
                .addModifiers(Modifier.PUBLIC);

        if (options.isShouldBeAbstract()) {
            stepMethodBuilder.addModifiers(Modifier.ABSTRACT);
        } else {
            if ("ABORT".equals(options.getUnimplementedStepBehavior())) {
                stepMethodBuilder.addStatement("$T.assumeTrue(false, \"Step is not yet implemented\")", Assumptions.class);
            } else if ("COMPILATION_ERROR".equals(options.getUnimplementedStepBehavior())) {
                stepMethodBuilder.addCode("Step is not yet implemented\n");
            } else {
                stepMethodBuilder.addStatement("$T.fail(\"Step is not yet implemented\")", Assertions.class);
            }
        }

        resolvedStepKeywords.add(resolvedStepKeyword);

        if (options.isAddCucumberStepAnnotations() && annotationMatch == null) {
            AnnotationSpec annotationSpec = buildGWTAnnotation(resolvedStepKeyword.gwtKeyword(), step.getKeyword(),
                    stepMethodName, stepMethodSignatureAttributes
            );
            stepMethodBuilder.addAnnotation(annotationSpec);
        }

        /**
         * construct our method parameter
         */
        List<String> parameterValues = stepMethodSignatureAttributes.parameterValues;
        List<Class<?>> parameterTypes = stepMethodSignatureAttributes.parameterTypes;
        for (int j = 0; j < parameterValues.size(); j++) {
            String parameterName = "p" + (j + 1);
            Class<?> parameterType = parameterTypes.get(j);
            ParameterSpec parameterSpec = ParameterSpec
                    .builder(parameterType, parameterName)
                    .build();
            stepMethodBuilder.addParameter(parameterSpec);
        }
        /**
         * check if step has a data table
         */
        takesOneRecord = step.getDataTable().isPresent() && takesOneRecord(step, stepMethodName, parameterValues);
        if (step.getDataTable().isPresent()) {

            ParameterSpec dataTableParameterSpec;
            String dataTableType = options.getDataTableParameterType();

            if (LIST_OF_MAPS.name().equals(dataTableType)) {
                // Generate List<Map<String, String>> data parameter, or Map<String, String> for one record
                ParameterizedTypeName mapType = ParameterizedTypeName.get(
                        ClassName.get(Map.class),
                        ClassName.get(String.class),
                        ClassName.get(String.class)
                );
                ParameterizedTypeName listOfMapsType = ParameterizedTypeName.get(
                        ClassName.get(List.class),
                        mapType
                );
                dataTableParameterSpec = ParameterSpec
                        .builder(takesOneRecord ? mapType : listOfMapsType, "data")
                        .build();
            } else if ("LIST_OF_OBJECT_PARAMS".equals(dataTableType)) {
                // Generate List<RecordType> parameter with name derived from step text, or RecordType for one record
                String recordName = dataTableCollector.deriveRecordNameFromStepText(stepText);
                String parameterName = dataTableCollector.deriveParameterNameFromStepText(stepText);

                ClassName recordType = ClassName.get("", recordName);
                ParameterizedTypeName listOfRecordsType = ParameterizedTypeName.get(
                        ClassName.get(List.class),
                        recordType
                );
                TypeName parameterType = dataTableParameterType != null ? dataTableParameterType : listOfRecordsType;
                if (takesOneRecord && parameterType instanceof ParameterizedTypeName listType) {
                    parameterType = listType.typeArguments().get(0);
                }
                dataTableParameterSpec = ParameterSpec
                        .builder(parameterType, parameterName)
                        .build();
            } else {
                // Default: use Cucumber DataTable
                dataTableParameterSpec = ParameterSpec
                        .builder(DataTable.class, "dataTable")
                        .build();
            }

            stepMethodBuilder.addParameter(dataTableParameterSpec);
        }
        /**
         * check if step has doc string
         */
        else if (step.getDocString().isPresent()) {
            ParameterSpec docStringSpec = ParameterSpec
                    .builder(String.class, "docString")
                    .build();
            stepMethodBuilder.addParameter(docStringSpec);
        }

        // Detect JUnit-resolved trailing parameters on a matching base method (if any).
        // These flow into the enclosing test method's signature and onto the step call.
        // A null detector result means the base method has trailing parameters that are
        // neither built-in JUnit types nor @JUnitResolved-marked — i.e. it is NOT a valid match
        // for the step and the generator should fall back to emitting a fresh step method.
        ExecutableElement matchedBaseExecutable = findMatchingBaseExecutable(stepMethodName);
        if (matchedBaseExecutable != null) {
            int gherkinParamCount = parameterValues.size()
                    + ((step.getDataTable().isPresent() || step.getDocString().isPresent()) ? 1 : 0);
            List<ParameterSpec> detectorResult = JUnitParameterDetector.detectTrailingResolvedParams(
                    matchedBaseExecutable, gherkinParamCount);
            if (detectorResult == null) {
                this.resolvedExtras = List.of();
                this.lastBaseMatchValid = false;
            } else {
                this.resolvedExtras = detectorResult;
                this.lastBaseMatchValid = true;
            }
        } else {
            this.resolvedExtras = List.of();
            this.lastBaseMatchValid = true;
        }

        // build the call to the step method and add it to the scenario method; the caller places the call of a
        // composite sub-step (null scenario method builder) in the composite step's lambda
        stepCall = buildCallToTheStepMethod(
                stepMethodName,
                parameterValues,
                parameterTypes,
                step,
                scenarioParameterNames,
                testMethodParameterNames,
                scenarioParameterTypes,
                enumParameterTypes);
        if (scenarioMethodBuilder != null) {
            // add block comment for the step as it appears in the feature file
            scenarioMethodBuilder.addCode("/*");
            appendStepCommentLines(scenarioMethodBuilder, step, options);
            scenarioMethodBuilder.addCode("\n */\n");
            scenarioMethodBuilder.addStatement(stepCall);
        }

        MethodSpec stepMethodSpec = stepMethodBuilder.build();
        return stepMethodSpec;
    }

    private ExecutableElement findMatchingBaseExecutable(String stepMethodName) {
        if (baseClassMethodExecutables == null) {
            return null;
        }
        List<ExecutableElement> executables = baseClassMethodExecutables.get(stepMethodName);
        if (executables == null || executables.isEmpty()) {
            return null;
        }
        return executables.get(0);
    }

    /**
     * Checks if a base class has a compatible method for the given step.
     * A method is compatible if it has the same name and all parameter values can be converted to the method's parameter types.
     * The step must have been passed to {@link #processStep} first, which resolves the keyword its method name may
     * start with.
     *
     * @param step                     the Gherkin step
     * @param scenarioParameterNames   scenario parameter names (for Scenario Outlines)
     * @return true if a compatible base method exists, false otherwise
     */
    public boolean hasCompatibleBaseMethod(Step step, List<String> scenarioParameterNames) {
        return hasCompatibleBaseMethod(step, scenarioParameterNames, null);
    }

    public boolean hasCompatibleBaseMethod(Step step, List<String> scenarioParameterNames, List<Class<?>> scenarioParameterTypes) {
        return hasCompatibleBaseMethod(step, scenarioParameterNames, scenarioParameterTypes, null);
    }

    public boolean hasCompatibleBaseMethod(Step step, List<String> scenarioParameterNames, List<Class<?>> scenarioParameterTypes,
                                           Map<Integer, TypeMirror> enumTypes) {
        String stepText = step.getKeyword() + " " + step.getText();
        String[] lines = stepText.trim().split("\\n");
        String stepFirstLine = lines[0].trim();

        // Quoted values are parameters, and so are the Examples placeholders of a Scenario Outline and a sub-step's
        // references to its parent step outside them
        List<String> parameterValues = new ArrayList<>();
        String stepPattern = StepValues.extract(stepFirstLine, scenarioParameterNames, parentStepReferences != null,
                parameterValues);

        String stepMethodName = MethodNamingUtils.getStepMethodName(stepPattern, step.getKeyword(), resolvedStepKeyword,
                getOptions().isUseStepKeywordInStepMethodName());

        // Check if a Cucumber annotation pattern matches the step text
        AnnotationMatchResult annotationMatch = findAnnotationMatch(step.getText());
        if (annotationMatch != null) {
            stepMethodName = annotationMatch.methodName();

            // For Cucumber expression matches, use extracted parameter values
            if (annotationMatch.entry().isCucumberExpression()) {
                String cucumberExpr = annotationMatch.entry().cucumberExpression();
                List<String> ceValues = CucumberExpressionUtils.extractParameterValues(cucumberExpr, step.getText());
                if (!ceValues.isEmpty()) {
                    parameterValues = ceValues;
                }
            }
        }

        // Determine if step has a DataTable or DocString parameter
        boolean hasDataTableOrDocString = step.getDataTable().isPresent() || step.getDocString().isPresent();

        // Convert placeholder parameter values to actual types using scenarioParameterTypes
        List<String> convertedParameterValues = new ArrayList<>();
        for (String paramValue : parameterValues) {
            // Check if this is a scenario outline placeholder (e.g., "<age>")
            if (paramValue.startsWith("<") && paramValue.endsWith(">")) {
                // Extract placeholder name without angle brackets
                String placeholderName = paramValue.substring(1, paramValue.length() - 1);

                // Look up the type from scenarioParameterTypes and enumTypes
                if (scenarioParameterNames != null && scenarioParameterTypes != null) {
                    int index = scenarioParameterNames.indexOf(placeholderName);
                    if (index >= 0 && index < scenarioParameterTypes.size()) {
                        // Check if this is an enum type
                        if (enumTypes != null && enumTypes.containsKey(index)) {
                            // Get the first enum constant from the enum type
                            TypeMirror enumType = enumTypes.get(index);
                            String sampleEnumValue = getFirstEnumConstant(enumType);
                            convertedParameterValues.add(sampleEnumValue);
                            continue;
                        }

                        // Use a sample value that can be converted to the inferred type
                        Class<?> paramType = scenarioParameterTypes.get(index);
                        String sampleValue = getSampleValueForType(paramType);
                        convertedParameterValues.add(sampleValue);
                        continue;
                    }
                }
                // If we can't find the type, keep the placeholder as-is (will fail conversion check)
                convertedParameterValues.add(paramValue);
            } else {
                // For simple quoted parameters, use as-is
                convertedParameterValues.add(paramValue);
            }
        }

        return findMatchingBaseMethod(stepMethodName, convertedParameterValues, hasDataTableOrDocString) != null
                && lastBaseMatchValid;
    }

    /**
     * Returns a sample value that can be parsed as the given type.
     * This is used for checking type compatibility with base class methods.
     */
    private String getSampleValueForType(Class<?> type) {
        if (type == Integer.class || type == int.class) {
            return "0";
        } else if (type == Long.class || type == long.class) {
            return "0";
        } else if (type == Double.class || type == double.class || type == BigDecimal.class) {
            return "0.0";
        } else if (type == Boolean.class || type == boolean.class) {
            return "true";
        } else if (type == Character.class || type == char.class) {
            return "a";
        } else {
            return "sample";
        }
    }

    /**
     * Gets the first enum constant from an enum type.
     * Returns the constant name in uppercase (e.g., "MONDAY").
     */
    private String getFirstEnumConstant(TypeMirror enumType) {
        DeclaredType declaredType = (DeclaredType) enumType;
        TypeElement enumElement = (TypeElement) declaredType.asElement();

        for (Element enclosed : enumElement.getEnclosedElements()) {
            if (enclosed.getKind() == ElementKind.ENUM_CONSTANT) {
                return enclosed.getSimpleName().toString();
            }
        }

        // Fallback - shouldn't happen for valid enums
        return "UNKNOWN";
    }

    /**
     * Finds a matching base class method signature for the given method name and parameter count.
     * Returns the first matching signature where all parameters can be converted.
     *
     * @param stepMethodName  the step method name
     * @param parameterValues the parameter values from the step
     * @return the matching method signature, or null if no match found
     */
    private ElementMethodUtils.MethodSignature findMatchingBaseMethod(
            String stepMethodName, List<String> parameterValues) {
        return findMatchingBaseMethod(stepMethodName, parameterValues, false);
    }

    /**
     * Finds a matching base class method signature for the given method name.
     * Matching is based on method name only — neither parameter count nor parameter type
     * compatibility is checked. If the step values cannot be converted to the method's
     * parameter types, the generated code will produce a compilation error, which is the
     * intended behavior.
     *
     * @param stepMethodName          the step method name
     * @param parameterValues         the parameter values from the step text (unused, kept for API compatibility)
     * @param hasDataTableOrDocString true if the step has a DataTable or DocString parameter (unused, kept for API compatibility)
     * @return the matching method signature, or null if no match found
     */
    private ElementMethodUtils.MethodSignature findMatchingBaseMethod(
            String stepMethodName, List<String> parameterValues, boolean hasDataTableOrDocString) {

        if (baseClassMethodSignatures == null || !baseClassMethodSignatures.containsKey(stepMethodName)) {
            return null;
        }

        List<ElementMethodUtils.MethodSignature> signatures = baseClassMethodSignatures.get(stepMethodName);
        if (!signatures.isEmpty()) {
            return signatures.get(0);
        }

        return null;
    }

    /**
     * Appends the inner comment lines (the {@code  * ...} lines, without the opening {@code /*} or the
     * closing) for a single Gherkin step to the given method builder. Shared by the normal call-site
     * emission and the skipped-scenario body so both render the step text identically.
     *
     * @param scenarioMethodBuilder the method builder to append the comment lines to
     * @param step the Gherkin step to render
     * @param options the generator options controlling DataTable rendering
     */
    static void appendStepCommentLines(MethodSpec.Builder scenarioMethodBuilder, Step step, GeneratorOptions options) {
        String stepFirstLine = step.getKeyword() + step.getText();
        scenarioMethodBuilder.addCode("\n * $L", stepFirstLine);
        for (String tableLine : dataTableCommentLines(step, options)) {
            scenarioMethodBuilder.addCode("\n *   $L", tableLine);
        }
    }

    /**
     * Returns the DataTable rows shown in a step's comment: the step's table in LIST_OF_OBJECT_PARAMS mode, and no
     * rows in the other modes, except for a table written vertically, which is shown as written in every mode since
     * the code passing it holds it in the normal layout.
     */
    static List<String> dataTableCommentLines(Step step, GeneratorOptions options) {
        if (step.getDataTable().isEmpty()) {
            return List.of();
        }
        io.cucumber.messages.types.DataTable dataTableMsg = step.getDataTable().get();
        boolean writtenVertically = VerticalTables.isWrittenVertically(dataTableMsg);
        if (!writtenVertically && !"LIST_OF_OBJECT_PARAMS".equals(options.getDataTableParameterType())) {
            return List.of();
        }
        io.cucumber.messages.types.DataTable shownTable =
                writtenVertically ? VerticalTables.asWritten(dataTableMsg) : dataTableMsg;
        List<Integer> maxColumnLength = TableUtils.workOutMaxColumnLength(shownTable);
        String dataTableAsString = TableUtils.convertDataTableToString(shownTable, maxColumnLength);
        List<String> lines = new ArrayList<>(List.of(dataTableAsString.split("\n")));
        if (writtenVertically) {
            lines.set(0, VerticalTables.FIRST_ROW_OPENER + lines.get(0).substring(1));
        }
        return lines;
    }

    private CodeBlock buildCallToTheStepMethod(
            String stepMethodName,
            List<String> parameterValues,
            List<Class<?>> parameterTypes,
            Step step,
            List<String> scenarioParameterNames,
            List<String> testMethodParameterNames,
            List<Class<?>> scenarioParameterTypes,
            Map<Integer, TypeMirror> enumParameterTypes
    ) {

        /**
         * replace all occurrences of '$' with a '$L' placeholders and replace back with '$'
         */
        StringBuilder methodNameWithPlaceholdersSB = new StringBuilder();
        int searchingFrom = 0;
        int totalDollarSigns = 0;
        int indexOfDollarSign = stepMethodName.indexOf('$', searchingFrom);
        while (indexOfDollarSign > -1) {

            String beforeDollarSign = stepMethodName.substring(searchingFrom, indexOfDollarSign);
            methodNameWithPlaceholdersSB.append(beforeDollarSign);

            methodNameWithPlaceholdersSB.append("$L"); // placeholder for parameter
            totalDollarSigns++;

            searchingFrom = indexOfDollarSign + 1;
            indexOfDollarSign = stepMethodName.indexOf('$', searchingFrom);
        }
        if (searchingFrom < stepMethodName.length()) {
            String afterDollarSign = stepMethodName.substring(searchingFrom);
            methodNameWithPlaceholdersSB.append(afterDollarSign);
        }
        String methodNameWithPlaceholders = methodNameWithPlaceholdersSB.toString();
        // Track format arguments - will include dollar signs and potentially List.class for $T placeholder
        List<Object> formatArgsList = new ArrayList<>();
        for (int i = 0; i < totalDollarSigns; i++) {
            formatArgsList.add("$");
        }

        /**
         * construct parameter values
         */
        // Check if there's a matching base class method with specific parameter types
        ElementMethodUtils.MethodSignature matchingBaseMethod = findMatchingBaseMethod(stepMethodName, parameterValues);

        StringBuilder parameterValuesSB = new StringBuilder();
        // A composite sub-step's call with a value whose references are replaced in its text has an argument per line
        boolean argumentPerLine = parameterValues.stream()
                .map(this::parentStepReferenceExpression)
                .anyMatch(expression -> expression != null && expression.replacesReferences());
        String argumentSeparator = argumentPerLine ? ",\n" : ", ";
        for (int j = 0; j < parameterValues.size(); j++) {
            if (j > 0) {
                parameterValuesSB.append(argumentSeparator);
            }
            String parameterValue = parameterValues.get(j);
            /**
             * in case of scenario with Examples section we check if parameter value is actually a reference
             * to a scenario parameter - if so, we replace it with the reference to the Scenario's test method parameter
             */
            String scenarioParameter = getScenarioParameter(parameterValue, scenarioParameterNames, testMethodParameterNames);
            ValueExpression parentStepReference = parentStepReferenceExpression(parameterValue);
            if (parentStepReference != null) {
                // a composite sub-step's value holding references to its parent step
                boolean takenByBaseMethod = matchingBaseMethod != null && j < matchingBaseMethod.getParameterCount();
                String parseCall = takenByBaseMethod && parentStepReference.typeKeptAsText() != null
                        ? numberParseCall(matchingBaseMethod.getParameterType(j), parentStepReference.typeKeptAsText())
                        : null;
                String placeholder = placeholderFor(parentStepReference, formatArgsList);
                parameterValuesSB.append(parseCall != null ? parseCall.replace("%s", placeholder) : placeholder);
                if (parentStepReference.keptDecimal() && takenByBaseMethod) {
                    parameterValuesSB.append(decimalValueCall(matchingBaseMethod.getParameterType(j)));
                }
            } else if (scenarioParameter != null) {
                /**
                 * no quote marks in this case as we are passing a reference to a Scenario test method parameter
                 */
                String conversion = matchingBaseMethod != null && j < matchingBaseMethod.getParameterCount()
                        && j < parameterTypes.size()
                        ? examplesValueConversion(step, parameterValue, parameterTypes.get(j),
                                matchingBaseMethod.getParameterType(j))
                        : null;
                parameterValuesSB.append(conversion != null ? conversion.formatted(scenarioParameter) : scenarioParameter);
            } else {
                /**
                 * Check if the quoted parameter value contains embedded scenario outline placeholders
                 * (e.g., "prefix <value> suffix"). If so, generate a replace chain expression.
                 */
                String embeddedPlaceholderExpr = resolveEmbeddedOutlinePlaceholders(
                        parameterValue, scenarioParameterNames, testMethodParameterNames,
                        scenarioParameterTypes, enumParameterTypes);
                if (embeddedPlaceholderExpr != null) {
                    parameterValuesSB.append(embeddedPlaceholderExpr);
                } else if (matchingBaseMethod != null) {
                    /**
                     * Base class has a method with compatible parameter types
                     * Convert the string value to the appropriate type literal
                     */
                    TypeMirror targetType = matchingBaseMethod.getParameterType(j);
                    String targetTypeName = targetType.toString();

                    if ("java.math.BigDecimal".equals(targetTypeName)) {
                        parameterValuesSB.append("new $T(\"").append(parameterValue).append("\")");
                        formatArgsList.add(java.math.BigDecimal.class);
                    } else if ("java.math.BigInteger".equals(targetTypeName)) {
                        parameterValuesSB.append("new $T(\"").append(parameterValue).append("\")");
                        formatArgsList.add(java.math.BigInteger.class);
                    } else {
                        boolean isEnumType = ParameterConversionUtils.isEnumType(targetType);

                        if (isEnumType && options.isUseQualifiedEnumConstants()) {
                            String resolvedConstant = ParameterConversionUtils.resolveEnumConstantName(parameterValue, targetType);
                            if (resolvedConstant != null) {
                                // Use qualified enum literal (e.g., Status.AVAILABLE)
                                String literal = ParameterConversionUtils.toQualifiedEnumLiteral(parameterValue, targetType);
                                parameterValuesSB.append(literal);
                                // Register enum type for regular import (only if external)
                                if (enumImportCollector != null && isEnumExternal(targetType)) {
                                    String enumQualifiedName = ParameterConversionUtils.getEnumQualifiedName(targetType);
                                    enumImportCollector.registerEnumType(enumQualifiedName);
                                }
                            } else {
                                // Value couldn't be resolved - place as quoted string (will cause compilation error)
                                parameterValuesSB.append("\"").append(escapeForJavaStringLiteral(parameterValue)).append("\"");
                            }
                        } else {
                            String literal = ParameterConversionUtils.toLiteral(parameterValue, targetType);
                            // If toLiteral did not perform a conversion (returned the value as a quoted string),
                            // try domain value object factory method resolution for non-enum declared types.
                            String quotedFallback = "\"" + escapeForJavaStringLiteral(parameterValue) + "\"";
                            if (!isEnumType && literal.equals(quotedFallback)) {
                                String inferredColumnTypeName = inferredColumnTypeNameForClass(parameterTypes.get(j));
                                String factoryCall = resolveDomainValueObjectFactoryCall(parameterValue, targetType, inferredColumnTypeName);
                                if (factoryCall != null) {
                                    parameterValuesSB.append(factoryCall);
                                } else {
                                    parameterValuesSB.append(literal);
                                }
                            } else {
                                parameterValuesSB.append(literal);
                            }
                            // Register enum constants for static import only if value resolved to a constant
                            if (enumImportCollector != null && isEnumType) {
                                String resolvedConstant = ParameterConversionUtils.resolveEnumConstantName(parameterValue, targetType);
                                if (resolvedConstant != null) {
                                    String enumQualifiedName = ParameterConversionUtils.getEnumQualifiedName(targetType);
                                    enumImportCollector.registerEnumConstant(enumQualifiedName, resolvedConstant);
                                }
                            }
                        }
                    }
                } else {
                    /**
                     * No matching base method, use inferred type from parameter value
                     */
                    Class<?> inferredType = parameterTypes.get(j);
                    if (inferredType == java.math.BigDecimal.class) {
                        parameterValuesSB.append("new $T(\"").append(parameterValue).append("\")");
                        formatArgsList.add(java.math.BigDecimal.class);
                    } else if (inferredType == java.math.BigInteger.class) {
                        parameterValuesSB.append("new $T(\"").append(parameterValue).append("\")");
                        formatArgsList.add(java.math.BigInteger.class);
                    } else {
                        String literal = toLiteralForInferredType(parameterValue, inferredType);
                        parameterValuesSB.append(literal);
                    }
                }
            }
        }

        if (step.getDataTable().isPresent() && dataTableArgument != null) {
            if (!parameterValues.isEmpty()) {
                parameterValuesSB.append(argumentSeparator);
            }
            parameterValuesSB.append(dataTableArgument.replace("$", "$$"));
            // A step method taking one record gets the one record of a data table passed on that holds one
            if (takesOneRecord && step.getDataTable().get().getRows().size() == 2) {
                parameterValuesSB.append(".get(0)");
            }
        } else if (step.getDataTable().isPresent()) {
            appendDataTableArgument(parameterValuesSB, formatArgsList, step, stepMethodName, parameterValues,
                    scenarioParameterNames, testMethodParameterNames, scenarioParameterTypes, enumParameterTypes);
        } else if (step.getDocString().isPresent()) {
            if (!parameterValues.isEmpty()) {
                parameterValuesSB.append(argumentSeparator);
            }
            if (docStringArgument != null) {
                parameterValuesSB.append(docStringArgument.replace("$", "$$"));
            } else {
                appendDocStringArgument(parameterValuesSB, formatArgsList, step, scenarioParameterNames,
                        testMethodParameterNames, scenarioParameterTypes);
            }
        }

        // Forward any JUnit-resolved extras detected on the matching base method.
        // These are passed as trailing arguments after the Gherkin-derived values.
        for (ParameterSpec extra : resolvedExtras) {
            if (parameterValuesSB.length() > 0) {
                parameterValuesSB.append(argumentSeparator);
            }
            parameterValuesSB.append(extra.name());
        }

        String parameterValuesPart = parameterValuesSB.toString();
        if (argumentPerLine) {
            // The call is emitted as a statement, whose wrapped lines are indented two levels; the closing parenthesis
            // is put back at the statement's own indentation
            return CodeBlock.of(methodNameWithPlaceholders + "(\n" + parameterValuesPart + "$<$<\n)$>$>",
                    formatArgsList.toArray());
        }
        return CodeBlock.of(methodNameWithPlaceholders + "(" + parameterValuesPart + ")", formatArgsList.toArray());
    }

    /**
     * Builds the DocString argument of a step's call, starting with the separator from the step's quoted values when
     * it has any, e.g. for the call of a composite step method that passes the parent step's DocString on.
     *
     * @param step the step with the DocString
     * @param parameterValues the step's quoted values
     * @param scenarioParameterNames the Scenario Outline's parameter names, or null
     * @param testMethodParameterNames the test method's parameter names for the Scenario Outline's parameters, or null
     * @param scenarioParameterTypes the types of the Scenario Outline's parameters, or null
     * @return the DocString argument
     */
    CodeBlock buildDocStringArgument(Step step, List<String> parameterValues, List<String> scenarioParameterNames,
                                     List<String> testMethodParameterNames, List<Class<?>> scenarioParameterTypes) {
        StringBuilder argumentSB = new StringBuilder(parameterValues.isEmpty() ? "" : ", ");
        List<Object> formatArgsList = new ArrayList<>();
        appendDocStringArgument(argumentSB, formatArgsList, step, scenarioParameterNames, testMethodParameterNames,
                scenarioParameterTypes);
        return CodeBlock.of(argumentSB.toString(), formatArgsList.toArray());
    }

    private void appendDocStringArgument(StringBuilder parameterValuesSB, List<Object> formatArgsList, Step step,
                                         List<String> scenarioParameterNames, List<String> testMethodParameterNames,
                                         List<Class<?>> scenarioParameterTypes) {
        DocString docString1 = step.getDocString().get();
        // A composite sub-step's references to its parent step are replaced in the DocString text
        TextReplacements parentStepReplacements = parentStepReferences != null
                ? parentStepReferences.textReplacementsFor(docString1.getContent())
                : null;
        String rawContent = parentStepReplacements != null
                ? parentStepReplacements.text()
                : docString1.getContent();

        // The chunking decision is based on the RUNTIME UTF-8 byte length of the content,
        // i.e. how big the resulting CONSTANT_Utf8 constant-pool entry would be. The JVM
        // hard-limit is 65535; when the content exceeds the configured cap (default 65000)
        // we split into multiple plain "..." string-literal chunks joined at runtime via
        // String.join("", ...) so each chunk stays a separate constant-pool entry below
        // the limit (the + operator can't be used here because javac compile-time-folds
        // adjacent string-literal + expressions into a single constant). Below the cap we
        // keep the existing text-block emission unchanged.
        int contentByteLen = rawContent.getBytes(StandardCharsets.UTF_8).length;
        boolean chunked = contentByteLen > options.getMaxStringLiteralBytes();

        boolean hasScenarioParams = scenarioParameterNames != null && !scenarioParameterNames.isEmpty();

        if (chunked) {
            // String.join(...).replace(...) is a clean method chain on the String
            // return value, so no surrounding parentheses are needed for the .replace
            // calls that may follow (Scenario Outline path).
            appendChunkedStringLiteral(parameterValuesSB, rawContent, options.getMaxStringLiteralBytes());
        } else {
            // Existing text-block emission: escape triple quotes in the content, then $ for
            // JavaPoet's format-string escape. Order matters — $ escaping is last so it's
            // not applied to the backslash inserted by the triple-quote escape.
            String docString = rawContent.replaceAll("\"\"\"", "\\\\\"\"\"");
            docString = docString.replace("$", "$$");
            parameterValuesSB.append("\"\"\"\n");
            if (!docString.isEmpty()) {
                parameterValuesSB.append(docString);
                // The DocString reaches the step exactly as written, without a line break at the end: a \ ending
                // the text block's last line leaves its line break out. A last line already ending with an unpaired
                // backslash continues the line itself, as the content is passed through as Java escapes.
                if (!endsWithUnpairedBackslash(docString)) {
                    parameterValuesSB.append("\\");
                }
                parameterValuesSB.append("\n");
            }
            parameterValuesSB.append("\"\"\"");
        }

        /*
         * In case we are processing a Scenario Outline, replace any references to scenario
         * parameters with their values from the examples row — but only add a .replace(...)
         * call for parameters that are actually present in the DocString content. String.replace takes the
         * placeholder and the value as plain text, so brackets in a column name or a $ in a value stay as written.
         */
        if (hasScenarioParams) {
            for (int i = 0; i < scenarioParameterNames.size(); i++) {
                String scenarioParameterName = scenarioParameterNames.get(i);
                if (rawContent.contains("<" + scenarioParameterName + ">")) {
                    String testMethodParameterName = testMethodParameterNames.get(i);
                    parameterValuesSB.append("\n.replace(");
                    parameterValuesSB.append("\"<" + scenarioParameterName + ">\"");
                    parameterValuesSB.append(", ");

                    // Check if parameter type is String, if not, call .toString()
                    if (scenarioParameterTypes != null && i < scenarioParameterTypes.size()) {
                        Class<?> paramType = scenarioParameterTypes.get(i);
                        if (paramType != String.class) {
                            parameterValuesSB.append(testMethodParameterName).append(textCall(paramType));
                        } else {
                            parameterValuesSB.append(testMethodParameterName);
                        }
                    } else {
                        parameterValuesSB.append(testMethodParameterName);
                    }

                    parameterValuesSB.append(")");
                }
            }
        }

        appendParentStepReplacementCalls(parameterValuesSB, formatArgsList, parentStepReplacements);
    }

    /**
     * Builds the data table argument of a step's call, starting with the separator from the step's quoted values when
     * it has any, e.g. for the call of a composite step method that passes the parent step's data table on.
     *
     * @param step the step with the data table
     * @param stepMethodName the name of the step's method
     * @param parameterValues the step's quoted values
     * @param scenarioParameterNames the Scenario Outline's parameter names, or null
     * @param testMethodParameterNames the test method's parameter names for the Scenario Outline's parameters, or null
     * @param scenarioParameterTypes the types of the Scenario Outline's parameters, or null
     * @param enumParameterTypes the enum types of the Scenario Outline's parameters, or null
     * @return the data table argument
     */
    CodeBlock buildDataTableArgument(Step step, String stepMethodName, List<String> parameterValues,
                                     List<String> scenarioParameterNames, List<String> testMethodParameterNames,
                                     List<Class<?>> scenarioParameterTypes, Map<Integer, TypeMirror> enumParameterTypes) {
        StringBuilder argumentSB = new StringBuilder();
        List<Object> formatArgsList = new ArrayList<>();
        appendDataTableArgument(argumentSB, formatArgsList, step, stepMethodName, parameterValues,
                scenarioParameterNames, testMethodParameterNames, scenarioParameterTypes, enumParameterTypes);
        return CodeBlock.of(argumentSB.toString(), formatArgsList.toArray());
    }

    private void appendDataTableArgument(
            StringBuilder parameterValuesSB,
            List<Object> formatArgsList,
            Step step,
            String stepMethodName,
            List<String> parameterValues,
            List<String> scenarioParameterNames,
            List<String> testMethodParameterNames,
            List<Class<?>> scenarioParameterTypes,
            Map<Integer, TypeMirror> enumParameterTypes) {

        io.cucumber.messages.types.DataTable dataTableMsg = step.getDataTable().get();
        List<Integer> maxColumnLength = TableUtils.workOutMaxColumnLength(dataTableMsg);
        String dataTableAsString = TableUtils.convertDataTableToString(dataTableMsg, maxColumnLength);

        // Choose method name based on data table parameter type
        String helperMethodName;
        String dataTableType = options.getDataTableParameterType();

        if (!parameterValues.isEmpty()) {
            // For LIST_OF_OBJECT_PARAMS, List.of( starts on new line, so no trailing space needed
            if ("LIST_OF_OBJECT_PARAMS".equals(dataTableType)) {
                parameterValuesSB.append(",");
            } else {
                parameterValuesSB.append(", ");
            }
        }
        String recordName = null;

        if ("LIST_OF_MAPS".equals(dataTableType)) {
            helperMethodName = "createListOfMaps";
        } else if ("LIST_OF_OBJECT_PARAMS".equals(dataTableType)) {
            String stepTextForRecord = step.getKeyword() + step.getText();
            recordName = dataTableRecordName != null
                    ? dataTableRecordName
                    : dataTableCollector.deriveRecordNameFromStepText(stepTextForRecord);
            helperMethodName = null; // Not used for LIST_OF_OBJECT_PARAMS
        } else {
            helperMethodName = "createDataTable";
        }

        // For LIST_OF_OBJECT_PARAMS, generate List.of() with inline constructor calls
        if ("LIST_OF_OBJECT_PARAMS".equals(dataTableType) && recordName != null) {
            RecordMetadata recordMetadata = dataTableCollector.getRecordMetadataMap().get(recordName);
            if (recordMetadata != null) {
                List<TableRow> rows = dataTableMsg.getRows();

                // First row is headers, remaining rows are data
                if (rows.size() > 1) {
                    // Get column names from header row
                    List<String> columnNames = new ArrayList<>();
                    TableRow headerRow = rows.get(0);
                    for (TableCell cell : headerRow.getCells()) {
                        columnNames.add(cell.getValue().trim());
                    }

                    // Use the row type given for the data table, or check for an inherited List<T> parameter
                    // type from base class method
                    InheritedListTypeInfo inheritedTypeInfo = dataTableRowType != null
                            ? inheritedListTypeInfo(dataTableRowType, columnNames)
                            : findInheritedListParameterType(stepMethodName, parameterValues, columnNames);

                    // Determine the type name and constructor mapping to use
                    String typeNameToUse;
                    ConstructorMappingUtils.MappingResult mappingToUse = null;
                    boolean useExistingTypeOrder = false;

                    if (inheritedTypeInfo != null && inheritedTypeInfo.isCompatible()) {
                        // Use the inherited type from the base method's List parameter
                        typeNameToUse = inheritedTypeInfo.typeElement().getSimpleName().toString();
                        mappingToUse = inheritedTypeInfo.constructorMapping();
                        useExistingTypeOrder = true;
                        // Mark the metadata so we don't generate a new inner class
                        if (!recordMetadata.hasExistingType()) {
                            recordMetadata.setExistingType(inheritedTypeInfo.typeElement(), mappingToUse);
                        }
                    } else if (recordMetadata.hasExistingType()) {
                        // Use existing type from hierarchy (name-based lookup)
                        typeNameToUse = recordMetadata.getExistingType().getSimpleName().toString();
                        mappingToUse = recordMetadata.getConstructorMapping();
                        useExistingTypeOrder = true;
                    } else {
                        // Use derived record name (will generate new inner class)
                        typeNameToUse = recordName;
                        useExistingTypeOrder = false;
                        // If inherited type exists but is not compatible, we need an overloaded method
                        // Note: This generates code that won't compile due to Java type erasure,
                        // but documents the expected behavior for this edge case
                        if (inheritedTypeInfo != null && !inheritedTypeInfo.isCompatible()) {
                            recordMetadata.setNeedsOverloadedMethod(true);
                        }
                    }

                    // Get constructor parameter types for type conversion
                    List<TypeMirror> constructorParamTypes = null;
                    TypeElement existingType = null;
                    if (useExistingTypeOrder) {
                        existingType = inheritedTypeInfo != null && inheritedTypeInfo.isCompatible()
                                ? inheritedTypeInfo.typeElement()
                                : recordMetadata.getExistingType();
                        if (existingType != null) {
                            ExecutableElement constructor = InnerTypeUtils.findAllArgsConstructor(existingType);
                            if (constructor != null) {
                                constructorParamTypes = constructor.getParameters().stream()
                                        .map(VariableElement::asType)
                                        .collect(Collectors.toList());
                            }
                        }
                    }

                    // Each row names the fields its cells fill when its type is a row type of your own implementing
                    // DeclaredColumns, or a generated one with captureDeclaredDataTableColumns
                    Map<Integer, String> declaredFieldNameByColumn;
                    if (useExistingTypeOrder) {
                        declaredFieldNameByColumn = mappingToUse != null
                                ? existingTypeFieldNameByColumn(existingType, mappingToUse, columnNames)
                                : null;
                    } else {
                        declaredFieldNameByColumn = generatedTypeFieldNameByColumn(recordMetadata, columnNames);
                    }

                    // A step method taking one record gets it as it is; records otherwise go in a List, each a level
                    // deeper. One that doesn't hold one record is passed in a List even to a step method taking one
                    // record, so the call fails to compile.
                    boolean passOneRecord = takesOneRecord && rows.size() == 2;
                    String rowIndent = passOneRecord ? "\n" : "\n        ";
                    String argumentIndent = passOneRecord ? "\n        " : CONSTRUCTOR_ARGUMENT_INDENT;
                    if (!passOneRecord) {
                        // Use $T placeholder for List to ensure import is added
                        parameterValuesSB.append("\n$T.of(");
                        formatArgsList.add(List.class);
                    }

                    // Process each data row (skip header at index 0)
                    for (int rowIndex = 1; rowIndex < rows.size(); rowIndex++) {
                        TableRow dataRow = rows.get(rowIndex);
                        List<TableCell> cells = dataRow.getCells();

                        if (rowIndex > 1) {
                            parameterValuesSB.append(",");
                        }
                        parameterValuesSB.append(rowIndent).append("new ");
                        parameterValuesSB.append(typeNameToUse);
                        parameterValuesSB.append("(");

                        // Generate constructor arguments based on record metadata
                        if (useExistingTypeOrder && mappingToUse != null) {
                            // Use existing type: args in constructor parameter order
                            Map<Integer, String> paramIndexToColumnName = mappingToUse.getParamIndexToColumnName();
                            List<String> constructorParams = mappingToUse.getConstructorParamNames();

                            // First pass: collect all transformed values
                            List<String> transformedValues = new ArrayList<>();
                            for (int i = 0; i < constructorParams.size(); i++) {
                                String mappedColumnName = paramIndexToColumnName.get(i);
                                if (mappedColumnName != null) {
                                    // This data table can write the column's name differently, e.g. "First Name"
                                    // for "first name"
                                    int columnIndex = RecordMetadata.indexOfSameField(columnNames, mappedColumnName);
                                    if (columnIndex >= 0 && columnIndex < cells.size()) {
                                        String cellValue = cells.get(columnIndex).getValue().trim();
                                        ValueExpression parentStepReference = parentStepReferenceExpression(cellValue);
                                        // Empty cell values should be treated as null
                                        if (cellValue.isEmpty()) {
                                            transformedValues.add("null");
                                        } else if (NullAndEmptyCells.literalOf(cellValue) != null) {
                                            // null, "" and "null" are passed as written, whatever the field's type
                                            transformedValues.add(NullAndEmptyCells.literalOf(cellValue));
                                        } else if (parentStepReference != null) {
                                            transformedValues.add(constructorArgumentPlaceholderFor(parentStepReference, formatArgsList,
                                                    argumentIndent));
                                        } else {
                                            TypeMirror targetType = (constructorParamTypes != null && i < constructorParamTypes.size())
                                                    ? constructorParamTypes.get(i)
                                                    : null;
                                            String transformedValue = transformCellValueWithPlaceholders(
                                                    cellValue, scenarioParameterNames, testMethodParameterNames, scenarioParameterTypes, enumParameterTypes, targetType);
                                            if (targetType != null) {
                                                String inferredColumnType = lookupInferredColumnType(recordMetadata, mappedColumnName);
                                                transformedValue = applyTypeConversion(transformedValue, targetType, inferredColumnType);
                                            }
                                            transformedValues.add(transformedValue);
                                        }
                                    } else {
                                        transformedValues.add("null");
                                    }
                                } else {
                                    transformedValues.add("null");
                                }
                            }

                            // Multi-line format: each constructor argument on new line
                            for (int i = 0; i < transformedValues.size(); i++) {
                                if (i > 0) {
                                    parameterValuesSB.append(",");
                                }
                                parameterValuesSB.append(argumentIndent);
                                parameterValuesSB.append(transformedValues.get(i).replace("\n", argumentIndent));
                            }
                            // Close parenthesis on new line
                            parameterValuesSB.append(rowIndent).append(")");
                        } else {
                            // Generate new type: use data table column order
                            List<String> recordColumnNames = recordMetadata.getColumnNames();
                            List<String> recordColumnTypes = recordMetadata.getColumnTypes();

                            // First pass: collect all transformed values
                            List<String> transformedValues = new ArrayList<>();
                            for (int i = 0; i < recordColumnNames.size(); i++) {
                                String columnType = recordColumnTypes.get(i);

                                // Get TypeMirror for the inferred column type
                                TypeMirror targetType = getTypeMirrorForColumnType(columnType);

                                // Find column index in the current data table, which can write the column's name
                                // differently, e.g. "First Name" for "first name"
                                int columnIndex = recordMetadata.tableIndexOf(i, columnNames);
                                if (columnIndex >= 0 && columnIndex < cells.size()) {
                                    String cellValue = cells.get(columnIndex).getValue().trim();
                                    ValueExpression parentStepReference = parentStepReferenceExpression(cellValue);
                                    // Empty cell values should be treated as null
                                    if (cellValue.isEmpty()) {
                                        transformedValues.add("null");
                                    } else if (NullAndEmptyCells.literalOf(cellValue) != null) {
                                        // null, "" and "null" are passed as written, whatever the column's type
                                        transformedValues.add(NullAndEmptyCells.literalOf(cellValue));
                                    } else if (parentStepReference != null) {
                                        transformedValues.add(constructorArgumentPlaceholderFor(parentStepReference, formatArgsList,
                                                    argumentIndent));
                                    } else {
                                        String transformedValue = transformCellValueWithPlaceholders(
                                                cellValue, scenarioParameterNames, testMethodParameterNames, scenarioParameterTypes, enumParameterTypes, targetType);
                                        // Apply type conversion for non-String types
                                        if (targetType != null) {
                                            transformedValue = applyTypeConversion(transformedValue, targetType, columnType);
                                        }
                                        transformedValues.add(transformedValue);
                                    }
                                } else {
                                    // Column not present in this data table, use null
                                    transformedValues.add("null");
                                }
                            }

                            // Multi-line format: each constructor argument on new line
                            for (int i = 0; i < transformedValues.size(); i++) {
                                if (i > 0) {
                                    parameterValuesSB.append(",");
                                }
                                parameterValuesSB.append(argumentIndent);
                                parameterValuesSB.append(transformedValues.get(i).replace("\n", argumentIndent));
                            }
                            // Close parenthesis on new line
                            parameterValuesSB.append(rowIndent).append(")");
                        }

                        if (declaredFieldNameByColumn != null) {
                            appendDeclaredFieldNames(parameterValuesSB, cells, declaredFieldNameByColumn);
                        }
                    }

                    if (!passOneRecord) {
                        parameterValuesSB.append("\n)");
                    }
                } else {
                    // A table with names but no records is passed as an empty List
                    parameterValuesSB.append("\n$T.of()");
                    formatArgsList.add(List.class);
                }
            }
        } else {
            // For other data table types, use helper methods
            // A composite sub-step's references to its parent step are replaced in the table text
            TextReplacements parentStepReplacements = parentStepReferences != null
                    ? parentStepReferences.textReplacementsFor(dataTableAsString)
                    : null;
            String tableText = parentStepReplacements != null ? parentStepReplacements.text() : dataTableAsString;
            parameterValuesSB.append(helperMethodName);
            parameterValuesSB.append("(");
            parameterValuesSB.append("\"\"\"\n");
            // escape $ for JavaPoet's format string
            parameterValuesSB.append(tableText.replace("$", "$$"));
            parameterValuesSB.append("\n\"\"\"");

            /**
             * in case we are processing a scenario with examples table i.e. Scenario Template type
             * then we need to replace any references to scenario parameters with reference value from the examples table
             */
            if (scenarioParameterNames != null && !scenarioParameterNames.isEmpty()) {
                // Only add replace calls for parameters that are actually present in the DataTable
                for (int i = 0; i < scenarioParameterNames.size(); i++) {
                    String scenarioParameterName = scenarioParameterNames.get(i);
                    // Check if this specific parameter appears in the DataTable
                    if (dataTableAsString.contains("<" + scenarioParameterName + ">")) {
                        String testMethodParameterName = testMethodParameterNames.get(i);
                        parameterValuesSB.append("\n.replace(");
                        parameterValuesSB.append("\"<" + scenarioParameterName + ">\"");
                        parameterValuesSB.append(", ");

                        // Check if parameter type is String, if not, call .toString()
                        if (scenarioParameterTypes != null && i < scenarioParameterTypes.size()) {
                            Class<?> paramType = scenarioParameterTypes.get(i);
                            if (paramType != String.class) {
                                parameterValuesSB.append(testMethodParameterName).append(textCall(paramType));
                            } else {
                                parameterValuesSB.append(testMethodParameterName);
                            }
                        } else {
                            parameterValuesSB.append(testMethodParameterName);
                        }

                        parameterValuesSB.append(")");
                    }
                }
            }

            appendParentStepReplacementCalls(parameterValuesSB, formatArgsList, parentStepReplacements);

            parameterValuesSB.append(")");

            // A step method taking one record gets the one map of the helper's list
            if (takesOneRecord && dataTableMsg.getRows().size() == 2) {
                parameterValuesSB.append(".get(0)");
            }
        }
    }

    /**
     * Returns the Java names of the fields of a row type of your own that a data table's columns fill, by the column's
     * index in the table, when the type implements DeclaredColumns, so that its rows name the fields their cells fill;
     * null otherwise. The names are those of the constructor parameters the table's names are matched to.
     */
    private Map<Integer, String> existingTypeFieldNameByColumn(TypeElement existingType,
                                                               ConstructorMappingUtils.MappingResult mapping,
                                                               List<String> columnNames) {
        if (existingType == null || !implementsDeclaredColumns(existingType)) {
            return null;
        }
        Map<Integer, String> fieldNameByColumn = new TreeMap<>();
        List<String> constructorParams = mapping.getConstructorParamNames();
        for (Map.Entry<Integer, String> param : mapping.getParamIndexToColumnName().entrySet()) {
            int columnIndex = RecordMetadata.indexOfSameField(columnNames, param.getValue());
            if (columnIndex >= 0 && param.getKey() < constructorParams.size()) {
                fieldNameByColumn.put(columnIndex, constructorParams.get(param.getKey()));
            }
        }
        return fieldNameByColumn;
    }

    /**
     * Returns the Java names of the fields of a generated row type that a data table's columns fill, by the column's
     * index in the table, with captureDeclaredDataTableColumns, so that its rows name the fields their cells fill;
     * null without the option.
     */
    private Map<Integer, String> generatedTypeFieldNameByColumn(RecordMetadata recordMetadata,
                                                                List<String> columnNames) {
        if (!options.isCaptureDeclaredDataTableColumns()) {
            return null;
        }
        Map<Integer, String> fieldNameByColumn = new TreeMap<>();
        List<String> recordColumnNames = recordMetadata.getColumnNames();
        for (int i = 0; i < recordColumnNames.size(); i++) {
            int columnIndex = recordMetadata.tableIndexOf(i, columnNames);
            if (columnIndex >= 0) {
                fieldNameByColumn.put(columnIndex,
                        RecordGenerator.componentName(recordMetadata, recordColumnNames.get(i)));
            }
        }
        return fieldNameByColumn;
    }

    /**
     * Whether a row type of your own implements DeclaredColumns, directly or through a supertype.
     */
    private boolean implementsDeclaredColumns(TypeElement type) {
        TypeElement declaredColumns = processingEnv.getElementUtils()
                .getTypeElement(DeclaredColumns.class.getCanonicalName());
        if (declaredColumns == null) {
            return false;
        }
        Types types = processingEnv.getTypeUtils();
        return types.isAssignable(types.erasure(type.asType()), types.erasure(declaredColumns.asType()));
    }

    /**
     * Appends the call naming the fields a row's cells fill, in the order of the table's columns, after the row's
     * constructor call: a filled cell declares its field, whatever it is filled with, and a blank one doesn't.
     */
    private static void appendDeclaredFieldNames(StringBuilder parameterValuesSB, List<TableCell> cells,
                                                 Map<Integer, String> declaredFieldNameByColumn) {
        List<String> names = new ArrayList<>();
        for (Map.Entry<Integer, String> column : declaredFieldNameByColumn.entrySet()) {
            int columnIndex = column.getKey();
            if (columnIndex < cells.size() && !cells.get(columnIndex).getValue().trim().isEmpty()) {
                names.add("\"" + escapeForJavaStringLiteral(column.getValue()) + "\"");
            }
        }
        parameterValuesSB.append(".declaredFieldNames(").append(String.join(", ", names)).append(")");
    }

    /**
     * Appends the calls that replace a composite sub-step's references to its parent step in a DocString or a data
     * table passed as text, after its text block; appends nothing when there are none.
     */
    private static void appendParentStepReplacementCalls(StringBuilder parameterValuesSB, List<Object> formatArgsList,
                                                         TextReplacements replacements) {
        if (replacements != null && !replacements.replacementCalls().isEmpty()) {
            parameterValuesSB.append("$L");
            formatArgsList.add(replacements.replacementCalls());
        }
    }

    /**
     * Returns the call that converts an Examples column's value for a parameter of a step method in the base class,
     * with %s for the value, or null when none is needed:
     * - a column typed BigDecimal goes to a double as its double value
     * - a column widened to String, by another step method it fills or by a text keeping its numbers as written, goes
     *   to a number type parsed, when its own values fit the type, as in {@link #numberParseCall}; a value written with
     *   leading zeros isn't a number, so it is passed as a String and fails to compile
     */
    private String examplesValueConversion(Step step, String placeholder, Class<?> columnType, TypeMirror parameterType) {
        if (columnType == BigDecimal.class) {
            String decimalValueCall = decimalValueCall(parameterType);
            return decimalValueCall.isEmpty() ? null : "%s" + decimalValueCall;
        }
        if (columnType != String.class || placeholder.length() < 3) {
            return null;
        }
        List<Class<?>> ownType = preComputedStepTypes.get(CompositeStepTypeResolver.examplesColumnOwnTypeKey(step,
                placeholder.substring(1, placeholder.length() - 1)));
        return ownType != null ? numberParseCall(parameterType, ownType.get(0)) : null;
    }

    /**
     * Returns the call, with %s for the value, that parses a String holding numbers of the given type for a number
     * parameter of a step method in the base class, or null when the parameter can't hold them: an int takes
     * Integers, a long Integers and Longs, and a double or float any number.
     */
    private static String numberParseCall(TypeMirror parameterType, Class<?> numberType) {
        boolean whole = numberType == Integer.class || numberType == Long.class;
        boolean number = whole || numberType == Double.class || numberType == Float.class
                || numberType == BigDecimal.class;
        String typeName = parameterType.toString();
        TypeKind kind = parameterType.getKind();
        if ((kind == TypeKind.INT || "java.lang.Integer".equals(typeName)) && numberType == Integer.class) {
            return "Integer.parseInt(%s)";
        }
        if ((kind == TypeKind.LONG || "java.lang.Long".equals(typeName)) && whole) {
            return "Long.parseLong(%s)";
        }
        if ((kind == TypeKind.DOUBLE || "java.lang.Double".equals(typeName)) && number) {
            return "Double.parseDouble(%s)";
        }
        if ((kind == TypeKind.FLOAT || "java.lang.Float".equals(typeName)) && number) {
            return "Float.parseFloat(%s)";
        }
        return null;
    }

    /**
     * Returns the call that writes a value of an Examples column into a text: .toPlainString() for a BigDecimal, which
     * keeps the value as written, and .toString() for other types.
     */
    private static String textCall(Class<?> type) {
        return type == BigDecimal.class ? ".toPlainString()" : ".toString()";
    }

    /**
     * Returns the call that gives a BigDecimal as the floating point type a step method's parameter takes, or nothing
     * for other parameter types.
     */
    private static String decimalValueCall(TypeMirror parameterType) {
        return switch (parameterType.getKind()) {
            case DOUBLE -> ".doubleValue()";
            case FLOAT -> ".floatValue()";
            default -> switch (parameterType.toString()) {
                case "java.lang.Double" -> ".doubleValue()";
                case "java.lang.Float" -> ".floatValue()";
                default -> "";
            };
        };
    }

    /**
     * Returns the Java expression for a value of a composite sub-step that holds references to its parent step, or null
     * when the step isn't a sub-step or the value holds no references.
     */
    private ValueExpression parentStepReferenceExpression(String value) {
        return parentStepReferences != null ? parentStepReferences.expressionFor(value) : null;
    }

    /**
     * Returns the format string placeholder for a value expression of a composite sub-step, adding the expression to
     * the format arguments.
     */
    private static String placeholderFor(ValueExpression expression, List<Object> formatArgsList) {
        formatArgsList.add(expression.code());
        return "$L";
    }

    /**
     * Returns the format string placeholder for a value expression of a composite sub-step placed in a constructor
     * argument of a data table row, with the expression's further lines, the calls replacing its references, indented
     * like the argument.
     */
    private static String constructorArgumentPlaceholderFor(ValueExpression expression, List<Object> formatArgsList,
                                                            String argumentIndent) {
        formatArgsList.add(expression.code().toString().replace("\n", argumentIndent));
        return "$L";
    }

    private String getScenarioParameter(
            String parameterValue, List<String> scenarioParameterNames,
            List<String> testMethodParameterNames
    ) {

        if (scenarioParameterNames == null || scenarioParameterNames.isEmpty()) {
            return null; // no scenario parameters defined
        }

        if (parameterValue.startsWith("<") && parameterValue.endsWith(">") && parameterValue.length() > 2) {

            String valueWithoutBrackets = parameterValue.substring(1, parameterValue.length() - 1);
            int indexOfParameterName = scenarioParameterNames.indexOf(valueWithoutBrackets);
            if (indexOfParameterName > -1) {
                return testMethodParameterNames.get(indexOfParameterName);
            }
        }

        return null; // not a scenario parameter
    }

    /**
     * Checks if a quoted parameter value contains embedded scenario outline placeholders
     * (e.g., "prefix &lt;value&gt; suffix") and builds a replace chain expression.
     * <p>
     * This follows the same pattern used by {@link #transformCellValueWithPlaceholders}
     * for DataTable cells with mixed content.
     *
     * @return a replace chain expression, or null if no embedded placeholders are found
     */
    private String resolveEmbeddedOutlinePlaceholders(
            String parameterValue, List<String> scenarioParameterNames,
            List<String> testMethodParameterNames,
            List<Class<?>> scenarioParameterTypes,
            Map<Integer, TypeMirror> enumParameterTypes
    ) {
        if (scenarioParameterNames == null || scenarioParameterNames.isEmpty()) {
            return null;
        }

        // Find all outline placeholders present in the parameter value
        List<Integer> presentPlaceholderIndices = new ArrayList<>();
        for (int i = 0; i < scenarioParameterNames.size(); i++) {
            String placeholder = "<" + scenarioParameterNames.get(i) + ">";
            if (parameterValue.contains(placeholder)) {
                presentPlaceholderIndices.add(i);
            }
        }

        if (presentPlaceholderIndices.isEmpty()) {
            return null;
        }

        // Build a replace chain: "prefix <value> suffix".replace("<value>", value). String.replace takes the
        // placeholder and the value as plain text, so brackets in a column name or a $ in a value stay as written
        StringBuilder result = new StringBuilder();
        result.append("\"").append(parameterValue.replace("$", "$$")).append("\"");

        for (int paramIndex : presentPlaceholderIndices) {
            String placeholder = "<" + scenarioParameterNames.get(paramIndex) + ">";
            String paramName = testMethodParameterNames.get(paramIndex);
            result.append("\n.replace(\"").append(placeholder).append("\", ");

            // For non-String types, call .toString() or .name() for enums
            boolean isEnum = enumParameterTypes != null && enumParameterTypes.containsKey(paramIndex);
            Class<?> paramType = (scenarioParameterTypes != null && paramIndex < scenarioParameterTypes.size())
                    ? scenarioParameterTypes.get(paramIndex) : String.class;

            if (isEnum) {
                result.append(paramName).append(".name()");
            } else if (paramType != String.class) {
                result.append(paramName).append(textCall(paramType));
            } else {
                result.append(paramName);
            }

            result.append(")");
        }

        return result.toString();
    }

    /**
     * Converts a parameter value to a typed literal based on the inferred type.
     *
     * @param value the parameter value (e.g., "42", "true", "A")
     * @param inferredType the inferred type (Boolean.class, Integer.class, Long.class, Double.class, Character.class, or String.class)
     * @return the typed literal (e.g., true, 42, 42L, 19.99, 'A', "text")
     */
    private String toLiteralForInferredType(String value, Class<?> inferredType) {
        // A whole number written with leading zeros is text, passed as written whatever the type: a number parameter
        // taking it fails to compile, rather than getting the number without its zeros
        if (ParameterConversionUtils.hasLeadingZeros(value)) {
            return "\"" + escapeForJavaStringLiteral(value) + "\"";
        }
        if (inferredType == Boolean.class) {
            return value.toLowerCase(); // "true" or "false"
        } else if (inferredType == Integer.class || inferredType == int.class) {
            return value; // No suffix needed for int
        } else if (inferredType == Long.class || inferredType == long.class) {
            return value + "L"; // Add L suffix for long
        } else if (inferredType == Float.class || inferredType == float.class) {
            return value + "F"; // Add F suffix for float
        } else if (inferredType == Double.class || inferredType == double.class) {
            // Check if the value already has a decimal point
            if (value.contains(".")) {
                return value; // No suffix needed for double with decimal
            } else {
                return value + ".0"; // Add .0 for whole numbers
            }
        } else if (inferredType == Byte.class || inferredType == byte.class) {
            return "(byte) " + value; // Cast for byte
        } else if (inferredType == Short.class || inferredType == short.class) {
            return "(short) " + value; // Cast for short
        } else if (inferredType == java.math.BigDecimal.class) {
            return "new BigDecimal(\"" + value + "\")";
        } else if (inferredType == java.math.BigInteger.class) {
            return "new BigInteger(\"" + value + "\")";
        } else if (inferredType == Character.class) {
            return "'" + value + "'"; // Single quotes for char
        } else {
            // String type: use quoted string
            // Escape backslashes and quotes for valid Java string literal,
            // and $ as $$ for JavaPoet's CodeBlock.of() which uses $ as format specifier
            return "\"" + escapeForJavaStringLiteral(value) + "\"";
        }
    }

    /**
     * Escapes a string for embedding inside a Java {@code "..."} string literal. Backslash and
     * double-quote get the standard backslash escape; literal newline / carriage-return / tab
     * become their {@code \n} / {@code \r} / {@code \t} escape sequences (required when this
     * helper is used to build chunked plain-literal emissions of multi-line content, e.g. an
     * oversized DocString that has been split into chunks). The JavaPoet format-string sigil
     * {@code $} is doubled to {@code $$} so JavaPoet emits a single literal {@code $}.
     */
    private static String escapeForJavaStringLiteral(String value) {
        StringBuilder sb = new StringBuilder(value.length() + 8);
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '\\': sb.append("\\\\"); break;
                case '"': sb.append("\\\""); break;
                case '\n': sb.append("\\n"); break;
                case '\r': sb.append("\\r"); break;
                case '\t': sb.append("\\t"); break;
                case '$': sb.append("$$"); break;
                default: sb.append(c);
            }
        }
        return sb.toString();
    }

    /**
     * Applies type conversion to a transformed cell value based on the target constructor parameter type.
     * Handles primitives (int, long, double, boolean), wrapper types (Integer, Long, Double, Boolean),
     * and enum types (with static import registration).
     * <p>
     * For values with .replace() calls (i.e., Scenario Outline placeholders with mixed content),
     * returns the expression as-is without any type conversion. This produces a String value which
     * will cause compilation errors if the target type is not String-compatible, ensuring compile-time
     * type safety.
     *
     * @param value the transformed cell value (typically a quoted string like "30" or a replace expression)
     * @param targetType the target constructor parameter type
     * @return the converted value literal (e.g., 30 for int, 30L for long, AVAILABLE for enum)
     */
    private String applyTypeConversion(String value, TypeMirror targetType) {
        return applyTypeConversion(value, targetType, null);
    }

    /**
     * Whether a transformed cell value is a quoted text with {@code .replace(...)} calls for its placeholders, as
     * {@link #transformCellValueWithPlaceholders} builds it: it starts with a quote but ends with a call.
     */
    private static boolean isSubstitutedText(String value) {
        return value.startsWith("\"") && !value.endsWith("\"");
    }

    private String applyTypeConversion(String value, TypeMirror targetType, String inferredColumnTypeName) {
        // A cell with placeholders inside other text, "Hello <name>!".replace("<name>", name), is a String: it is
        // passed as it is, so the compiler reports a target type a String doesn't fit (int, boolean, an enum, etc.).
        // Told by its shape, as a quoted value ends with its quote: the cell's own text can hold ".replace(" too.
        if (isSubstitutedText(value)) {
            return value;
        }

        // If not a quoted string (e.g., a parameter reference), don't convert
        if (!value.startsWith("\"")) {
            return value;
        }

        // Extract the string content (remove surrounding quotes)
        String stringValue = value.substring(1, value.length() - 1);

        boolean isEnumType = ParameterConversionUtils.isEnumType(targetType);

        // Handle enum types with qualified constants option
        if (isEnumType && options.isUseQualifiedEnumConstants()) {
            String resolvedConstant = ParameterConversionUtils.resolveEnumConstantName(stringValue, targetType);
            if (resolvedConstant != null) {
                // Use qualified enum literal (e.g., Status.AVAILABLE)
                String literal = ParameterConversionUtils.toQualifiedEnumLiteral(stringValue, targetType);
                // Register enum type for regular import (only if external)
                if (enumImportCollector != null && isEnumExternal(targetType)) {
                    String enumQualifiedName = ParameterConversionUtils.getEnumQualifiedName(targetType);
                    enumImportCollector.registerEnumType(enumQualifiedName);
                }
                return literal;
            }
            return value;
        }

        // Apply type conversion using ParameterConversionUtils
        String literal = ParameterConversionUtils.toLiteral(stringValue, targetType);

        // If the literal is different from the original quoted string, we converted successfully
        if (!literal.equals(value)) {
            // Register enum constant for static import if this is an enum type
            if (isEnumType && enumImportCollector != null) {
                String enumQualifiedName = ParameterConversionUtils.getEnumQualifiedName(targetType);
                enumImportCollector.registerEnumConstant(enumQualifiedName, literal);
            }
            // The literal is written as new BigDecimal(...) or new BigInteger(...), which needs its import
            registerBigNumberImportIfNeeded(targetType);
            return literal;
        }

        // Try domain value object factory method resolution for non-enum declared types
        String factoryCall = resolveDomainValueObjectFactoryCall(stringValue, targetType, inferredColumnTypeName);
        if (factoryCall != null) {
            return factoryCall;
        }

        // Return original if no conversion was applied
        return value;
    }

    /**
     * Whether the text ends with an odd number of backslashes, so that in a Java text block its last backslash escapes
     * the line break after it.
     */
    private static boolean endsWithUnpairedBackslash(String text) {
        int count = 0;
        for (int i = text.length() - 1; i >= 0 && text.charAt(i) == '\\'; i--) {
            count++;
        }
        return count % 2 == 1;
    }

    /**
     * Registers the import for {@code BigDecimal} or {@code BigInteger} when the target type is one of them:
     * {@link ParameterConversionUtils#toLiteral} writes their values as {@code new BigDecimal("...")} or
     * {@code new BigInteger("...")}, by simple name.
     */
    private void registerBigNumberImportIfNeeded(TypeMirror targetType) {
        if (enumImportCollector == null) {
            return;
        }
        String typeName = targetType.toString();
        if ("java.math.BigDecimal".equals(typeName) || "java.math.BigInteger".equals(typeName)) {
            enumImportCollector.registerAdditionalImport(typeName);
        }
    }

    private String inferredColumnTypeNameForClass(Class<?> inferredType) {
        if (inferredType == null) {
            return null;
        }
        if (inferredType == Boolean.class || inferredType == boolean.class) {
            return "Boolean";
        }
        if (inferredType == Integer.class || inferredType == int.class) {
            return "Integer";
        }
        if (inferredType == Long.class || inferredType == long.class) {
            return "Long";
        }
        if (inferredType == BigDecimal.class) {
            return "BigDecimal";
        }
        if (inferredType == Double.class || inferredType == double.class
                || inferredType == Float.class || inferredType == float.class) {
            return "Double";
        }
        if (inferredType == Character.class || inferredType == char.class) {
            return "Character";
        }
        if (inferredType == String.class) {
            return "String";
        }
        return null;
    }

    private String lookupInferredColumnType(RecordMetadata recordMetadata, String columnName) {
        if (recordMetadata == null || columnName == null) {
            return null;
        }
        int idx = recordMetadata.indexOfColumn(columnName);
        if (idx < 0 || idx >= recordMetadata.getColumnTypes().size()) {
            return null;
        }
        return recordMetadata.getColumnTypes().get(idx);
    }

    /**
     * Attempts to wrap the given cell value in a static factory method call on {@code targetType}
     * when the target is a non-enum declared domain value object type (e.g., {@code Money}).
     *
     * @param stringValue            the raw cell value (without surrounding quotes)
     * @param targetType             the declared parameter class field type
     * @param inferredColumnTypeName the inferred Gherkin column type (e.g., "Double"), or {@code null}
     * @return the factory call expression (e.g., {@code Money.of(60.00)}), or {@code null} when no
     * suitable factory method is found or the resolution is ambiguous
     */
    private String resolveDomainValueObjectFactoryCall(String stringValue, TypeMirror targetType,
                                                       String inferredColumnTypeName) {
        DomainValueObjectFactoryResolver.Resolution resolution = DomainValueObjectFactoryResolver.resolve(targetType,
                inferredColumnTypeName, getOptions().isAlwaysUseBigDecimal());
        if (resolution == null) {
            return null;
        }
        TypeElement typeElement = (TypeElement) ((DeclaredType) targetType).asElement();
        String renderedArg = ParameterConversionUtils.toLiteral(stringValue, resolution.paramType());
        // The argument is written as new BigDecimal(...), which needs its import
        if (enumImportCollector != null && "java.math.BigDecimal".equals(resolution.paramType().toString())) {
            enumImportCollector.registerAdditionalImport("java.math.BigDecimal");
        }
        registerDomainTypeImportIfNeeded(typeElement);
        return typeElement.getSimpleName().toString()
                + "."
                + resolution.factory().getSimpleName().toString()
                + "(" + renderedArg + ")";
    }

    /**
     * Registers an import for the given domain type unless it is already accessible by simple name
     * from the generated test class: nested in the base class hierarchy, or a top-level type in
     * the same package as the base class.
     */
    private void registerDomainTypeImportIfNeeded(TypeElement typeElement) {
        if (enumImportCollector == null) {
            return;
        }
        if (baseType != null && isNestedInBaseHierarchy(typeElement)) {
            return;
        }
        if (isTopLevelInSamePackageAsBase(typeElement)) {
            return;
        }
        String qualifiedName = typeElement.getQualifiedName().toString();
        enumImportCollector.registerAdditionalImport(qualifiedName);
    }

    private boolean isNestedInBaseHierarchy(TypeElement typeElement) {
        String qualifiedName = typeElement.getQualifiedName().toString();
        String baseQualifiedName = baseType.getQualifiedName().toString();
        if (qualifiedName.startsWith(baseQualifiedName + ".")) {
            return true;
        }
        TypeMirror superclass = baseType.getSuperclass();
        while (superclass != null && superclass.getKind() == javax.lang.model.type.TypeKind.DECLARED) {
            DeclaredType declaredSuperclass = (DeclaredType) superclass;
            TypeElement superclassElement = (TypeElement) declaredSuperclass.asElement();
            String superQualifiedName = superclassElement.getQualifiedName().toString();
            if (qualifiedName.startsWith(superQualifiedName + ".")) {
                return true;
            }
            superclass = superclassElement.getSuperclass();
        }
        return false;
    }

    private boolean isTopLevelInSamePackageAsBase(TypeElement typeElement) {
        if (baseType == null) {
            return false;
        }
        Element enclosing = typeElement.getEnclosingElement();
        if (!(enclosing instanceof PackageElement packageElement)) {
            return false;
        }
        String typePackage = packageElement.getQualifiedName().toString();
        String basePackage = processingEnv.getElementUtils().getPackageOf(baseType).getQualifiedName().toString();
        return typePackage.equals(basePackage);
    }

    /**
     * Checks if the source type (test method parameter) matches the target type (constructor parameter).
     * This is used to determine if type conversion is needed when passing parameters directly.
     *
     * @param sourceType the source type from the test method parameter
     * @param targetType the target type for the constructor parameter
     * @param enumParameterTypes map of parameter indices to enum types
     * @param paramIndex the parameter index
     * @return true if types match and no conversion is needed, false otherwise
     */
    private boolean checkTypesMatch(Class<?> sourceType, TypeMirror targetType,
                                     Map<Integer, TypeMirror> enumParameterTypes, int paramIndex) {
        String targetTypeName = targetType.toString();
        boolean sourceIsEnum = enumParameterTypes != null && enumParameterTypes.containsKey(paramIndex);

        // If source is enum, check if target is the same enum type
        if (sourceIsEnum) {
            TypeMirror sourceEnumType = enumParameterTypes.get(paramIndex);
            return sourceEnumType.toString().equals(targetTypeName);
        }

        // Check if source class name matches target type name
        String sourceTypeName = sourceType.getName();

        // Direct match
        if (sourceTypeName.equals(targetTypeName)) {
            return true;
        }

        // Handle primitive to wrapper matching (e.g., int vs java.lang.Integer)
        if (targetType.getKind().isPrimitive()) {
            javax.lang.model.type.TypeKind targetKind = targetType.getKind();
            if (targetKind == javax.lang.model.type.TypeKind.INT && sourceTypeName.equals("java.lang.Integer")) {
                return true;
            }
            if (targetKind == javax.lang.model.type.TypeKind.LONG && sourceTypeName.equals("java.lang.Long")) {
                return true;
            }
            if (targetKind == javax.lang.model.type.TypeKind.DOUBLE && sourceTypeName.equals("java.lang.Double")) {
                return true;
            }
            if (targetKind == javax.lang.model.type.TypeKind.BOOLEAN && sourceTypeName.equals("java.lang.Boolean")) {
                return true;
            }
        }

        // Handle wrapper to primitive matching (e.g., java.lang.Integer vs int)
        if (sourceTypeName.equals("java.lang.Integer") && targetTypeName.equals("int")) {
            return true;
        }
        if (sourceTypeName.equals("java.lang.Long") && targetTypeName.equals("long")) {
            return true;
        }
        if (sourceTypeName.equals("java.lang.Double") && targetTypeName.equals("double")) {
            return true;
        }
        if (sourceTypeName.equals("java.lang.Boolean") && targetTypeName.equals("boolean")) {
            return true;
        }

        return false;
    }

    /**
     * Transforms a data table cell value by substituting placeholders with replace chains.
     * <p>
     * This method handles three cases:
     * <ul>
     *   <li>Cell is exactly a single placeholder (e.g., {@code <name>}): returns the parameter directly
     *       (e.g., {@code name})</li>
     *   <li>Cell contains mixed content or multiple placeholders (e.g., {@code Hello <name>!}): returns a replace chain
     *       (e.g., {@code "Hello <name>!".replace("<name>", name)})</li>
     *   <li>No placeholders (e.g., {@code literal}): returns the quoted string (e.g., {@code "literal"})</li>
     * </ul>
     *
     * @param cellValue              the cell value from the data table
     * @param scenarioParameterNames the list of placeholder names from the Examples table
     * @param testMethodParameterNames the list of corresponding Java parameter names
     * @param scenarioParameterTypes the list of parameter types (may be null)
     * @return the transformed expression suitable for code generation
     */
    private String transformCellValueWithPlaceholders(
            String cellValue,
            List<String> scenarioParameterNames,
            List<String> testMethodParameterNames,
            List<Class<?>> scenarioParameterTypes,
            Map<Integer, TypeMirror> enumParameterTypes,
            TypeMirror targetType
    ) {
        // If no scenario parameters are defined, just quote the value
        if (scenarioParameterNames == null || scenarioParameterNames.isEmpty()) {
            return "\"" + cellValue + "\"";
        }

        // Find all placeholders that are present in the cell value
        List<Integer> presentPlaceholderIndices = new ArrayList<>();
        for (int i = 0; i < scenarioParameterNames.size(); i++) {
            String placeholder = "<" + scenarioParameterNames.get(i) + ">";
            if (cellValue.contains(placeholder)) {
                presentPlaceholderIndices.add(i);
            }
        }

        // If no placeholders, just quote the value
        if (presentPlaceholderIndices.isEmpty()) {
            return "\"" + cellValue + "\"";
        }

        // Special case: if the cell value is exactly a single placeholder, return the parameter directly
        if (presentPlaceholderIndices.size() == 1) {
            int paramIndex = presentPlaceholderIndices.get(0);
            String placeholder = "<" + scenarioParameterNames.get(paramIndex) + ">";
            if (cellValue.equals(placeholder)) {
                String paramName = testMethodParameterNames.get(paramIndex);

                // No automatic type conversion - return parameter as-is
                // If types don't match, let the compiler catch it at compile-time
                return paramName;
            }
        }

        // Build a replace chain expression for mixed content or multiple placeholders
        // Start with the quoted cell value, then chain replace calls for each placeholder
        StringBuilder result = new StringBuilder();
        result.append("\"").append(cellValue).append("\"");

        for (int paramIndex : presentPlaceholderIndices) {
            String placeholder = "<" + scenarioParameterNames.get(paramIndex) + ">";
            String paramName = testMethodParameterNames.get(paramIndex);
            result.append("\n.replace(\"").append(placeholder).append("\", ");

            // Check if parameter type is String, if not, call .toString() or .name() for enums
            if (scenarioParameterTypes != null && paramIndex < scenarioParameterTypes.size()) {
                // Check if this parameter is an enum by looking it up in enumParameterTypes
                boolean isEnum = enumParameterTypes != null && enumParameterTypes.containsKey(paramIndex);

                Class<?> paramType = scenarioParameterTypes.get(paramIndex);
                if (paramType != String.class || isEnum) {
                    if (isEnum) {
                        result.append(paramName).append(".name()");
                    } else {
                        result.append(paramName).append(textCall(paramType));
                    }
                } else {
                    result.append(paramName);
                }
            } else {
                result.append(paramName);
            }

            result.append(")");
        }

        return result.toString();
    }

    private AnnotationSpec buildGWTAnnotation(
            String resolvedKeyword, String stepKeyword, String stepMethodName,
            MethodSignatureAttributes signatureAttributes) {

        List<String> parameterValues = signatureAttributes.parameterValues;

        AnnotationSpec.Builder annotationSpecBuilder;
        if (resolvedKeyword.equals("given")) {
            annotationSpecBuilder = AnnotationSpec.builder(Given.class);
        } else if (resolvedKeyword.equals("when")) {
            annotationSpecBuilder = AnnotationSpec.builder(When.class);
        } else if (resolvedKeyword.equals("then")) {
            annotationSpecBuilder = AnnotationSpec.builder(Then.class);
        } else {
            throw new ProcessingException(
                    "Step method name does not start with a valid keyword (Given, When, Then): "
                            + stepMethodName);
        }

        String stepPattern = signatureAttributes.stepPattern;

        String[] args = new String[parameterValues.size() + 1];
        for (int j = 0; j < parameterValues.size(); j++) {
            //            args[j] = "$p" + (j + 1);
            args[j] = "(?<p" + (j + 1) + ">.*)";
        }
        String stepPatternWithMarkers = replaceParameterMarkers(stepPattern, parameterValues.size());

        // the keyword is left out however many words it has; the words of the step text are joined by single spaces
        String[] stepTitleWords = StepKeywordUtils.textAfterKeyword(stepPatternWithMarkers, stepKeyword).split("\\s+");
        String stepAnnotationValueTrimmed = StringUtils.join(stepTitleWords, " ");

        // Escape regex special characters in literal text, but preserve $L placeholders
        stepAnnotationValueTrimmed = escapeRegexSpecialCharacters(stepAnnotationValueTrimmed);

        // Escape literal dollar signs that are not part of JavaPoet placeholders ($L)
        // In JavaPoet, $$ represents a literal $
        stepAnnotationValueTrimmed = stepAnnotationValueTrimmed.replaceAll("\\$(?!L)", "\\$\\$");

        // Escape literal double quotes for regex pattern
        stepAnnotationValueTrimmed = stepAnnotationValueTrimmed.replace("\"", "\\\"");

        // prepend '^' and append '$' to the annotation pattern value so that IDE plugins discover this step
        stepAnnotationValueTrimmed = "^" + stepAnnotationValueTrimmed + "$L";
        args[args.length - 1] = "$"; // for the '$' at the end of the pattern

        annotationSpecBuilder.addMember("value", "\"" + stepAnnotationValueTrimmed + "\"", (Object[]) args);
        AnnotationSpec annotationSpec = annotationSpecBuilder.build();

        return annotationSpec;
    }

    /**
     * Replaces every {@code $pN} parameter marker of a step pattern with JavaPoet's {@code $L} placeholder.
     * <p>
     * A marker is a parameter wherever it sits in the step text, so none of them may be skipped because of what
     * surrounds it: a marker touching punctuation ({@code $p1, aged $p2}, {@code the order is $p1.}) or another
     * marker ({@code the full name is $p1 $p2}) is replaced just like one with spaces on both sides. Leaving any
     * of them behind would give the annotation format string fewer placeholders than there are arguments, which
     * JavaPoet rejects with "unused arguments".
     *
     * @param stepPattern    the step pattern with {@code $pN} markers in place of the quoted parameter values
     * @param parameterCount the number of parameters extracted from the step
     * @return the step pattern with its parameter markers replaced by {@code $L} placeholders
     */
    private String replaceParameterMarkers(String stepPattern, int parameterCount) {

        Matcher matcher = PARAMETER_MARKER_PATTERN.matcher(stepPattern);

        StringBuilder result = new StringBuilder();
        while (matcher.find()) {
            int parameterIndex = Integer.parseInt(matcher.group("parameterIndex"));

            // Text that merely looks like a marker is left alone - only the markers this step actually has
            // parameters for become placeholders, so the placeholder count always matches the argument count.
            boolean isParameterMarker = parameterIndex >= 1 && parameterIndex <= parameterCount;

            String replacement = isParameterMarker ? "$L" : matcher.group();
            matcher.appendReplacement(result, Matcher.quoteReplacement(replacement));
        }
        matcher.appendTail(result);

        return result.toString();
    }

    /**
     * Escapes special regex characters in the step text while preserving $L placeholders for JavaPoet.
     * Special regex characters that need escaping: . ^ $ * + ? { } [ ] ( ) | \
     *
     * @param text the step text that may contain regex special characters
     * @return the text with regex special characters escaped
     */
    private String escapeRegexSpecialCharacters(String text) {
        // Characters that have special meaning in regex and need to be escaped with backslash
        // Note: We process the string character by character to preserve $L placeholders
        StringBuilder result = new StringBuilder();

        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);

            // Check if this is a $L placeholder (skip escaping)
            if (ch == '$' && i + 1 < text.length() && text.charAt(i + 1) == 'L') {
                result.append("$L");
                i++; // skip the 'L'
                continue;
            }

            // Escape regex special characters
            // Use double backslash (\\) so that the generated Java source code has proper escaping
            switch (ch) {
                case '.':
                case '^':
                case '$':
                case '*':
                case '+':
                case '?':
                case '{':
                case '}':
                case '[':
                case ']':
                case '(':
                case ')':
                case '|':
                case '\\':
                    result.append("\\\\").append(ch);
                    break;
                default:
                    result.append(ch);
                    break;
            }
        }

        return result.toString();
    }

    private MethodSignatureAttributes extractMethodSignature(
            String stepFirstLine,
            String stepKeyword,
            List<String> scenarioParameterNames,
            List<Class<?>> scenarioParameterTypes) {

        // Quoted values are parameters, and so are the Examples placeholders of a Scenario Outline and a sub-step's
        // references to its parent step outside them, numbered in the order they are written
        List<String> parameterValues = new ArrayList<>();
        String stepPattern = StepValues.extract(stepFirstLine, scenarioParameterNames, parentStepReferences != null,
                parameterValues);

        // Look up pre-computed widened types
        List<Class<?>> preComputed = preComputedStepTypes.get(stepPattern);

        String stepMethodName = MethodNamingUtils.getStepMethodName(stepPattern, stepKeyword, resolvedStepKeyword,
                getOptions().isUseStepKeywordInStepMethodName());
        // A step method that composite sub-steps call is typed across all its uses, whatever their keyword
        List<Class<?>> stepMethodTypes = preComputedStepTypes.get(
                CompositeStepTypeResolver.stepMethodTypesKey(stepMethodName, parameterValues.size()));
        List<Class<?>> parameterTypes = new ArrayList<>();
        for (int i = 0; i < parameterValues.size(); i++) {
            String paramValue = parameterValues.get(i);
            if (i < parameterTypeOverrides.size() && parameterTypeOverrides.get(i) != null) {
                // Use the type given for this value, e.g. of the parent step value a composite sub-step receives
                parameterTypes.add(parameterTypeOverrides.get(i));
            } else if (paramValue.startsWith("<") && paramValue.endsWith(">")) {
                // A scenario outline placeholder (e.g., "<age>")
                // Extract placeholder name without angle brackets
                String placeholderName = paramValue.substring(1, paramValue.length() - 1);

                // Look up the type from scenarioParameterTypes
                Class<?> paramType = String.class; // default
                if (scenarioParameterNames != null && scenarioParameterTypes != null) {
                    int index = scenarioParameterNames.indexOf(placeholderName);
                    if (index >= 0 && index < scenarioParameterTypes.size()) {
                        paramType = scenarioParameterTypes.get(index);
                    }
                }
                parameterTypes.add(paramType);
            } else if (stepMethodTypes != null && i < stepMethodTypes.size() && stepMethodTypes.get(i) != null) {
                parameterTypes.add(stepMethodTypes.get(i));
            } else if (preComputed != null && i < preComputed.size()) {
                // Use pre-computed widened type (considers all occurrences of this step)
                parameterTypes.add(preComputed.get(i));
            } else {
                // For simple quoted parameters, infer the type from the value
                Class<?> inferredType = ParameterConversionUtils.inferType(paramValue, getOptions().isAlwaysUseBigDecimal());
                parameterTypes.add(inferredType);
            }
        }

        MethodSignatureAttributes signatureAttributes = new MethodSignatureAttributes(
                stepPattern,
                stepMethodName,
                parameterValues,
                parameterTypes
        );
        return signatureAttributes;
    }

    /**
     * Information about an inherited List parameter type from a base class method.
     * Used when reusing an existing type from the base class hierarchy for data table handling.
     *
     * @param typeElement the TypeElement of the list's generic type argument (e.g., BaseUserParam)
     * @param constructorMapping the mapping from data table columns to constructor parameters
     * @param isCompatible true if all data table columns can be mapped to constructor parameters
     */
    record InheritedListTypeInfo(
            TypeElement typeElement,
            ConstructorMappingUtils.MappingResult constructorMapping,
            boolean isCompatible
    ) {
    }

    /**
     * Finds the inherited List parameter type from a matching base class method.
     * <p>
     * This method:
     * 1. Finds a matching base class method by name and parameter count
     * 2. Checks if the last parameter (DataTable position) is List&lt;T&gt;
     * 3. Extracts T and checks if its constructor accepts all data table columns
     *
     * @param stepMethodName the step method name to search for
     * @param parameterValues the parameter values from the step text
     * @param columnNames the data table column names
     * @return InheritedListTypeInfo if a matching method with List&lt;T&gt; parameter was found, null otherwise
     */
    InheritedListTypeInfo findInheritedListParameterType(
            String stepMethodName,
            List<String> parameterValues,
            List<String> columnNames) {

        // Find matching base method with DataTable/DocString parameter
        ElementMethodUtils.MethodSignature matchingMethod =
                findMatchingBaseMethod(stepMethodName, parameterValues, true);

        if (matchingMethod == null) {
            return null;
        }

        // Get the last parameter (DataTable position)
        int lastParamIndex = matchingMethod.getParameterCount() - 1;
        if (lastParamIndex < 0) {
            return null;
        }

        TypeMirror lastParamType = matchingMethod.getParameterType(lastParamIndex);

        // A step method taking one record has the row type itself as its data table parameter, which comes right
        // after the step's values; JUnit-resolved parameters may follow it
        TypeElement singleRecordType = parameterValues.size() < matchingMethod.getParameterCount()
                ? ElementMethodUtils.customObjectTypeOf(matchingMethod.getParameterType(parameterValues.size()))
                : null;
        if (singleRecordType != null) {
            return inheritedListTypeInfo(singleRecordType, columnNames);
        }

        // Check if it's List<CustomType>
        if (!ElementMethodUtils.isListOfCustomObjectType(lastParamType, processingEnv)) {
            return null;
        }

        // Extract the type argument
        TypeElement listTypeArg = ElementMethodUtils.extractListTypeArgument(lastParamType);
        if (listTypeArg == null) {
            return null;
        }

        return inheritedListTypeInfo(listTypeArg, columnNames);
    }

    /**
     * Checks whether the step method of a step with a data table takes the table's one record as one object rather
     * than a List. A step method in the base class decides by its last parameter, whatever the option says: one object
     * (a type with a field for each of the table's names, or a Map with LIST_OF_MAPS) or a List. One whose type lacks a
     * field for a name isn't used, so the step's own generated step method decides: with
     * singleRecordDataTableAsObject, it takes one record when every use of it holds one. The option has no effect with
     * CUCUMBER_DATA_TABLE.
     *
     * @param step the step with the data table
     * @param stepMethodName the name of the step's method
     * @param parameterValues the step's quoted values
     * @return true if the step method takes one record
     */
    private boolean takesOneRecord(Step step, String stepMethodName, List<String> parameterValues) {
        String dataTableType = options.getDataTableParameterType();
        boolean listOfMaps = LIST_OF_MAPS.name().equals(dataTableType);
        if (!listOfMaps && !"LIST_OF_OBJECT_PARAMS".equals(dataTableType)) {
            return false;
        }

        ElementMethodUtils.MethodSignature baseMethod = findMatchingBaseMethod(stepMethodName, parameterValues, true);
        if (baseMethod != null && baseMethod.getParameterCount() > parameterValues.size()) {
            TypeMirror dataTableParameter = baseMethod.getParameterType(parameterValues.size());
            if (listOfMaps && ElementMethodUtils.isMapType(dataTableParameter)) {
                return true;
            }
            TypeElement singleRecordType = listOfMaps ? null : ElementMethodUtils.customObjectTypeOf(dataTableParameter);
            if (singleRecordType == null) {
                // A List, or another type the step method in the base class takes its data table as
                return false;
            }
            List<String> columnNames = step.getDataTable().get().getRows().get(0).getCells().stream()
                    .map(cell -> cell.getValue().trim())
                    .toList();
            if (inheritedListTypeInfo(singleRecordType, columnNames).isCompatible()) {
                return true;
            }
        }

        return options.isSingleRecordDataTableAsObject()
                && preComputedStepTypes.containsKey(
                CompositeStepTypeResolver.singleRecordKey(stepMethodName, parameterValues.size()));
    }

    /**
     * Describes how a data table with the given columns is built with a row type from the base class hierarchy.
     *
     * @param listTypeArg the row type
     * @param columnNames the data table column names
     * @return the row type with the mapping of the data table columns to its constructor parameters
     */
    InheritedListTypeInfo inheritedListTypeInfo(TypeElement listTypeArg, List<String> columnNames) {
        // Find the all-args constructor
        ExecutableElement constructor = InnerTypeUtils.findAllArgsConstructor(listTypeArg);
        if (constructor == null) {
            return new InheritedListTypeInfo(listTypeArg, null, false);
        }

        // Get constructor parameter names
        List<String> constructorParams = InnerTypeUtils.getConstructorParameterNames(constructor, listTypeArg);

        // Try to map data table columns to constructor parameters
        ConstructorMappingUtils.MappingResult mapping =
                ConstructorMappingUtils.tryMapColumnsToConstructor(columnNames, constructorParams);

        return new InheritedListTypeInfo(listTypeArg, mapping, mapping.canMap());
    }

    /**
     * Checks if an enum type is external to the base class hierarchy.
     * An enum is considered external if it's not defined as a nested type in the base class or any of its ancestors.
     *
     * @param enumType the enum TypeMirror to check
     * @return true if the enum is external (needs import), false if it's internal (no import needed)
     */
    private boolean isEnumExternal(TypeMirror enumType) {
        if (baseType == null) {
            // If there's no base type, consider all enums as external
            return true;
        }

        String enumQualifiedName = ParameterConversionUtils.getEnumQualifiedName(enumType);

        // Check if the enum is nested in the base class
        String baseQualifiedName = baseType.getQualifiedName().toString();
        if (enumQualifiedName.startsWith(baseQualifiedName + ".")) {
            return false; // Enum is nested in base class
        }

        // Check if the enum is nested in any superclass
        TypeMirror superclass = baseType.getSuperclass();
        while (superclass != null && superclass.getKind() == javax.lang.model.type.TypeKind.DECLARED) {
            DeclaredType declaredSuperclass = (DeclaredType) superclass;
            TypeElement superclassElement = (TypeElement) declaredSuperclass.asElement();
            String superclassQualifiedName = superclassElement.getQualifiedName().toString();

            if (enumQualifiedName.startsWith(superclassQualifiedName + ".")) {
                return false; // Enum is nested in superclass
            }

            superclass = superclassElement.getSuperclass();
        }

        // Enum is not nested in base class or any superclass - it's external
        return true;
    }

    /**
     * Converts a column type string to the corresponding TypeMirror.
     * Supports Java wrapper types and String.
     *
     * @param columnType the column type string (e.g., "Boolean", "Integer", "String")
     * @return the corresponding TypeMirror
     */
    private TypeMirror getTypeMirrorForColumnType(String columnType) {
        String qualifiedTypeName = switch (columnType) {
            case "Boolean" -> "java.lang.Boolean";
            case "Integer" -> "java.lang.Integer";
            case "Long" -> "java.lang.Long";
            case "Double" -> "java.lang.Double";
            case "BigDecimal" -> "java.math.BigDecimal";
            case "Character" -> "java.lang.Character";
            default -> "java.lang.String";
        };

        TypeElement typeElement = processingEnv.getElementUtils().getTypeElement(qualifiedTypeName);
        return typeElement != null ? typeElement.asType() :
                processingEnv.getElementUtils().getTypeElement("java.lang.String").asType();
    }

    /**
     * Appends a chunked plain string-literal emission of {@code rawContent} into {@code sb}.
     * The content is split into chunks whose UTF-8 byte length is at most {@code maxBytes},
     * each emitted as a {@code "..."} literal with standard Java escaping. Chunks are passed
     * as separate arguments to {@code String.join("", ...)} so JavaPoet renders each on its
     * own continuation-indented line:
     * <pre>
     *
     *         String.join("",
     *                 "chunk1",
     *                 "chunk2"
     *         )
     * </pre>
     * Why {@code String.join} instead of the {@code +} operator: javac compile-time-folds
     * adjacent string-literal {@code +} expressions into a single constant-pool entry, which
     * would put the merged literal right back over the 65535-byte JVM hard cap and re-trigger
     * "constant string too long". {@code String.join("", ...)} defers concatenation to runtime,
     * keeping each chunk as its own constant-pool entry. The leading {@code \n} (the very
     * first character appended) puts {@code String.join} onto its own line, so the call shape
     * is uniform whether the chunked argument is the only argument or follows other arguments
     * (which already end with {@code ", "}).
     */
    private static void appendChunkedStringLiteral(StringBuilder sb, String rawContent, int maxBytes) {
        // Strip a trailing space left over from the inter-arg separator ", " (when this
        // chunked argument follows another parameter). Otherwise the newline that starts our
        // chunked emission would leave a dangling trailing space at the end of the previous
        // source line.
        if (sb.length() > 0 && sb.charAt(sb.length() - 1) == ' ') {
            sb.setLength(sb.length() - 1);
        }
        List<String> chunks = chunkByUtf8Bytes(rawContent, maxBytes);
        sb.append("\nString.join(\"\",");
        for (int i = 0; i < chunks.size(); i++) {
            // 8 manual spaces sit on top of JavaPoet's 8-space continuation indent, putting
            // each chunk literal one level deeper than the surrounding String.join(.
            sb.append("\n        \"");
            sb.append(escapeForJavaStringLiteral(chunks.get(i)));
            sb.append("\"");
            if (i < chunks.size() - 1) {
                sb.append(",");
            }
        }
        sb.append("\n)");
    }

    /**
     * Splits {@code content} into substrings whose UTF-8 byte length is at most {@code maxBytes}
     * each. Splits happen on Unicode code-point boundaries — high-surrogate / low-surrogate
     * pairs are always kept together — so the concatenation of the resulting chunks is
     * byte-identical to the original {@code content}.
     *
     * <p>Each chunk's byte length is bounded by {@code maxBytes}. Where a single code point's
     * UTF-8 length would push the current chunk over the cap, the chunk is closed BEFORE that
     * code point and a new chunk is started. As a degenerate case, if {@code maxBytes} is
     * smaller than the largest code point in {@code content}, that code point goes alone
     * into its own chunk (still violating the cap, but only the JVM can punish that — and
     * sensible cap values like the production default 65000 always exceed any one code point).
     */
    private static List<String> chunkByUtf8Bytes(String content, int maxBytes) {
        List<String> chunks = new ArrayList<>();
        int n = content.length();
        if (n == 0) {
            chunks.add("");
            return chunks;
        }
        int chunkStart = 0;
        int chunkBytes = 0;
        int i = 0;
        while (i < n) {
            int cp = content.codePointAt(i);
            int cpCharLen = Character.charCount(cp);
            int cpByteLen = utf8ByteLength(cp);
            if (chunkBytes > 0 && chunkBytes + cpByteLen > maxBytes) {
                chunks.add(content.substring(chunkStart, i));
                chunkStart = i;
                chunkBytes = 0;
            }
            chunkBytes += cpByteLen;
            i += cpCharLen;
        }
        chunks.add(content.substring(chunkStart, n));
        return chunks;
    }

    /** Returns the number of UTF-8 bytes needed to encode the given Unicode code point. */
    private static int utf8ByteLength(int codePoint) {
        if (codePoint < 0x80) return 1;
        if (codePoint < 0x800) return 2;
        if (codePoint < 0x10000) return 3;
        return 4;
    }

}