package dev.specbinder.processor.config;

import dev.specbinder.annotations.Gherkin2JUnitOptions.Verbosity;
import dev.specbinder.annotations.KeywordLanguage;
import dev.specbinder.specreader.KeywordSynonyms;
import dev.specbinder.specreader.StripBetweenPattern;
import lombok.Getter;

import static dev.specbinder.annotations.Gherkin2JUnitOptions.DATA_TABLE_PARAMETER_TYPE.LIST_OF_OBJECT_PARAMS;
import static dev.specbinder.annotations.Gherkin2JUnitOptions.EMPTY_ELEMENT_BEHAVIOUR.FAIL;

/**
 * Options for the generator that can be used to customize the generated test classes.
 */
@Getter
public class GeneratorOptions {

    /**
     * If set to true, the generated test class will be abstract and will have abstract step methods that need to be
     * implemented. If set to false, the generated test class will be concrete and will include step method bodies
     * with failing assertions for all methods required for the feature file to run. To implement those step test
     * methods - move them to the superclass and add appropriate code in the method body.
     */
    private final boolean shouldBeAbstract;

    /**
     * Suffix that will be used for the name of the generated test class if it is concrete.
     */
    private final String classSuffixIfConcrete;

    /**
     * Suffix that will be used for the name of the generated test class if it is abstract.
     */
    private final String classSuffixIfAbstract;

    /**
     * Controls how the generator handles Scenarios that contain no steps.
     * Valid values: "FAIL", "ABORT", "COMPILATION_ERROR"
     */
    private final String emptyScenarioBehavior;

    /**
     * Controls how the generator handles Rules that contain no Scenarios.
     * Valid values: "FAIL", "ABORT", "COMPILATION_ERROR"
     */
    private final String emptyRuleBehavior;

    /**
     * Controls the body of generated step method stubs when shouldBeAbstract is false.
     * Valid values: "FAIL", "ABORT", "COMPILATION_ERROR"
     */
    private final String unimplementedStepBehavior;

    /**
     * The value for JUnit's @{@link org.junit.jupiter.api.Tag} annotation that will be added to scenarios that do not
     * contain any steps. If an empty or blank value is specified, no tag will be added.
     */
    private final String tagForEmptyScenarios;

    /**
     * The value for JUnit's @{@link org.junit.jupiter.api.Tag} annotation that will be added to failing test method
     * that was added for rules that do not contain any scenarios.
     * If an empty or blank value is specified, no tag will be added.
     */
    private final String tagForEmptyRules;

    /**
     * Controls how the generator handles a spec (one of several in a spec file) that contains neither Scenarios
     * nor Rules. Valid values: "FAIL", "ABORT", "COMPILATION_ERROR"
     */
    private final String emptySpecBehavior;

    /**
     * The value for JUnit's @{@link org.junit.jupiter.api.Tag} annotation that will be added to the nested class of
     * a spec (one of several in a spec file) that contains neither Scenarios nor Rules.
     * If an empty or blank value is specified, no tag will be added.
     */
    private final String tagForEmptySpecs;

    /**
     * If set to true, the generator will add Cucumber step annotations (e.g. @Given, @When, @Then) to the generated
     * step methods. This can be useful inside IDEs with installed Cucumber/Gherkin plugins to facilitate navigation
     * from textual steps in Gherkin feature file to step method java code.
     */
    private boolean addCucumberStepAnnotations;

    /**
     * If set to true, the generated class source file will be placed next to the annotated class instead of
     * the default location for generated sources.
     */
    private boolean placeGeneratedClassNextToAnnotatedClass;

    /**
     * The style of parameters to use for step methods with data tables.
     * Valid values: "LIST_OF_MAPS", "CUCUMBER_DATA_TABLE", "LIST_OF_OBJECT_PARAMS"
     */
    private final String dataTableParameterType;

    /**
     * If set to true, a step whose data table holds one record in every use takes that record as one object (a
     * generated record, or one map with LIST_OF_MAPS) instead of a List holding one element. Default is {@code false}.
     * A step method in the base class decides for itself, and the option has no effect with CUCUMBER_DATA_TABLE.
     */
    private final boolean singleRecordDataTableAsObject;

    /**
     * If set to true, each row built from a data table names the fields its table declares, chained on the row as
     * {@code .declaredFieldNames(...)}, and the generated row types are classes implementing DeclaredColumns instead of
     * records. Default is {@code false}. A row type of your own decides for itself, and the option has no effect with
     * LIST_OF_MAPS or CUCUMBER_DATA_TABLE.
     */
    private final boolean captureDeclaredDataTableColumns;

