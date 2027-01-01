package dev.specbinder.processor;

import com.palantir.javapoet.*;
import dev.specbinder.annotations.Gherkin2JUnit;
import dev.specbinder.annotations.output.SourceFilePath;
import dev.specbinder.annotations.output.SourceTimestamp;
import dev.specbinder.annotations.output.SpecDisplayNameGenerator;
import dev.specbinder.processor.config.GeneratorOptions;
import dev.specbinder.processor.exception.ProcessingException;
import dev.specbinder.processor.gherkin.CompositeStepTypeResolver;
import dev.specbinder.processor.gherkin.FeatureFileParser;
import dev.specbinder.processor.gherkin.FeatureProcessor;
import dev.specbinder.processor.gherkin.utils.DataTableCollector;
import dev.specbinder.processor.gherkin.utils.EnumImportCollector;
import dev.specbinder.processor.gherkin.utils.RecordGenerator;
import dev.specbinder.processor.gherkin.utils.RecordMetadata;
import dev.specbinder.processor.support.LoggingSupport;
import dev.specbinder.processor.support.OptionsSupport;
import dev.specbinder.processor.utils.*;
import io.cucumber.messages.types.*;
import io.cucumber.messages.types.Tag;
import org.apache.commons.lang3.StringUtils;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;

import javax.annotation.processing.Generated;
import javax.annotation.processing.ProcessingEnvironment;
import javax.lang.model.element.*;
import javax.lang.model.type.TypeMirror;
import java.io.IOException;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static dev.specbinder.annotations.Gherkin2JUnitOptions.DATA_TABLE_PARAMETER_TYPE.LIST_OF_MAPS;

/**
 * Creates a JUnit test subclass for a given type element annotated with {@link Gherkin2JUnit}.
 */
class TestSubclassCreator implements LoggingSupport, OptionsSupport {

    /** The execution reporter the {@code enableExecutionReports} option registers on each generated class. */
    private static final ClassName EXECUTION_REPORTER = ClassName.get("dev.specbinder.reporter", "SpecBinderReporter");

    private final ProcessingEnvironment processingEnv;
    private final GeneratorOptions options;

    protected FeatureFileParser featureFileParser;

    /**
     * Constructor for TestSubclassCreator.
     *
     * @param generatorOptions the generator options to use for test generation
     * @param processingEnv    the processing environment used for annotation processing
     */
    public TestSubclassCreator(ProcessingEnvironment processingEnv, GeneratorOptions generatorOptions) {
        this.processingEnv = processingEnv;
        this.options = generatorOptions;

        featureFileParser = new FeatureFileParser(processingEnv);
    }

    public GeneratorOptions getOptions() {
        return options;
    }

    /**
     * Creates a JUnit test subclass for the given type element annotated with {@link Gherkin2JUnit}.
     *
     * @param annotatedClass  the type element to create a test subclass for
     * @param featureFilePath the feature file path
     * @return a {@link GeneratedFileResult} representing the generated test subclass
     * @throws IOException if an error occurs during file generation
     */
    public GeneratedFileResult createTestSubclass(TypeElement annotatedClass, String featureFilePath) throws IOException {
        return createTestSubclass(annotatedClass, featureFilePath, false);
    }

    /**
     * Creates a JUnit test subclass for the given type element annotated with {@link Gherkin2JUnit}.
     *
     * @param annotatedClass           the type element to create a test subclass for
     * @param featureFilePath          the feature file path
     * @param deriveClassNameFromFile  if true, derives the generated class name from the feature file name;
     *                                 if false, derives it from the annotated class name
     * @return a {@link GeneratedFileResult} representing the generated test subclass
     * @throws IOException if an error occurs during file generation
     */
    public GeneratedFileResult createTestSubclass(TypeElement annotatedClass, String featureFilePath, boolean deriveClassNameFromFile) throws IOException {
        String suffixToApply;
        if (!options.isShouldBeAbstract()) {
            suffixToApply = options.getClassSuffixIfConcrete();
        } else {
            suffixToApply = options.getClassSuffixIfAbstract();
        }
        String generatedClassName;
        String featureFilePathForParsing;

        if (deriveClassNameFromFile) {
            // Pattern-matched files: derive class name from feature file name
            String featureFileName = extractFeatureFileName(featureFilePath);
            generatedClassName = featureFileName + suffixToApply;
            // Use the feature file path as-is (no default derivation)
            featureFilePathForParsing = featureFilePath;
        } else {
            // Single file: derive class name from annotated class name
            String annotatedClassName = annotatedClass.getSimpleName().toString();
            generatedClassName = annotatedClassName + suffixToApply;
            // Allow default path derivation if path is blank
            featureFilePathForParsing = determineFeatureFilePath(featureFilePath, annotatedClass);
        }

        return createTestSubclassInternal(annotatedClass, featureFilePathForParsing, featureFilePath, generatedClassName);
    }