    /**
     * If set to true, enables composite steps, where a Given/When/Then/And/But step followed by '*' steps
     * generates a composite method that runs the '*' steps, its sub-steps, through a lambda parameter.
     */
    private final boolean enableCompositeSteps;

    /**
     * If set to true, enum constants will be referenced with their type qualifier (e.g., Status.AVAILABLE)
     * instead of using static imports and simple names (e.g., AVAILABLE).
     */
    private final boolean useQualifiedEnumConstants;

    /**
     * Controls whether the Gherkin step keyword (Given, When, Then) is included as a prefix
     * in generated step method names.
     */
    private final boolean useStepKeywordInStepMethodName;

    /**
     * Controls whether Cucumber step annotations (@Given, @When, @Then) on methods in the class hierarchy
     * are used to match steps from the feature file to existing method implementations.
     */
    private final boolean useCucumberAnnotationsForStepMatching;

    /**
     * The file extensions that the processor recognizes as Gherkin specification files.
     * Extensions are stored without the leading dot (e.g., "feature", "specb").
     */
    private final String[] supportedFileExtensions;

    /**
     * The languages whose Gherkin keywords a spec without a {@code # language:} header may use, mixed freely.
     * Default is English only.
     */
    private final KeywordLanguage[] keywordLanguages;

    /**
     * A team's own words for Gherkin keywords, merged keyword by keyword up the class hierarchy. Default is none.
     */
    private final KeywordSynonyms keywordSynonyms;

    /**
     * Regex patterns for Gherkin tags for which the generator should skip code generation entirely.
     * Each value is treated as a Java regular expression matched against tag names (without the leading @).
     */
    private final String[] skipGenerationForTags;

    /**
     * The verbosity level that controls how much detail SpecBinder writes to the build log
     * during annotation processing for this annotated class.
     */
    private final Verbosity verbosity;

    /**
     * If set to true, the generator emits a {@code @ScenarioHash} annotation on each generated
     * {@code @Test} / {@code @ParameterizedTest} method, carrying the canonical SHA-256 hash of
     * the scenario's executable content. Consumed downstream by the execution-reporter (which
     * copies the hash into JSON output) and the IntelliJ plugin (which uses it to drive
     * staleness-aware gutter icons).
     */
    private final boolean emitScenarioHash;

    /**
     * If set to true, Gherkin description text (under Feature, Rule, Scenario, or Background) is
     * emitted as a {@code @Description("""...""")} annotation on the corresponding generated class
     * or method instead of as a JavaDoc block. Default is {@code false} — descriptions remain as
     * JavaDoc.
     */
    private final boolean descriptionAsAnnotation;

    /**
     * Maximum UTF-8 byte length the generator allows in a single Java string-literal entry in
     * the generated test class. Defaults to 65000 — just under the JVM CONSTANT_Utf8 hard limit
     * of 65535. When a DocString's UTF-8 byte length exceeds this cap, the generator splits it
     * into multiple plain string-literal chunks concatenated with the + operator instead of
     * emitting one Java text block.
     */
    private final int maxStringLiteralBytes;

    /**
     * If set to true, the generator skips regenerating a test class when none of its generation
     * inputs (the spec file, the {@code @Gherkin2JUnit} marker class, and every source class in the
     * marker's hierarchy) have changed since it was last generated. Enabling this makes the
     * generator emit a {@code @SourceTimestamp} annotation recording the newest last-modified time
     * across those inputs, and compare it against the freshly computed newest time on later runs.
     * Detection follows the newest input time, so it does not notice a change that fails to advance
     * that maximum (e.g. a git checkout of an older revision). Default is {@code false}.
     */
    private final boolean skipUnchangedSpecs;

    /**
     * -- EXPERIMENTAL OPTION --
     * <p>
     * Regex patterns matching text that is stripped from the spec file before it is parsed. Every match is
     * removed, so a pattern matching only a marker keeps the text it wrapped, while a pattern matching an
     * opening marker through a closing marker removes the wrapped text too. Applied in declaration order.
     */
    private final String[] stripPatterns;

    /**
     * -- EXPERIMENTAL OPTION --
     * <p>
     * Pairs of regex patterns marking the two ends of a span of spec file text that is stripped before the
     * file is parsed. Everything from the start marker to the end marker is removed, markers included.
     * Applied before {@link #stripPatterns}.
     */
    private final StripBetweenPattern[] stripBetweenPatterns;

    /**
     * If set to true, every decimal number in the spec files is typed BigDecimal: step values, data table columns and
     * Examples columns. Default is {@code false} — a decimal is a Double unless it ends in a zero, which makes it a
     * BigDecimal. Step methods and row types written by hand keep their types either way.
     */
    private final boolean alwaysUseBigDecimal;

    /**
     * If set to true, each generated class is annotated with {@code @ExtendWith(SpecBinderReporter.class)}, so
     * running it writes an execution report. Default is {@code false}. The reporter class comes from the
     * execution-reporter artifact, which the generator does not depend on: the generated code names it, and the
     * user's test dependencies need to provide it.
     */
    private final boolean enableExecutionReports;

    /**
     * Default options
     */
    public GeneratorOptions() {
        this.shouldBeAbstract = true;
        this.classSuffixIfConcrete = "Test";
        this.classSuffixIfAbstract = "Scenarios";
        this.emptyScenarioBehavior = FAIL.name();
        this.emptyRuleBehavior = FAIL.name();
        this.unimplementedStepBehavior = FAIL.name();
        this.tagForEmptyScenarios = "new";
        this.tagForEmptyRules = "new";
        this.emptySpecBehavior = FAIL.name();
        this.tagForEmptySpecs = "new";
        this.addCucumberStepAnnotations = false;
        this.placeGeneratedClassNextToAnnotatedClass = false;
        this.dataTableParameterType = LIST_OF_OBJECT_PARAMS.name();
        this.singleRecordDataTableAsObject = false;
        this.captureDeclaredDataTableColumns = false;
        this.enableCompositeSteps = false;
        this.useQualifiedEnumConstants = false;
        this.useStepKeywordInStepMethodName = false;
        this.useCucumberAnnotationsForStepMatching = false;
        this.supportedFileExtensions = new String[]{"feature", "specb"};
        this.keywordLanguages = new KeywordLanguage[]{KeywordLanguage.ENGLISH};
        this.keywordSynonyms = KeywordSynonyms.NONE;
        this.skipGenerationForTags = new String[]{};
        this.verbosity = Verbosity.NORMAL;
        this.emitScenarioHash = true;
        this.descriptionAsAnnotation = false;
        this.maxStringLiteralBytes = 65000;
        this.skipUnchangedSpecs = false;
        this.stripPatterns = new String[]{};
        this.stripBetweenPatterns = new StripBetweenPattern[]{};
        this.alwaysUseBigDecimal = false;
        this.enableExecutionReports = false;
    }