    /**
     * Internal method that contains the common logic for creating a test subclass.
     *
     * @param annotatedClass           the type element to create a test subclass for
     * @param featureFilePathForParsing the path to use for parsing the feature file
     * @param featureFilePathForAnnotation the path to use in the @SourceFilePath annotation
     * @param generatedClassName       the name for the generated class (without package)
     * @return a {@link GeneratedFileResult} representing the generated test subclass
     * @throws IOException if an error occurs during file generation
     */
    private GeneratedFileResult createTestSubclassInternal(
            TypeElement annotatedClass,
            String featureFilePathForParsing,
            String featureFilePathForAnnotation,
            String generatedClassName) throws IOException {

        String packageName = extractPackageNameFromFeaturePath(featureFilePathForParsing);
        String annotatedClassName = annotatedClass.getSimpleName().toString();

        // When skipUnchangedSpecs is enabled, compute the newest last-modified time across the spec file,
        // the marker class, and the marker's hierarchy. If a previously generated class recorded the same
        // value, none of the inputs have advanced past it, so regeneration is skipped (return null — the
        // caller then leaves the existing class untouched). Computed before parsing so an unchanged spec
        // pays no parse cost. The value is also stamped onto the class below so later runs can compare.
        long inputsTimestamp = 0L;
        if (options.isSkipUnchangedSpecs()) {
            SpecTimestampSupport timestampSupport = new SpecTimestampSupport(processingEnv);
            inputsTimestamp = timestampSupport.computeNewestInputTimestamp(annotatedClass, featureFilePathForParsing);
            String fullyQualifiedName = packageName.isEmpty()
                    ? generatedClassName
                    : packageName + "." + generatedClassName;
            OptionalLong recorded = timestampSupport.readRecordedTimestamp(fullyQualifiedName);
            if (inputsTimestamp > 0 && recorded.isPresent() && recorded.getAsLong() == inputsTimestamp) {
                logDebug("Skipping regeneration of " + fullyQualifiedName
                        + " — generation inputs unchanged (newest last-modified " + inputsTimestamp + ")");
                return null;
            }
        }

        // Parse the feature file — one Feature per spec; a file holding several specs generates one nested
        // class per spec, so the single-spec `feature` is null in that case
        List<Feature> specs = featureFileParser.parseUsingPath(featureFilePathForParsing, options);
        // the layout follows how many specs the file holds, whether or not a skip tag leaves some of them out
        boolean multiSpec = specs.size() > 1;

        // Everything below works from the part of each spec that generates code: a spec carrying a skip tag is left
        // out, as are the skip-tagged Rules and Scenarios of the others, so numbering and empty-element checks count
        // only what is generated. When every spec is skipped there is no generated class at all — return null so the
        // caller skips writing (and name registration) entirely.
        List<Feature> generatedSpecs = specs.stream()
                .filter(spec -> !SkipTagFilter.isSkipped(spec, options.getSkipGenerationForTags()))
                .map(spec -> SkipTagFilter.generatedPartOf(spec, options.getSkipGenerationForTags()))
                .toList();
        if (generatedSpecs.isEmpty()) {
            return null;
        }
        Feature feature = multiSpec ? null : generatedSpecs.get(0);

        // Build the class
        TypeMirror asTypeMirror = annotatedClass.asType();
        TypeSpec.Builder classBuilder = TypeSpec
                .classBuilder(generatedClassName)
                .superclass(asTypeMirror)
                .addModifiers(Modifier.PUBLIC);

        if (options.isShouldBeAbstract()) {
            classBuilder.addModifiers(Modifier.ABSTRACT);
        }

        // Create enum import collector for static imports (outside if block so it's accessible later)
        EnumImportCollector enumImportCollector = new EnumImportCollector();

        // Prefix errors in the spec content with the path of the spec file they come from; parse errors are
        // left as they are, since the parser already names the file
        try {
            // Add feature documentation and process feature content
            // Pass 1: Collect data table metadata for LIST_OF_OBJECT_PARAMS option
            DataTableCollector dataTableCollector = null;
            if ("LIST_OF_OBJECT_PARAMS".equals(options.getDataTableParameterType())) {
                dataTableCollector = new DataTableCollector(options.isAlwaysUseBigDecimal());
                // The cells of composite steps can have types known from their parent step or sub-steps
                CompositeStepTypeResolver compositeStepTypes = null;
                if (options.isEnableCompositeSteps()) {
                    compositeStepTypes = new CompositeStepTypeResolver(processingEnv, options, annotatedClass);
                    compositeStepTypes.resolveFeatures(generatedSpecs);
                }
                for (Feature spec : generatedSpecs) {
                    collectDataTableMetadata(spec, dataTableCollector, compositeStepTypes);
                }
            }

            // Pass 1.5: Check for existing inner types in hierarchy
            if (dataTableCollector != null && dataTableCollector.hasDataTables()) {
                for (RecordMetadata metadata : dataTableCollector.getRecordMetadataMap().values()) {
                    String recordName = metadata.getRecordName();

                    // Try to find existing inner type in base class hierarchy
                    TypeElement existingType = InnerTypeUtils.findInnerTypeInHierarchy(
                            annotatedClass, recordName, processingEnv);

                    if (existingType != null) {
                        logDebug("Found existing inner type in hierarchy: " + recordName);

                        // Check if it has an all-args constructor
                        ExecutableElement constructor = InnerTypeUtils.findAllArgsConstructor(existingType);

                        if (constructor != null) {
                            // Extract constructor parameter names in order
                            List<String> constructorParams = InnerTypeUtils.getConstructorParameterNames(
                                    constructor, existingType);

                            // Try to map data table columns to constructor parameters
                            ConstructorMappingUtils.MappingResult mapping =
                                    ConstructorMappingUtils.tryMapColumnsToConstructor(
                                            metadata.getColumnNames(), constructorParams);

                            if (mapping.canMap()) {
                                // Success! Can reuse existing type
                                metadata.setExistingType(existingType, mapping);
                                logDebug("Reusing existing inner type: " + recordName);
                            } else {
                                logDebug("Cannot reuse " + recordName +
                                        " - not all data table columns can be mapped to constructor parameters");
                            }
                        } else {
                            logDebug("Cannot reuse " + recordName +
                                    " - no all-args constructor found");
                        }
                    }
                }
            }

            // Pass 2: Process feature and generate code
            FeatureProcessor featureProcessor = new FeatureProcessor(processingEnv, options, annotatedClass, dataTableCollector, enumImportCollector);
            if (multiSpec) {
                featureProcessor.processSpecs(generatedSpecs, classBuilder);
            } else {
                featureProcessor.processFeature(feature, classBuilder);
            }

            // Generate record types for LIST_OF_OBJECT_PARAMS
            if (dataTableCollector != null && dataTableCollector.hasDataTables()) {
                for (RecordMetadata metadata : dataTableCollector.getRecordMetadataMap().values()) {
                    // Only generate new type if NOT using existing type from hierarchy
                    if (!metadata.hasExistingType()) {
                        // With captureDeclaredDataTableColumns, a class naming the fields its data table declares
                        TypeSpec recordType = options.isCaptureDeclaredDataTableColumns()
                                ? RecordGenerator.generateRowClass(metadata,
                                        ClassName.get(packageName, generatedClassName, metadata.getRecordName()))
                                : RecordGenerator.generateRecord(metadata);
                        classBuilder.addType(recordType);
                    }
                }
            }

            // Add createDataTable method if needed
            addDataTableMethodsIfNeeded(annotatedClass, generatedSpecs, classBuilder, dataTableCollector);
        } catch (ProcessingException e) {
            throw new ProcessingException("In spec file - '" + featureFilePathForParsing + "': " + e.getMessage(), e);
        }

        // Add class annotations
        List<Tag> featureTags = feature != null ? feature.getTags() : Collections.emptyList();
        // The feature here is the part of the spec that generates code, so its children are exactly the members the
        // class holds. The nested classes of a file holding several specs need the class-level class order annotation.
        boolean hasRules = multiSpec || feature.getChildren().stream()
                .anyMatch(child -> child.getRule().isPresent());
        boolean hasScenarios = feature != null && feature.getChildren().stream()
                .anyMatch(child -> child.getScenario().isPresent());

        addClassAnnotations(
                feature, multiSpec, featureTags, hasRules, hasScenarios, classBuilder,
                featureFilePathForParsing, featureFilePathForAnnotation,
                packageName, annotatedClassName, options, inputsTimestamp);

        TypeSpec typeSpec = classBuilder.build();

        JavaFile.Builder javaFileBuilder = JavaFile.builder(packageName, typeSpec)
                .indent("    ");

        // Add static imports for enum constants (only when NOT using qualified enum constants)
        if (enumImportCollector.hasEnumConstants() && !options.isUseQualifiedEnumConstants()) {
            for (EnumImportCollector.EnumConstant enumConstant : enumImportCollector.getEnumConstants()) {
                javaFileBuilder.addStaticImport(
                        ClassName.bestGuess(enumConstant.enumQualifiedName()),
                        enumConstant.constantName()
                );
            }
        }

        JavaFile javaFile = javaFileBuilder.build();

        // Wrap the JavaFile with enum types that need regular imports
        return new GeneratedFileResult(
                javaFile,
                enumImportCollector.getEnumTypes(),
                enumImportCollector.getAdditionalImports(),
                options.isUseQualifiedEnumConstants()
        );
    }

    /**
     * Result class containing the generated JavaFile and metadata for enum imports.
     */
    public static class GeneratedFileResult {
        public final JavaFile javaFile;
        public final Set<String> enumTypesToImport;
        public final Set<String> additionalImports;
        public final boolean useQualifiedEnumConstants;

        public GeneratedFileResult(JavaFile javaFile, Set<String> enumTypesToImport, boolean useQualifiedEnumConstants) {
            this(javaFile, enumTypesToImport, Collections.emptySet(), useQualifiedEnumConstants);
        }

        public GeneratedFileResult(JavaFile javaFile, Set<String> enumTypesToImport,
                                   Set<String> additionalImports, boolean useQualifiedEnumConstants) {
            this.javaFile = javaFile;
            this.enumTypesToImport = enumTypesToImport;
            this.additionalImports = additionalImports;
            this.useQualifiedEnumConstants = useQualifiedEnumConstants;
        }

        /**
         * Writes the JavaFile to the given writer, adding enum type imports if needed.
         */
        public void writeTo(Appendable writer) throws java.io.IOException {
            String source = javaFile.toString();

            // Add enum type imports if we're using qualified enum constants
            if (useQualifiedEnumConstants && enumTypesToImport != null && !enumTypesToImport.isEmpty()) {
                source = addEnumTypeImportsToSource(source, javaFile.packageName(), enumTypesToImport);
            }

            // Add additional regular imports collected during step processing (e.g., factory method types)
            if (additionalImports != null && !additionalImports.isEmpty()) {
                source = mergeAdditionalImportsIntoSource(source, additionalImports);
            }

            // Replace Examples comment marker annotations with block comments
            source = replaceExamplesCommentMarkers(source);

            // A parameter or record component whose spec text gives no Java name is written without one, so the
            // class doesn't compile
            source = source.replace(ParameterNamingUtils.NO_NAME, "");

            // A record component whose data table column name holds an Examples placeholder keeps the placeholder in
            // its name, so the class doesn't compile
            source = ParameterNamingUtils.writePlaceholderDeclaredNames(source);

            writer.append(source);
        }