    /**
     * Custom options
     *
     * @param shouldBeAbstract             see {@link #shouldBeAbstract}
     * @param classSuffixIfConcrete        see {@link #classSuffixIfConcrete}
     * @param classSuffixIfAbstract        see {@link #classSuffixIfAbstract}
     * @param emptyScenarioBehavior        see {@link #emptyScenarioBehavior}
     * @param emptyRuleBehavior            see {@link #emptyRuleBehavior}
     * @param unimplementedStepBehavior    see {@link #unimplementedStepBehavior}
     * @param tagForEmptyScenarios   see {@link #tagForEmptyScenarios}
     * @param tagForEmptyRules   see {@link #tagForEmptyRules}
     * @param emptySpecBehavior  see {@link #emptySpecBehavior}
     * @param tagForEmptySpecs   see {@link #tagForEmptySpecs}
     * @param addCucumberStepAnnotations   see {@link #addCucumberStepAnnotations}
     * @param placeGeneratedClassNextToAnnotatedClass see {@link #placeGeneratedClassNextToAnnotatedClass}
     * @param dataTableParameterType       see {@link #dataTableParameterType}
     * @param singleRecordDataTableAsObject see {@link #singleRecordDataTableAsObject}
     * @param captureDeclaredDataTableColumns see {@link #captureDeclaredDataTableColumns}
     * @param enableCompositeSteps         see {@link #enableCompositeSteps}
     * @param useQualifiedEnumConstants    see {@link #useQualifiedEnumConstants}
     * @param useStepKeywordInStepMethodName see {@link #useStepKeywordInStepMethodName}
     * @param useCucumberAnnotationsForStepMatching see {@link #useCucumberAnnotationsForStepMatching}
     * @param supportedFileExtensions see {@link #supportedFileExtensions}
     * @param keywordLanguages see {@link #keywordLanguages}
     * @param keywordSynonyms see {@link #keywordSynonyms}
     * @param skipGenerationForTags see {@link #skipGenerationForTags}
     * @param verbosity see {@link #verbosity}
     * @param emitScenarioHash see {@link #emitScenarioHash}
     * @param descriptionAsAnnotation see {@link #descriptionAsAnnotation}
     * @param maxStringLiteralBytes see {@link #maxStringLiteralBytes}
     * @param skipUnchangedSpecs see {@link #skipUnchangedSpecs}
     * @param stripPatterns see {@link #stripPatterns}
     * @param stripBetweenPatterns see {@link #stripBetweenPatterns}
     * @param alwaysUseBigDecimal see {@link #alwaysUseBigDecimal}
     * @param enableExecutionReports see {@link #enableExecutionReports}
     */
    public GeneratorOptions(
            boolean shouldBeAbstract,
            String classSuffixIfConcrete,
            String classSuffixIfAbstract,
            String emptyScenarioBehavior,
            String emptyRuleBehavior,
            String unimplementedStepBehavior,
            String tagForEmptyScenarios,
            String tagForEmptyRules,
            String emptySpecBehavior,
            String tagForEmptySpecs,
            boolean addCucumberStepAnnotations,
            boolean placeGeneratedClassNextToAnnotatedClass,
            String dataTableParameterType,
            boolean singleRecordDataTableAsObject,
            boolean captureDeclaredDataTableColumns,
            boolean enableCompositeSteps,
            boolean useQualifiedEnumConstants,
            boolean useStepKeywordInStepMethodName,
            boolean useCucumberAnnotationsForStepMatching,
            String[] supportedFileExtensions,
            KeywordLanguage[] keywordLanguages,
            KeywordSynonyms keywordSynonyms,
            String[] skipGenerationForTags,
            Verbosity verbosity,
            boolean emitScenarioHash,
            boolean descriptionAsAnnotation,
            int maxStringLiteralBytes,
            boolean skipUnchangedSpecs,
            String[] stripPatterns,
            StripBetweenPattern[] stripBetweenPatterns,
            boolean alwaysUseBigDecimal,
            boolean enableExecutionReports
    ) {
        this.shouldBeAbstract = shouldBeAbstract;
        this.classSuffixIfConcrete = classSuffixIfConcrete;
        this.classSuffixIfAbstract = classSuffixIfAbstract;
        this.emptyScenarioBehavior = emptyScenarioBehavior;
        this.emptyRuleBehavior = emptyRuleBehavior;
        this.unimplementedStepBehavior = unimplementedStepBehavior;
        this.tagForEmptyScenarios = tagForEmptyScenarios;
        this.tagForEmptyRules = tagForEmptyRules;
        this.emptySpecBehavior = emptySpecBehavior;
        this.tagForEmptySpecs = tagForEmptySpecs;
        this.addCucumberStepAnnotations = addCucumberStepAnnotations;
        this.placeGeneratedClassNextToAnnotatedClass = placeGeneratedClassNextToAnnotatedClass;
        this.dataTableParameterType = dataTableParameterType;
        this.singleRecordDataTableAsObject = singleRecordDataTableAsObject;
        this.captureDeclaredDataTableColumns = captureDeclaredDataTableColumns;
        this.enableCompositeSteps = enableCompositeSteps;
        this.useQualifiedEnumConstants = useQualifiedEnumConstants;
        this.useStepKeywordInStepMethodName = useStepKeywordInStepMethodName;
        this.useCucumberAnnotationsForStepMatching = useCucumberAnnotationsForStepMatching;
        this.supportedFileExtensions = supportedFileExtensions;
        this.keywordLanguages = keywordLanguages == null
                ? new KeywordLanguage[]{KeywordLanguage.ENGLISH} : keywordLanguages;
        this.keywordSynonyms = keywordSynonyms == null ? KeywordSynonyms.NONE : keywordSynonyms;
        this.skipGenerationForTags = skipGenerationForTags;
        this.verbosity = verbosity == null ? Verbosity.NORMAL : verbosity;
        this.emitScenarioHash = emitScenarioHash;
        this.descriptionAsAnnotation = descriptionAsAnnotation;
        this.maxStringLiteralBytes = maxStringLiteralBytes;
        this.skipUnchangedSpecs = skipUnchangedSpecs;
        this.stripPatterns = stripPatterns == null ? new String[]{} : stripPatterns;
        this.stripBetweenPatterns =
                stripBetweenPatterns == null ? new StripBetweenPattern[]{} : stripBetweenPatterns;
        this.alwaysUseBigDecimal = alwaysUseBigDecimal;
        this.enableExecutionReports = enableExecutionReports;
    }

}