        /**
         * Adds regular (non-static) type imports to the generated source code at the position
         * right after the package declaration. Each import is placed on its own line in its
         * own block (separated from the JavaPoet-generated import block by a blank line).
         */
        private String addEnumTypeImportsToSource(String source, String packageName, Set<String> qualifiedNames) {
            // Find the position to insert imports (after package declaration)
            String packageDeclaration = "package " + packageName + ";";
            int insertPosition = source.indexOf(packageDeclaration);
            if (insertPosition == -1) {
                // No package declaration found, insert at the beginning
                insertPosition = 0;
            } else {
                insertPosition += packageDeclaration.length();
            }

            // Build the import statements (preserving insertion order)
            StringBuilder imports = new StringBuilder();
            imports.append("\n");
            qualifiedNames.forEach(qualifiedName -> imports.append("\nimport ").append(qualifiedName).append(";"));

            // Insert the imports
            return source.substring(0, insertPosition) + imports + source.substring(insertPosition);
        }

        private static final Pattern IMPORT_LINE_PATTERN = Pattern.compile(
                "(?m)^import\\s+(static\\s+)?([^;]+);$");

        /**
         * Merges additional regular (non-static) imports into the existing JavaPoet-generated
         * import block in alphabetical order. Static imports are preserved in their original
         * relative position after the merged regular import block.
         */
        private String mergeAdditionalImportsIntoSource(String source, Set<String> additionalQualifiedNames) {
            Matcher matcher = IMPORT_LINE_PATTERN.matcher(source);
            java.util.List<String> existingRegularImports = new java.util.ArrayList<>();
            java.util.List<String> existingStaticImports = new java.util.ArrayList<>();
            int firstImportStart = -1;
            int lastImportEnd = -1;
            while (matcher.find()) {
                if (firstImportStart == -1) {
                    firstImportStart = matcher.start();
                }
                lastImportEnd = matcher.end();
                if (matcher.group(1) != null) {
                    existingStaticImports.add(matcher.group(2).trim());
                } else {
                    existingRegularImports.add(matcher.group(2).trim());
                }
            }

            java.util.Set<String> mergedRegular = new java.util.TreeSet<>(existingRegularImports);
            mergedRegular.addAll(additionalQualifiedNames);

            StringBuilder block = new StringBuilder();
            boolean first = true;
            for (String imp : mergedRegular) {
                if (!first) {
                    block.append("\n");
                }
                block.append("import ").append(imp).append(";");
                first = false;
            }
            if (!existingStaticImports.isEmpty()) {
                block.append("\n");
                for (String imp : existingStaticImports) {
                    block.append("\nimport static ").append(imp).append(";");
                }
            }

            if (firstImportStart == -1) {
                return source;
            }
            return source.substring(0, firstImportStart) + block + source.substring(lastImportEnd);
        }

        private static final Pattern EXAMPLES_COMMENT_MARKER_PATTERN = Pattern.compile(
                "([ \\t]*)@SuppressWarnings\\(\"__EXAMPLES_COMMENT__:([^\"]+)\"\\)\\n");

        /**
         * Replaces @SuppressWarnings("__EXAMPLES_COMMENT__:...") marker annotations
         * with block comments preserving the Examples name and description.
         */
        private String replaceExamplesCommentMarkers(String source) {
            Matcher matcher = EXAMPLES_COMMENT_MARKER_PATTERN.matcher(source);
            if (!matcher.find()) {
                return source;
            }
            matcher.reset();
            StringBuilder result = new StringBuilder();
            while (matcher.find()) {
                String indent = matcher.group(1);
                String content = matcher.group(2);
                // Content uses __NL__ as line separator to avoid JavaPoet string splitting
                String[] lines = content.split("__NL__");
                StringBuilder comment = new StringBuilder();
                comment.append(indent).append("/*\n");
                for (String line : lines) {
                    comment.append(indent).append(" * ").append(line).append("\n");
                }
                comment.append(indent).append(" */\n");
                matcher.appendReplacement(result, Matcher.quoteReplacement(comment.toString()));
            }
            matcher.appendTail(result);

            // Remove the unnecessary import for java.lang.SuppressWarnings added by JavaPoet
            String processedSource = result.toString();
            processedSource = processedSource.replace("import java.lang.SuppressWarnings;\n", "");
            return processedSource;
        }
    }

    /**
     * Extracts the package name from the annotated class element.
     */
    private String extractPackageName(TypeElement annotatedClass) {
        Element enclosingElement = annotatedClass.getEnclosingElement();

        if (enclosingElement != null) {
            if (!(enclosingElement instanceof PackageElement)) {
                throw new ProcessingException(
                        "The class annotated with @" + Gherkin2JUnit.class.getSimpleName() +
                                " must have package as its enclosing element, but was - " + enclosingElement);
            }

            PackageElement packageElement = (PackageElement) enclosingElement;
            return packageElement.getQualifiedName().toString();
        }

        return "";
    }

    /**
     * Extracts the package name from the feature file path.
     * Example: "features/checkout/cart/cart.feature" → "features.checkout.cart"
     */
    private String extractPackageNameFromFeaturePath(String featureFilePath) {
        String packagePath = featureFilePath;

        // Remove the file name (everything after the last /)
        if (packagePath.contains("/")) {
            packagePath = packagePath.substring(0, packagePath.lastIndexOf("/"));
        } else {
            // If there's no directory separator, the file is in the root, return empty package
            return "";
        }

        // Replace / with . to create a valid Java package name
        return packagePath.replace("/", ".");
    }

    /**
     * Determines the feature file path to use for parsing.
     * If the provided path is blank, constructs a default path based on the package and class name.
     */
    private String determineFeatureFilePath(String featureFilePath, TypeElement annotatedClass) {
        if (StringUtils.isBlank(featureFilePath)) {
            String packageName = extractPackageName(annotatedClass);
            String annotatedClassName = annotatedClass.getSimpleName().toString();

            String basePath = "";
            if (StringUtils.isNotBlank(packageName)) {
                basePath = packageName.replaceAll("\\.", "/") + "/";
            }

            // Try each supported extension, return first that exists
            for (String ext : FeatureFileExtensions.withDots(options.getSupportedFileExtensions())) {
                String candidatePath = basePath + annotatedClassName + ext;
                if (featureFileExists(candidatePath)) {
                    return candidatePath;
                }
            }

            // Default to first configured extension if none found (will produce a clear error later)
            return basePath + annotatedClassName + "." + options.getSupportedFileExtensions()[0];
        }

        return featureFilePath;
    }

    private boolean featureFileExists(String path) {
        try {
            processingEnv.getFiler().getResource(javax.tools.StandardLocation.CLASS_PATH, "", path);
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    /**
     * Extracts the feature file name (without extension) from a feature file path and sanitizes it
     * to be a valid Java class name. Invalid characters are removed, and word boundaries
     * (hyphens, spaces, etc.) trigger capitalization of the next letter.
     * Example: "features/user/my-shopping-cart.feature" → "MyShoppingCart"
     */
    String extractFeatureFileName(String featureFilePath) {
        String fileName = featureFilePath;

        // Remove directory path
        if (fileName.contains("/")) {
            fileName = fileName.substring(fileName.lastIndexOf("/") + 1);
        }

        // Remove supported extension
        fileName = FeatureFileExtensions.stripExtension(fileName, options.getSupportedFileExtensions());

        return sanitizeClassName(fileName);
    }

    /**
     * Sanitizes a raw name to be a valid Java class name. Invalid characters are removed,
     * hyphens and spaces act as word boundaries triggering capitalization of the next letter,
     * and leading characters that cannot start a Java identifier are stripped.
     */
    static String sanitizeClassName(String name) {
        StringBuilder sanitized = new StringBuilder();
        boolean capitalizeNext = true;
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (c == '-' || c == ' ' || c == '.') {
                // Hyphens, spaces, and dots are word separators
                capitalizeNext = true;
            } else if (sanitized.isEmpty()) {
                if (Character.isJavaIdentifierStart(c)) {
                    sanitized.append(Character.toUpperCase(c));
                    capitalizeNext = false;
                }
                // Skip characters that can't start a Java identifier (digits, special chars)
            } else if (Character.isJavaIdentifierPart(c)) {
                sanitized.append(capitalizeNext ? Character.toUpperCase(c) : c);
                capitalizeNext = false;
            }
            // Other invalid characters are silently removed without triggering capitalization
        }
        return sanitized.toString();
    }

    /**
     * Collects data table metadata from all steps in the feature.
     * This is the first pass that identifies all record types needed for LIST_OF_OBJECT_PARAMS generation.
     *
     * @param compositeStepTypes the value types of the composite steps, or null when composite steps are disabled
     */
    private void collectDataTableMetadata(Feature feature, DataTableCollector collector,
                                          CompositeStepTypeResolver compositeStepTypes) {
        for (FeatureChild child : feature.getChildren()) {
            if (child.getScenario().isPresent()) {
                Scenario scenario = child.getScenario().get();
                // For Scenario Outlines, pass Examples to infer types from Examples columns
                collectDataTableMetadataFromSteps(scenario.getSteps(), collector, scenario, compositeStepTypes);
            } else if (child.getRule().isPresent()) {
                Rule rule = child.getRule().get();
                for (RuleChild ruleChild : rule.getChildren()) {
                    if (ruleChild.getBackground().isPresent()) {
                        Background background = ruleChild.getBackground().get();
                        // Background steps are not part of Scenario Outlines
                        collectDataTableMetadataFromSteps(background.getSteps(), collector, null, compositeStepTypes);
                    }
                    if (ruleChild.getScenario().isPresent()) {
                        Scenario scenario = ruleChild.getScenario().get();
                        // For Scenario Outlines, pass Examples to infer types from Examples columns
                        collectDataTableMetadataFromSteps(scenario.getSteps(), collector, scenario, compositeStepTypes);
                    }
                }
            } else if (child.getBackground().isPresent()) {
                Background background = child.getBackground().get();
                // Background steps are not part of Scenario Outlines
                collectDataTableMetadataFromSteps(background.getSteps(), collector, null, compositeStepTypes);
            }
        }
    }

    /**
     * Collects data table metadata from a list of steps.
     *
     * @param steps the steps to collect data table metadata from
     * @param collector the data table collector
     * @param scenario the scenario containing these steps (null for Background steps, non-null for Scenario/Scenario Outline)
     * @param compositeStepTypes the value types of the composite steps, or null when composite steps are disabled
     */
    private void collectDataTableMetadataFromSteps(List<Step> steps, DataTableCollector collector, Scenario scenario,
                                                   CompositeStepTypeResolver compositeStepTypes) {
        for (Step step : steps) {
            if (step.getDataTable().isPresent()) {
                io.cucumber.messages.types.DataTable dt = step.getDataTable().get();
                String stepText = step.getKeyword() + step.getText();

                // Check if this is a Scenario Outline (has Examples)
                boolean isScenarioOutline = scenario != null && !scenario.getExamples().isEmpty();

                if (isScenarioOutline) {
                    // For Scenario Outlines, infer types from Examples table columns
                    collector.registerDataTableWithExamples(stepText, dt.getRows(), scenario.getExamples());
                } else {
                    // For regular scenarios and background steps, use type inference from data table cell values
                    // A composite step's data table that a sub-step takes as "<$dataTable>" has the sub-step's row type
                    String compositeMethodName =
                            compositeStepTypes != null ? compositeStepTypes.compositeMethodNameOf(step) : null;
                    CompositeStepTypeResolver.DataTableRowType compositeRowType =
                            compositeMethodName != null ? compositeStepTypes.dataTableRowTypeOf(compositeMethodName) : null;
                    String recordStepText = stepText;
                    if (compositeRowType != null) {
                        recordStepText = compositeRowType.recordStepText();
                        collector.setCompositeStepRecordName(compositeMethodName,
                                collector.deriveRecordNameFromStepText(recordStepText));
                    }

                    collector.registerDataTableWithTypeInference(recordStepText, dt.getRows(), (column, cellValue) ->
                            compositeStepTypes != null ? compositeStepTypes.knownCellType(step, column, cellValue) : null);

                    if (compositeRowType != null && compositeRowType.baseRowType() != null) {
                        useCompositeStepBaseRowType(collector, compositeMethodName, compositeRowType, dt.getRows());
                    }
                }
            }
        }
    }

    /**
     * Builds a composite step's data table with the custom row type that the base class step method of a sub-step
     * taking it as "<$dataTable>" takes; a column the row type has no field for is a generator error.
     */
    private static void useCompositeStepBaseRowType(DataTableCollector collector, String compositeMethodName,
                                                    CompositeStepTypeResolver.DataTableRowType rowType,
                                                    List<TableRow> rows) {
        TypeElement baseRowType = rowType.baseRowType();
        List<String> columns = rows.get(0).getCells().stream().map(cell -> cell.getValue().trim()).toList();
        ExecutableElement constructor = InnerTypeUtils.findAllArgsConstructor(baseRowType);
        List<String> constructorParams = constructor != null
                ? InnerTypeUtils.getConstructorParameterNames(constructor, baseRowType)
                : List.of();
        ConstructorMappingUtils.MappingResult mapping =
                ConstructorMappingUtils.tryMapColumnsToConstructor(columns, constructorParams);
        for (String column : columns) {
            if (!mapping.getParamIndexToColumnName().containsValue(column)) {
                throw new ProcessingException("The data table of the composite step " + compositeMethodName
                        + " has the column " + column + ", which has no matching field in " + baseRowType.getSimpleName()
                        + ", the row type of " + rowType.subStepMethodName() + " (line - " + rowType.line() + ")");
            }
        }
        collector.getRecordMetadataMap().get(collector.getCompositeStepRecordName(compositeMethodName))
                .setExistingType(baseRowType, mapping);
    }

    /**
     * Adds DataTable helper methods to the class builder if any of the specs contains steps with data tables.
     */
    private void addDataTableMethodsIfNeeded(
            TypeElement annotatedClass,
            List<Feature> specs,
            TypeSpec.Builder classBuilder,
            DataTableCollector dataTableCollector) {

        boolean featureHasStepWithDataTable = specs.stream().anyMatch(FeatureStepUtils::featureHasStepWithDataTable);
        if (featureHasStepWithDataTable) {
            Set<String> allInheritedMethodNames = ElementMethodUtils.getAllInheritedMethodNames(
                    processingEnv, annotatedClass);

            String dataTableParameterType = options.getDataTableParameterType();

            if ("LIST_OF_OBJECT_PARAMS".equals(dataTableParameterType)) {
                // LIST_OF_OBJECT_PARAMS uses List.of() with inline constructors
                // No helper method needed
            } else if (LIST_OF_MAPS.name().equals(dataTableParameterType)) {
                // Add createListOfMaps if not present in class hierarchy
                boolean alreadyHasCreateListOfMaps = allInheritedMethodNames.contains("createListOfMaps");
                if (!alreadyHasCreateListOfMaps) {
                    MethodSpec createListOfMapsMethod = TableUtils.createListOfMapsMethod(processingEnv);
                    classBuilder.addMethod(createListOfMapsMethod);
                }
            } else {
                // Default: CUCUMBER_DATA_TABLE
                // Add getTableConverter if not present in class hierarchy
                boolean alreadyHasGetTableConverter = allInheritedMethodNames.contains("getTableConverter");
                if (!alreadyHasGetTableConverter) {
                    MethodSpec getTableConverterMethod = TableUtils.createGetTableConverterMethod(processingEnv);
                    classBuilder.addMethod(getTableConverterMethod);
                }

                // Add createDataTable if not present in class hierarchy
                boolean alreadyHasCreateDataTable = allInheritedMethodNames.contains("createDataTable");
                if (!alreadyHasCreateDataTable) {
                    MethodSpec createDataTableMethod = TableUtils.createDataTableMethod(processingEnv);
                    classBuilder.addMethod(createDataTableMethod);
                }
            }
        }
    }

    private static void addClassAnnotations(
            Feature feature,
            boolean multiSpec,
            List<Tag> featureTags,
            boolean hasRules,
            boolean hasScenarios,
            TypeSpec.Builder classBuilder,
            String featureFilePathForParsing,
            String featureFilePath,
            String packageName,
            String annotatedClassName,
            GeneratorOptions options,
            long inputsTimestamp) {

        // A lone spec with no Scenarios or Rules gets a placeholder test (see FeatureProcessor.processFeature), and
        // is tagged with tagForEmptySpecs after the spec's own tags
        boolean emptySpec = !multiSpec && !hasRules && !hasScenarios;

        List<String> tagNames = new ArrayList<>(TagUtils.toTagNames(featureTags));
        if (emptySpec && StringUtils.isNotBlank(options.getTagForEmptySpecs())) {
            tagNames.add(options.getTagForEmptySpecs());
        }
        if (!tagNames.isEmpty()) {
            AnnotationSpec jUnitTagsAnnotation = TagUtils.toJUnitTagsAnnotation(tagNames.toArray(String[]::new));
            classBuilder.addAnnotation(jUnitTagsAnnotation);
        }

        /**
         * {@link DisplayName} annotation — left out for a file holding several specs, whose nested classes carry
         * the spec titles, so the class is shown by its own name
         */
        if (!multiSpec) {
            String displayNameValue;
            if (feature != null) {
                String featureKeyword = feature.getKeyword().trim();
                String featureName = feature.getName();
                if (featureName != null) {
                    featureName = featureName.replaceAll("\"", "\\\\\"");
                    if (!featureName.isEmpty()) {
                        featureName = " " + featureName;
                    }
                } else {
                    featureName = "";
                }
                displayNameValue = featureKeyword + ":" + featureName;
            } else {
                displayNameValue = featureFilePathForParsing.substring(
                        featureFilePathForParsing.lastIndexOf("/") + 1,
                        featureFilePathForParsing.lastIndexOf(".")
                );
        }
        classBuilder.addAnnotation(AnnotationSpec
                .builder(DisplayName.class)
                .addMember("value", "\"" + JavaDocUtils.escapeForJavaPoet(displayNameValue) + "\"")
                .build()
        );
        }

        /*
         * {@link DisplayNameGeneration} annotation: JUnit does not pass @DisplayName down to the subclass
         * that runs an abstract generated class, but it does pass this one, so that subclass is named after
         * the Feature too — "<display name above> (<subclass name>)" — instead of by its class name alone.
         */
        if (options.isShouldBeAbstract()) {
            classBuilder.addAnnotation(AnnotationSpec
                    .builder(DisplayNameGeneration.class)
                    .addMember("value", "$T.class", SpecDisplayNameGenerator.class)
                    .build()
            );
        }

        if (feature != null) {
            DescriptionEmitter.emit(classBuilder, feature.getDescription(), options);
        }

        /**
         * {@link Generated} annotation
         */
        classBuilder.addAnnotation(AnnotationSpec
                .builder(Generated.class)
                .addMember("value", "\"" + AnnotationProcessor.class.getName() + "\"")
                //                .addMember("comments", "\"GWT methods have been created with failing assumptions. Copy these into the base class and implement them.\"")
                .build()
        );
        if (hasScenarios || emptySpec) {
            /**
             * {@link TestMethodOrder} annotation
             */
            classBuilder.addAnnotation(AnnotationSpec
                    .builder(TestMethodOrder.class)
                    .addMember("value", "$T.class", ClassName.get(MethodOrderer.OrderAnnotation.class))
                    .build()
            );
        }
        if (hasRules) {
            /**
             * {@link TestClassOrder} annotation
             */
            classBuilder.addAnnotation(AnnotationSpec
                    .builder(TestClassOrder.class)
                    .addMember("value", "$T.class", ClassName.get(ClassOrderer.OrderAnnotation.class))
                    .build()
            );
        }
        /**
         * {@link SourceFilePath} annotation
         */
        String featureFilePathForAnnotation;
        if (featureFilePath == null || featureFilePath.isBlank()) {
            String defaultExt = "." + options.getSupportedFileExtensions()[0];
            if (StringUtils.isNotBlank(packageName)) {
                featureFilePathForAnnotation = packageName.replaceAll("\\.", "/") + "/" + annotatedClassName + defaultExt;
            } else {
                featureFilePathForAnnotation = annotatedClassName + defaultExt;
            }
        } else {
            featureFilePathForAnnotation = featureFilePath;
        }
        classBuilder.addAnnotation(AnnotationSpec
                .builder(SourceFilePath.class)
                .addMember("value", "\"" + featureFilePathForAnnotation + "\"")
                .build()
        );

        /**
         * {@link SourceTimestamp} annotation — records the newest last-modified time across the
         * generation inputs so a later run can skip regenerating an unchanged spec.
         */
        if (options.isSkipUnchangedSpecs()) {
            classBuilder.addAnnotation(AnnotationSpec
                    .builder(SourceTimestamp.class)
                    .addMember("value", "$L", inputsTimestamp)
                    .build()
            );
        }

        /*
         * {@link ExtendWith} registering the execution reporter, which the test class extending this one inherits.
         * The reporter lives in the execution-reporter artifact, which the generator doesn't depend on, so it is
         * named rather than referenced; the user's test dependencies provide it.
         */
        if (options.isEnableExecutionReports()) {
            classBuilder.addAnnotation(AnnotationSpec
                    .builder(ExtendWith.class)
                    .addMember("value", "$T.class", EXECUTION_REPORTER)
                    .build()
            );
        }
    }

    @Override
    public ProcessingEnvironment getProcessingEnv() {
        return processingEnv;
    }
}