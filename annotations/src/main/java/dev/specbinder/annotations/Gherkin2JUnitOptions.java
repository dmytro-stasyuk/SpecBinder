package dev.specbinder.annotations;

import java.lang.annotation.*;
import java.util.Locale;

/**
 * Specifies configuration options for generating JUnit test classes from classes annotated with {@link Gherkin2JUnit}.
 * Use this annotation to customize the structure and behavior of the generated test classes.
 * <p>
 * This annotation is inherited, so it can be specified on a parent class in your test hierarchy to apply its options to all subclasses.
 * <p>
 * RUNTIME retention is used to ensure compatibility with incremental build systems.
 * SOURCE retention does not work well with incremental compilation, notably with IntelliJ IDEA's incremental build system.
 */
@Inherited
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
public @interface Gherkin2JUnitOptions {

    /**
     * Defines how data tables in Gherkin steps are represented as parameters in generated step methods.
     * <p>
     * This enum controls the type of parameter generated for steps that contain data tables,
     * affecting both the method signature and how the data is passed to your test implementation.
     */
    enum DATA_TABLE_PARAMETER_TYPE {
        /**
         * Represents data tables as {@code List<ObjectParam>} where ObjectParam is a generated inner type based on
         * table structure.
         * <p>
         * The generator creates an object type with fields corresponding to the table's column headers,
         * providing type-safe access to table data. Each row becomes an instance of the generated type.
         * This type offers the strongest type safety.
         * <p>
         * Example generated method signature:
         * <pre>
         * public abstract void whenUserHasPermissionsParam(List&lt;PermissionsParam&gt; permissions);
         * </pre>
         * where {@code PermissionsParam} is generated with fields matching the table columns.
         */
        LIST_OF_OBJECT_PARAMS,

        /**
         * Represents data tables using Cucumber's {@code DataTable} class.
         * <p>
         * This option provides access to Cucumber's full data table API, including type conversion
         * and custom transformations through {@code TableConverter}. It can be more powerful if
         * you're already familiar with Cucumber's data table handling, but may be more complex to
         * configure and use compared to simpler alternatives.
         * <p>
         * Requires helper methods {@code getTableConverter()} and {@code createDataTable(String)}
         * to be present in the class hierarchy.
         * <p>
         * Example generated method signature:
         * <pre>
         * public abstract void whenUserHasPermissions(DataTable dataTable);
         * </pre>
         */
        CUCUMBER_DATA_TABLE,

        /**
         * Represents data tables as {@code List<Map<String, String>>}.
         * <p>
         * Each row in the table becomes a Map where keys are column headers and values are cell values.
         * This type is convenient for working with tabular data without additional type definitions.
         * <p>
         * Example generated method signature:
         * <pre>
         * public abstract void givenTheFollowingProducts(List&lt;Map&lt;String, String&gt;&gt; dataTable);
         * </pre>
         */
        LIST_OF_MAPS
    }

    /**
     * Defines the behavior of generated code for empty or unimplemented Gherkin elements
     * (Rules with no Scenarios, Scenarios with no steps, or unimplemented step method stubs).
     *
     * @see #emptyRuleBehavior()
     * @see #emptyScenarioBehavior()
     * @see #unimplementedStepBehavior()
     */
    enum EMPTY_ELEMENT_BEHAVIOUR {
        /**
         * Generates a test method that <strong>fails</strong> using {@code Assertions.fail(...)}.
         * <p>
         * The test is reported as a failure, making it immediately visible in test results.
         * This is the recommended mode for TDD workflows where empty elements represent
         * work that needs to be done.
         */
        FAIL,

        /**
         * Generates a test method that is <strong>aborted</strong> using {@code Assumptions.assumeTrue(false, ...)}.
         * <p>
         * The failed assumption throws JUnit's {@code TestAbortedException}, so the test is reported as aborted
         * rather than failed, which can be useful when empty elements are intentional placeholders that should
         * not block the build.
         */
        ABORT,

        /**
         * Generates a test method that <strong>does not compile</strong> by inserting a plain-text
         * statement (e.g. {@code Scenario has no steps}) into the method body.
         * <p>
         * Because the inserted text is not valid Java, compilation fails immediately,
         * making it impossible to overlook empty elements. This is the strictest mode —
         * unlike {@link #FAIL}, which only surfaces the problem at test-run time,
         * {@code COMPILATION_ERROR} prevents the project from compiling at all until
         * the element is filled in or the expected behavior is changed.
         * <p>
         * This mode is useful in CI pipelines or strict TDD workflows where empty
         * elements should be treated as hard blockers rather than deferred failures.
         */
        COMPILATION_ERROR
    }

    /**
     * Controls how much detail SpecBinder writes to the build log during annotation processing.
     * Used both as the value of {@link #verbosity()} and as the canonical set of values accepted
     * by the {@code -Aspecbinder.verbosity=…} processor argument.
     * <p>
     * Levels are cumulative: each level emits everything from the levels below it.
     */
    enum Verbosity {
        /**
         * Emit only error diagnostics. No startup banner, no warnings, no per-class headers,
         * no end-of-round summary. Intended for CI runs that should be silent on success.
         */
        SILENT,

        /**
         * Default level. Emits errors, warnings, the startup banner, and the end-of-round summary.
         * Suitable for everyday local and CI builds.
         */
        NORMAL,

        /**
         * Adds per-class processing headers, per-feature progress, the resolved feature path for
         * each annotated class, and skipped/filtered work. Intended for diagnosing which inputs
         * the processor is acting on.
         */
        VERBOSE,

        /**
         * Adds full stack traces, parsed Gherkin AST summaries, JavaPoet code-model summaries,
         * and per-step processing decisions. Intended for diagnosing the processor's internal
         * behaviour — most users should never need this.
         */
        DEBUG;

        /**
         * Parses a string into a {@link Verbosity} level. Accepts the four canonical names
         * case-insensitively and rejects everything else.
         *
         * @param value the value supplied by the user (e.g. via {@code -Aspecbinder.verbosity=verbose})
         * @return the matching {@link Verbosity}
         * @throws IllegalArgumentException if {@code value} is null/blank or not a recognised level
         */
        public static Verbosity parse(String value) {
            if (value == null || value.isBlank()) {
                throw new IllegalArgumentException(
                        "Verbosity value must not be null or blank. Accepted values: " + acceptedValues());
            }
            String normalized = value.trim().toLowerCase(Locale.ROOT);
            for (Verbosity v : values()) {
                if (v.name().toLowerCase(Locale.ROOT).equals(normalized)) {
                    return v;
                }
            }
            throw new IllegalArgumentException(
                    "Unknown verbosity value: '" + value + "'. Accepted values: " + acceptedValues());
        }

        private static String acceptedValues() {
            StringBuilder sb = new StringBuilder();
            for (Verbosity v : values()) {
                if (sb.length() > 0) sb.append(", ");
                sb.append(v.name().toLowerCase(Locale.ROOT));
            }
            return sb.toString();
        }
    }

    /**
     * Specifies the file extensions that the annotation processor recognizes as Gherkin specification files.
     * <p>
     * When using convention-based discovery ({@code @Gherkin2JUnit} with no value) or glob patterns,
     * the processor will search for files matching any of the specified extensions.
     * When using explicit file paths, the file is processed regardless of its extension.
     * <p>
     * Each extension should be specified without the leading dot (e.g., {@code "feature"}, {@code "specb"}).
     * The array must not be empty and none of the values may be blank.
     * <p>
     * Example usage:
     * <pre>
     * &#64;Gherkin2JUnitOptions(supportedFileExtensions = {"feature", "specb"})
     * </pre>
     *
     * @return the array of supported file extensions
     */
    String[] supportedFileExtensions() default {"feature", "specb"};

    /**
     * Specifies the languages whose Gherkin keywords a spec without a {@code # language:} header may use.
     * <p>
     * Keywords of every listed language are accepted and can be mixed freely, even from one line to the next, so a
     * spec may for example start with {@code Feature:} and use {@code Angenommen} and {@code Then} steps. A line
     * starting with a keyword of a language that isn't listed is not a keyword line: where Gherkin allows text, such
     * as right under a Scenario line, it is read as description text, and anywhere else it fails the build.
     * <p>
     * A {@code # language:} header always wins: a spec with one accepts the keywords of that one language only,
     * whether or not it is listed here.
     * <p>
     * The array must not be empty, and must not hold two languages sharing a keyword that means something different
     * in each, such as {@code Dan}, which means Then in {@link KeywordLanguage#DUTCH DUTCH} and And in
     * {@link KeywordLanguage#INDONESIAN INDONESIAN}.
     * <p>
     * Example usage:
     * <pre>
     * &#64;Gherkin2JUnitOptions(keywordLanguages = {KeywordLanguage.ENGLISH, KeywordLanguage.GERMAN})
     * </pre>
     *
     * @return the languages whose keywords a spec without a {@code # language:} header may use
     */
    KeywordLanguage[] keywordLanguages() default {KeywordLanguage.ENGLISH};

    /**
     * Specifies a team's own words for Gherkin keywords, with one {@link KeywordSynonym} entry for each keyword it
     * changes. Keywords without an entry keep the words of the languages a spec is read with.
     * <p>
     * An entry's synonyms are accepted next to the keyword's words in those languages, or, with
     * {@link KeywordSynonym#replace() replace = true}, instead of them. Synonyms apply on top of every language a spec
     * is read with, a {@code # language:} header included. A synonym that is another keyword's word in one of those
     * languages takes that word over, which also settles a word two languages of {@link #keywordLanguages()} give
     * different meanings.
     * <p>
     * Display names keep a synonym as the spec spells it, such as {@code Story: Checkout}, and step method names
     * leave it out, as they do any other keyword.
     * <p>
     * Unlike the other options, this one is merged keyword by keyword with the {@code keywordSynonyms} of the classes
     * a class extends: an entry for a keyword replaces a base class's entry for the same keyword, and the base class's
     * other entries still apply.
     * <p>
     * The build fails for an entry without synonyms, for the same synonym listed for two keywords, for two entries
     * for one keyword on the same class, for a synonym that is blank, starts or ends with a space, or contains
     * {@code :}, and for a synonym that takes over the last word a keyword has.
     * <p>
     * Example usage:
     * <pre>
     * &#64;Gherkin2JUnitOptions(keywordSynonyms = {
     *     &#64;KeywordSynonym(keyword = GherkinKeyword.GIVEN, synonyms = "Assuming"),
     *     &#64;KeywordSynonym(keyword = GherkinKeyword.FEATURE, synonyms = "Story", replace = true)
     * })
     * </pre>
     *
     * @return the synonyms of the keywords a team gives its own words
     */
    KeywordSynonym[] keywordSynonyms() default {};

    /**
     * Specifies regex patterns for Gherkin tags that mark elements to be left out of code generation altogether.
     * <p>
     * Each value is treated as a Java regular expression and matched against the tag names
     * on Feature, Rule, and Scenario elements (without the leading {@code @} symbol).
     * When any tag on an element matches any of the specified patterns, the generator generates no code for it:
     * <ul>
     *   <li><b>Scenario</b> &mdash; no test method, and no step methods for steps that appear only in skipped
     *       scenarios.</li>
     *   <li><b>Rule</b> &mdash; no {@code @Nested} class, whether or not the Rule has scenarios.</li>
     *   <li><b>Feature</b> &mdash; no class: no test class for a file holding one spec, no nested class for one
     *       of several specs.</li>
     * </ul>
     * Generated members are numbered over the elements that generate code, so those after a skipped element take
     * the numbers they would have if it were not in the file. A Rule or Feature whose every scenario is skipped is
     * empty, and gets the placeholder test {@link #emptyRuleBehavior()} or {@link #emptySpecBehavior()} sets. A tag
     * on an Examples table never skips anything: its rows only supply the parameters of the outline's test method.
     * <p>
     * This is useful for keeping elements that are not meant to be executed as automated tests, such as manual
     * test cases or work-in-progress scenarios, in the specification without generating tests for them.
     * <p>
     * Each pattern is matched against the full tag name (without the leading {@code @}).
     * Use {@code .*} for wildcard matching. Patterns are case-sensitive by default;
     * use {@code (?i)} for case-insensitive matching.
     * <p>
     * Example usage:
     * <pre>
     * &#64;Gherkin2JUnitOptions(skipGenerationForTags = {"manual", "wip-.*", "(?i)ignore"})
     * </pre>
     * This would generate no code for elements tagged with {@code @manual}, any tag starting
     * with {@code @wip-} (e.g., {@code @wip-sprint-42}), or {@code @ignore}/{@code @IGNORE}/{@code @Ignore}.
     *
     * @return the array of regex patterns for tags whose elements generate no code
     */
    String[] skipGenerationForTags() default {};

    /**
     * Controls how the generator handles Rules that contain no Scenarios.
     * <ul>
     *     <li>{@link EMPTY_ELEMENT_BEHAVIOUR#FAIL FAIL} (default) — generates a test method with
     *     {@code Assertions.fail("Rule doesn't have any scenarios")}, causing the test to fail</li>
     *     <li>{@link EMPTY_ELEMENT_BEHAVIOUR#ABORT ABORT} — generates a test method with
     *     {@code Assumptions.assumeTrue(false, "Rule has no scenarios")}, causing the test to be aborted</li>
     *     <li>{@link EMPTY_ELEMENT_BEHAVIOUR#COMPILATION_ERROR COMPILATION_ERROR} — inserts an invalid
     *     statement that prevents compilation, making empty Rules a hard blocker</li>
     * </ul>
     *
     * @return the behavior for Rules with no Scenarios
     * @see #tagForEmptyRules()
     */
    EMPTY_ELEMENT_BEHAVIOUR emptyRuleBehavior() default EMPTY_ELEMENT_BEHAVIOUR.FAIL;

    /**
     * The value for JUnit's @{@link org.junit.jupiter.api.Tag} annotation that will be added to failing test method
     * that was added for rules that do not contain any scenarios. By default, this is set to "new".
     * If an empty or blank value is specified, no tag will be added.
     *
     * @return the tag for empty rules
     */
    String tagForEmptyRules() default "new";

    /**
     * Controls how the generator handles a spec (a Feature, or one of its synonyms such as Ability) that contains
     * neither Scenarios nor Rules. The generator adds a placeholder test, {@code noScenariosInSpec()}, to the generated
     * class — or, when the spec file holds several specs, to the nested class generated for the spec.
     * <ul>
     *     <li>{@link EMPTY_ELEMENT_BEHAVIOUR#FAIL FAIL} (default) — generates a test method with
     *     {@code Assertions.fail("Feature doesn't have any scenarios")}, causing the test to fail</li>
     *     <li>{@link EMPTY_ELEMENT_BEHAVIOUR#ABORT ABORT} — generates a test method with
     *     {@code Assumptions.assumeTrue(false, "Spec has no scenarios")}, causing the test to be aborted</li>
     *     <li>{@link EMPTY_ELEMENT_BEHAVIOUR#COMPILATION_ERROR COMPILATION_ERROR} — inserts an invalid
     *     statement that prevents compilation, making empty specs a hard blocker</li>
     * </ul>
     * The FAIL and COMPILATION_ERROR messages use the spec's keyword as written, e.g. "Ability doesn't have any
     * scenarios"; the ABORT message says "Spec" whatever the keyword.
     *
     * @return the behavior for specs with no Scenarios or Rules
     * @see #tagForEmptySpecs()
     */
    EMPTY_ELEMENT_BEHAVIOUR emptySpecBehavior() default EMPTY_ELEMENT_BEHAVIOUR.FAIL;

    /**
     * The value for JUnit's @{@link org.junit.jupiter.api.Tag} annotation that will be added to the generated class of
     * a spec that contains neither Scenarios nor Rules — or, when the spec file holds several specs, to the nested
     * class generated for the spec — after the spec's own tags. By default, this is set to "new". If an empty or
     * blank value is specified, no tag will be added.
     *
     * @return the tag for empty specs
     */
    String tagForEmptySpecs() default "new";

    /**
     * Controls how the generator handles Scenarios that contain no steps.
     * <ul>
     *     <li>{@link EMPTY_ELEMENT_BEHAVIOUR#FAIL FAIL} (default) — generates a test method with
     *     {@code Assertions.fail("Scenario has no steps")}, causing the test to fail</li>
     *     <li>{@link EMPTY_ELEMENT_BEHAVIOUR#ABORT ABORT} — generates a test method with
     *     {@code Assumptions.assumeTrue(false, "Scenario has no steps")}, causing the test to be aborted</li>
     *     <li>{@link EMPTY_ELEMENT_BEHAVIOUR#COMPILATION_ERROR COMPILATION_ERROR} — inserts an invalid
     *     statement that prevents compilation, making empty Scenarios a hard blocker</li>
     * </ul>
     *
     * @return the behavior for Scenarios with no steps
     * @see #tagForEmptyScenarios()
     */
    EMPTY_ELEMENT_BEHAVIOUR emptyScenarioBehavior() default EMPTY_ELEMENT_BEHAVIOUR.FAIL;

    /**
     * The value for JUnit's @{@link org.junit.jupiter.api.Tag} annotation that will be added to scenarios that do not
     * contain any steps. By default, this is set to "new".
     * If an empty or blank value is specified, no tag will be added.
     *
     * @return the tag for empty scenarios
     */
    String tagForEmptyScenarios() default "new";

    /**
     * Controls how much detail SpecBinder writes to the build log during annotation processing.
     * Annotation-level verbosity overrides the {@code -Aspecbinder.verbosity=…} processor argument.
     * <p>
     * The default is {@link Verbosity#NORMAL} — errors, warnings, the startup banner, and the
     * end-of-round summary are emitted. See {@link Verbosity} for the full set of levels.
     *
     * @return the verbosity level for this annotated class
     */
    Verbosity verbosity() default Verbosity.NORMAL;

    /**
     * Controls whether the generated test class is abstract or concrete, determining how step methods are generated
     * and where they should be implemented.
     * <p>
     * When {@code true} (abstract generation, default):
     * <ul>
     *     <li>The generated test class will be declared as {@code abstract}</li>
     *     <li>Step methods will be generated as {@code abstract} methods without method bodies</li>
     *     <li>You must create a concrete subclass that extends the generated class and implements all abstract step methods</li>
     *     <li>This approach provides compile-time safety - missing step implementations cause compilation errors</li>
     * </ul>
     * <p>
     * When {@code false} (concrete generation):
     * <ul>
     *     <li>The generated test class will be a concrete class that can be executed directly</li>
     *     <li>Step methods will be generated with method bodies containing {@code Assertions.fail("Step is not yet implemented")}</li>
     *     <li>Tests can run immediately but will fail until step methods are implemented</li>
     *     <li>To implement steps: move the failing step methods from the generated class to the annotated base class
     *     and provide the actual implementation. On the next generation run, implemented methods will be detected
     *     in the class hierarchy and excluded from the generated output</li>
     *     <li>This approach enables iterative development - start with failing tests, implement gradually</li>
     * </ul>
     *
     * @return true if the generated test class should be abstract, false otherwise
     */
    boolean shouldBeAbstract() default true;

    /**
     * Suffix that will be used for the name of the generated test class in case it is abstract (i.e., when shouldBeAbstract is true).
     *
     * @return the suffix for the generated test class name
     */
    String classSuffixIfAbstract() default "Scenarios";

    /**
     * Suffix that will be used for the name of the generated test class in case it is concrete (i.e., when shouldBeAbstract is false).
     *
     * @return the suffix for the generated test class name
     */
    String classSuffixIfConcrete() default "Test";

    /**
     * Controls the body of generated step method stubs when {@link #shouldBeAbstract()} is {@code false}
     * (concrete generation mode).
     * <p>
     * When the generated test class is concrete, each unimplemented step produces a non-abstract method
     * whose body is determined by this option:
     * <ul>
     *     <li>{@link EMPTY_ELEMENT_BEHAVIOUR#FAIL FAIL} (default) — the method body contains
     *     {@code Assertions.fail("Step is not yet implemented")}, causing the test to fail at runtime
     *     when the step is reached</li>
     *     <li>{@link EMPTY_ELEMENT_BEHAVIOUR#ABORT ABORT} — the method body contains
     *     {@code Assumptions.assumeTrue(false, "Step is not yet implemented")}, causing the test
     *     to be reported as aborted when the step is reached</li>
     *     <li>{@link EMPTY_ELEMENT_BEHAVIOUR#COMPILATION_ERROR COMPILATION_ERROR} — the method body
     *     contains an invalid statement ({@code Step is not yet implemented}) that prevents compilation,
     *     making unimplemented steps a hard blocker similar to abstract generation mode</li>
     * </ul>
     * <p>
     * This option has no effect when {@link #shouldBeAbstract()} is {@code true}, because in abstract
     * mode step methods are declared as {@code abstract} and have no method body at all.
     *
     * @return the behavior for unimplemented step method stubs
     * @see #shouldBeAbstract()
     */
    EMPTY_ELEMENT_BEHAVIOUR unimplementedStepBehavior() default EMPTY_ELEMENT_BEHAVIOUR.FAIL;

    /**
     * Specifies the type of parameters that will be used for step methods corresponding to steps with data tables.
     * The options are:
     * <ul>
     *     <li>LIST_OF_OBJECT_PARAMS - (default) Each data table will be represented as a List of custom object types generated based on the data table structure.</li>
     *     <li>LIST_OF_MAPS - Each data table will be represented as a List of Maps, where each Map corresponds to a row in the table
     *     with column headers as keys.</li>
     *     <li>CUCUMBER_DATA_TABLE - Each data table will be represented using Cucumber's DataTable class, allowing for more advanced data table handling
     *     features provided by Cucumber.</li>
     * </ul>
     *
     * @return the data table parameter type
     */
    DATA_TABLE_PARAMETER_TYPE dataTableParameterType() default DATA_TABLE_PARAMETER_TYPE.LIST_OF_OBJECT_PARAMS;

    /**
     * If set to true, a step whose data table holds one record in every use takes that record as one object instead
     * of a List holding one element. A record is one data row of a normal table, or one value column of a vertical
     * table.
     * <pre>
     * Given a registered customer:
     *   | name  | email             |
     *   | Alice | alice@example.com |
     * </pre>
     * With {@link DATA_TABLE_PARAMETER_TYPE#LIST_OF_OBJECT_PARAMS LIST_OF_OBJECT_PARAMS} the step method takes the
     * generated record, and with {@link DATA_TABLE_PARAMETER_TYPE#LIST_OF_MAPS LIST_OF_MAPS} one map:
     * <pre>
     * public abstract void aRegisteredCustomer(CustomerParam customer);
     * public abstract void aRegisteredCustomer(Map&lt;String, String&gt; data);
     * </pre>
     * <ul>
     *     <li>Every use of the step method counts: in Backgrounds, Rules, Scenario Outlines and under composite
     *     steps, whatever its keyword. A use holding no records (a header only) or several makes the step method take
     *     a List, and then every use passes a List. At {@link Verbosity#VERBOSE VERBOSE} level the build log names
     *     the first such use of a step whose other uses hold one record.</li>
     *     <li>A step method in the base class decides for itself, whether this option is set or not: one taking one
     *     object gets one record, one taking a List gets a List.</li>
     *     <li>A composite step's method always takes its data table as a List.</li>
     *     <li>The option has no effect with {@link DATA_TABLE_PARAMETER_TYPE#CUCUMBER_DATA_TABLE CUCUMBER_DATA_TABLE},
     *     where the step always gets the whole table.</li>
     * </ul>
     * Setting it on existing specs changes the signature of every step method whose uses all hold one record, and a
     * step method changes back to taking a List when one of its uses gets a second record.
     *
     * @return true if a step whose data table holds one record in every use takes that record as one object
     */
    boolean singleRecordDataTableAsObject() default false;

    /**
     * If set to true, each row built from a data table names the fields its table declares, so that a check can
     * compare only the fields the spec mentions. Several steps can share one row type while each table has only some
     * of its columns; a row declares a field when its cell is filled:
     * <pre>
     * Then the system has accounts:
     *   | name  | email |
     *   | Alice | null  |
     *   | Bob   |       |
     * </pre>
     * The generated row types become classes implementing
     * {@link dev.specbinder.annotations.output.datatable.DeclaredColumns DeclaredColumns}, with the constructor and
     * accessors their records would have, and the names are chained on each row:
     * <pre>
     * new AccountsParam(
     *         "Alice",
     *         null,
     *         null
     * ).declaredFieldNames("name", "email"),
     * new AccountsParam(
     *         "Bob",
     *         null,
     *         null
     * ).declaredFieldNames("name")
     * </pre>
     * <ul>
     *     <li>A cell filled with a value, {@code null}, {@code ""}, an Examples placeholder or a reference to a
     *     composite step's value declares its field. A blank cell, and a column the table doesn't have, declare
     *     nothing.</li>
     *     <li>The names are the fields' Java names, in the order of the table's columns.</li>
     *     <li>A row class of your own decides for itself, whether this option is set or not: one implementing
     *     {@code DeclaredColumns} gets the names, one that doesn't, and a record of your own, get none.</li>
     *     <li>A table with names but no rows passes an empty List, so no row carries names.</li>
     *     <li>The option has no effect with {@link DATA_TABLE_PARAMETER_TYPE#LIST_OF_MAPS LIST_OF_MAPS} or
     *     {@link DATA_TABLE_PARAMETER_TYPE#CUCUMBER_DATA_TABLE CUCUMBER_DATA_TABLE}.</li>
     * </ul>
     * Setting it on existing specs keeps every step method's signature and every row's constructor and accessors, but
     * the generated row types stop being records: record patterns and code checking for a record no longer work on
     * them.
     *
     * @return true if each row built from a data table names the fields its table declares
     */
    boolean captureDeclaredDataTableColumns() default false;

    /**
     * Enables composite steps: a Given/When/Then/And/But step directly followed by one or more steps using the
     * {@code *} keyword becomes a composite step, carried out by the {@code *} steps written under it — its sub-steps.
     * The scenario reads as one business action, while the generated test still calls each sub-step's method in order.
     * The pattern is inspired by JBehave's textual composite steps.
     * <pre>
     * Given the cart holds "2" of "Notebook"
     * * search the catalogue for "&lt;$p2&gt;"
     * * add "&lt;$p1&gt;" of the first result to the cart
     * </pre>
     * The composite step gets a composite method taking the step's values and a lambda holding the sub-steps' calls:
     * <pre>
     * protected void theCartHolds$p1Of$p2(Integer p1, String p2, BiConsumer&lt;Integer, String&gt; subSteps) {
     *     subSteps.accept(p1, p2);
     * }
     * </pre>
     * The test method calls it with the sub-steps' calls as the lambda body:
     * <pre>
     * theCartHolds$p1Of$p2(2, "Notebook", (p1, p2) -&gt; {
     *     searchTheCatalogueFor$p1(p2);
     *     add$p1OfTheFirstResultToTheCart(p1);
     * });
     * </pre>
     * Each sub-step gets an ordinary step method, the same one it would get written as a step of its own, so
     * sub-steps are implemented like any other step and a composite method never needs implementing. Being
     * {@code protected}, it can still be overridden — for example to check the action as a whole.
     * <p>
     * A use of the same step without sub-steps is a regular step: it gets an ordinary step method of its own, an
     * overload of the composite method taking the step's values only, implemented like any other step.
     * <p>
     * Sub-steps refer to their composite step's values in double quotes, alone or together with other text, as in
     * {@code "CUST-<$p1>"}:
     * <ul>
     *     <li>{@code "<$p1>"} … {@code "<$p5>"} — the composite step's first to fifth quoted value</li>
     *     <li>{@code "<$name[2]>"} — the {@code name} cell of the second row of its data table, or {@code "<$name>"}
     *     when the table has a single row</li>
     *     <li>{@code "<$dataTable>"} at the end of the text — its whole data table, taken as the sub-step's own</li>
     *     <li>{@code "<$docString>"} at the end of the text — its DocString, taken as the sub-step's own</li>
     * </ul>
     * A value keeps the type it has on the composite step, so {@code "2"} reaches the sub-step as an {@code Integer}.
     * A composite step takes up to five values, a data table or DocString counting as one, and a reference that
     * matches nothing fails the build with an error listing the references available. Composite steps work in
     * Scenarios, Scenario Outlines and Backgrounds.
     * <p>
     * When {@code false} (default), {@code *} steps are ordinary steps of their own, run after the step above them.
     *
     * @return true if composite steps should be enabled, false otherwise
     */
    boolean enableCompositeSteps() default false;

    /* =============================================================================
     * The rest of the options below are experimental and subject to change/removal.
     * =============================================================================
     */

    /**
     * Controls whether the Gherkin step keyword (Given, When, Then) is included as a prefix
     * in generated step method names.
     * <p>
     * When {@code true}:
     * <ul>
     *     <li>The keyword is included as the first word of the method name</li>
     *     <li>Each keyword produces a distinct method name for the same step text</li>
     * </ul>
     * <pre>
     * Given user exists      → givenUserExists()
     * When user exists       → whenUserExists()
     * Then user exists       → thenUserExists()
     * </pre>
     * <p>
     * When {@code false} (default):
     * <ul>
     *     <li>The keyword is omitted from the method name</li>
     *     <li>The method name starts with the first word of the step text (in lowercase)</li>
     *     <li>The same step text used with different keywords (Given/When/Then) resolves to a single shared method</li>
     * </ul>
     * <pre>
     * Given user exists      → userExists()
     * When user exists       → userExists()
     * Then user exists       → userExists()
     * </pre>
     * This can reduce duplication when the same step text appears under different keywords.
     *
     * @return true if step keywords should be included in method names, false otherwise
     * @deprecated This option will be removed in a future release, after which step method names never include the
     * step keyword. Leave it at its default, {@code false}, and rename step methods implemented with it on, e.g.
     * {@code givenUserExists()} → {@code userExists()}.
     */
    @Deprecated(forRemoval = true)
    boolean useStepKeywordInStepMethodName() default false;

    /**
     * If set to true, the generator will add Cucumber step annotations (e.g. @Given, @When, @Then) to the generated
     * step methods. This can be useful inside IDEs with installed Cucumber/Gherkin plugins to facilitate navigation
     * from textual steps in a Gherkin feature file to step method java code.
     *
     * @return true if Cucumber step annotations should be added, false otherwise
     * @deprecated This option will be removed in a future release, after which generated step methods never carry
     * Cucumber step annotations. Step methods that already carry them can still be matched to steps with
     * {@link #useCucumberAnnotationsForStepMatching()}.
     */
    @Deprecated(forRemoval = true)
    boolean addCucumberStepAnnotations() default false;

    /**
     * Controls whether Cucumber step annotations ({@code @Given}, {@code @When}, {@code @Then})
     * on methods in the class hierarchy are used to match steps from the feature file to existing
     * method implementations.
     * <p>
     * When {@code true}:
     * <ul>
     *     <li>The generator inspects Cucumber step annotations on inherited methods to determine
     *     if a step is already implemented</li>
     *     <li>A method annotated with e.g. {@code @Given("user exists")} will be recognised as
     *     the implementation of the step "Given user exists", even if the method name does not
     *     follow the standard naming convention</li>
     *     <li>Methods without Cucumber step annotations are still matched by method name as usual,
     *     so both annotation-based and name-based matching work together</li>
     *     <li>If both an annotation-matched method and a name-matched method exist for the same step,
     *     the annotation-matched method takes precedence</li>
     *     <li>Matched methods are not re-declared in the generated test class but are called
     *     from the generated scenario methods, just as name-matched methods are</li>
     * </ul>
     * <p>
     * The annotation value can be either a <b>regular expression</b> or a <b>Cucumber expression</b>.
     * Both formats are supported and the generator will attempt to match using each one.
     * <p>
     * <b>Cucumber expressions</b> use a human-readable syntax with built-in parameter types
     * enclosed in curly braces. The following default parameter types are supported:
     * <ul>
     *     <li>{@code {int}} – matches integers (e.g. {@code 71}, {@code -19}), maps to {@code int}</li>
     *     <li>{@code {float}} – matches floats (e.g. {@code 3.6}, {@code .8}, {@code -9.2}), maps to {@code float}</li>
     *     <li>{@code {word}} – matches a single word without whitespace (e.g. {@code banana}), maps to {@code String}</li>
     *     <li>{@code {string}} – matches a single- or double-quoted string (quotes are discarded), maps to {@code String}</li>
     *     <li>{@code {double}} – matches floats, maps to {@code double}</li>
     *     <li>{@code {long}} – matches integers, maps to {@code long}</li>
     *     <li>{@code {short}} – matches integers, maps to {@code short}</li>
     *     <li>{@code {byte}} – matches integers, maps to {@code byte}</li>
     *     <li>{@code {bigdecimal}} – matches floats, maps to {@code BigDecimal}</li>
     *     <li>{@code {biginteger}} – matches integers, maps to {@code BigInteger}</li>
     *     <li>{@code {}} – anonymous parameter, matches anything</li>
     * </ul>
     * <p>
     * <b>Note:</b> Custom parameter types are not supported – only the built-in types listed above.
     * <p>
     * Examples of Cucumber expressions in annotations:
     * <pre>
     * &#64;Given("a user named {string}")
     * public void aUserNamed(String name) { ... }
     *
     * &#64;When("the user buys {int} items at {float} each")
     * public void theUserBuysItems(int count, float price) { ... }
     *
     * &#64;Then("the total is {}")
     * public void theTotalIs(String value) { ... }
     * </pre>
     * <p>
     * When {@code false} (default):
     * <ul>
     *     <li>Only method name matching is used to look up existing step implementations</li>
     *     <li>Cucumber step annotations on inherited methods are ignored during lookup</li>
     * </ul>
     * For example, if a base class contains:
     * <pre>
     * &#64;Given("user exists")
     * public void setupUser() { ... }
     * </pre>
     * With this option set to {@code false}, the annotation value {@code "user exists"} is ignored
     * and the method is matched only by its name {@code setupUser}. As a result, the step
     * "Given user exists" would not be matched to this method and would still be generated
     * in the output class.
     *
     * @return true if Cucumber step annotations should be used for step matching, false otherwise
     */
    boolean useCucumberAnnotationsForStepMatching() default false;

    /**
     * Controls how enum constants from parent/ancestor classes are referenced in generated test code
     * when using {@link DATA_TABLE_PARAMETER_TYPE#LIST_OF_OBJECT_PARAMS} for data tables.
     * <p>
     * When {@code false} (default):
     * <ul>
     *     <li>Enum constants are imported using static imports</li>
     *     <li>Constants are referenced by their simple name</li>
     * </ul>
     * <pre>
     * import static features.ProductsFeature.Status.AVAILABLE;
     * ...
     * new ProductsParam("Laptop", AVAILABLE)
     * </pre>
     * <p>
     * When {@code true}:
     * <ul>
     *     <li>The enum type is imported (non-static)</li>
     *     <li>Constants are referenced with the type qualifier prefix</li>
     * </ul>
     * <pre>
     * import features.ProductsFeature.Status;
     * ...
     * new ProductsParam("Laptop", Status.AVAILABLE)
     * </pre>
     * <p>
     * The qualified form can improve readability when the enum type provides meaningful context
     * about what the constant represents.
     *
     * @return true if enum constants should be qualified with their type name, false otherwise
     */
    boolean useQualifiedEnumConstants() default false;

    /**
     * Controls whether the generator emits a {@link dev.specbinder.annotations.output.ScenarioHash}
     * annotation on each generated {@code @Test} / {@code @ParameterizedTest} method, carrying the
     * canonical SHA-256 hash of the scenario's executable content (Background steps + scenario
     * steps, including DataTables and DocStrings).
     * <p>
     * When {@code true} (default): Each generated test method is annotated with
     * {@code @ScenarioHash("&lt;hex&gt;")}.
     * <p>
     * When {@code false}, no hash annotations are emitted. The execution report then carries no
     * scenario hashes, and with them goes the Gherkin step text, a Scenario Outline's template
     * steps, typed step arguments, and the ability to tell a stale recorded outcome from a current
     * one — so turning this off yields a materially thinner report.
     *
     * @return true if scenario hashes should be emitted, false otherwise
     */
    boolean emitScenarioHash() default true;

    /**
     * Controls whether running the generated tests writes execution reports: a JSON file per spec file recording
     * how each scenario and step ran, which the SpecBinder IntelliJ plugin shows beside the spec.
     * <p>
     * When {@code true}: each generated class is annotated with
     * {@code @ExtendWith(dev.specbinder.reporter.SpecBinderReporter.class)}, which the test class extending it
     * inherits. The reporter is a separate artifact: add {@code dev.specbinder:execution-reporter} to the test
     * dependencies. It brings in {@code annotations}, so it can take that dependency's place. Without it the
     * generated classes fail to compile with "cannot find symbol: class SpecBinderReporter".
     * <p>
     * When {@code false} (default): no reporter is registered and no report is written, and the IDE plugin shows
     * the IDE's own test results for the spec. The plugin reads a report only for a spec whose generated class
     * this option set up, so registering the reporter by hand does not show its results in the IDE.
     *
     * @return true if the generated tests should write execution reports, false otherwise
     */
    boolean enableExecutionReports() default false;

    /**
     * Controls how Gherkin description text (the free-text lines under a Feature, Rule, Scenario, or
     * Background heading) is rendered on the corresponding generated class or method.
     * <p>
     * When {@code true}: the description is emitted as a runtime-retained
     * {@link dev.specbinder.annotations.output.Description @Description("&quot;&quot;&quot;...&quot;&quot;&quot;")}
     * annotation, so downstream tooling (IDE plugins, execution reporters, custom JUnit listeners)
     * can read it at runtime via reflection.
     * <p>
     * When {@code false} (default): the description is rendered as a JavaDoc block above the
     * generated element — the legacy behaviour — and no {@code @Description} annotation is emitted.
     * <p>
     * The two modes are mutually exclusive: only one of {@code @Description} or the JavaDoc block
     * is emitted for any given element, never both.
     *
     * @return true if description text should be emitted as a {@code @Description} annotation,
     *         false to keep emitting it as a JavaDoc block
     */
    boolean descriptionAsAnnotation() default false;

    /**
     * Maximum UTF-8 byte length the generator allows in a single Java string-literal entry
     * in the generated test class (i.e. one CONSTANT_Utf8 entry in the class file's constant
     * pool). The JVM hard-limit is 65535 bytes; the default here is 65000 to leave headroom.
     * <p>
     * When a Gherkin DocString's UTF-8 byte length exceeds this cap, the generator emits the
     * DocString as multiple plain {@code "..."} string-literal chunks joined with the {@code +}
     * operator instead of as a single Java text block — so the test class still compiles when
     * an individual DocString (e.g. a base64-encoded snapshot image) would otherwise overflow
     * the constant-pool entry limit. Below the cap, the existing single-text-block emission is
     * preserved unchanged.
     * <p>
     * Tests can lower this cap to a small value (e.g. {@code 30}) to exercise the chunking
     * behaviour with manageable inputs. Production code should typically leave this at its
     * default.
     *
     * @return the per-literal byte cap in UTF-8 bytes
     */
    int maxStringLiteralBytes() default 65000;

    /**
     * Controls whether the generator skips regenerating a test class when none of its generation
     * inputs have changed since the class was last generated.
     * <p>
     * When {@code true}: the generated class is stamped with a
     * {@link dev.specbinder.annotations.output.SourceTimestamp @SourceTimestamp} annotation carrying
     * the newest last-modified time (epoch millis) across all of its generation inputs — the spec
     * ({@code .feature}/{@code .specb}) file, the {@code @Gherkin2JUnit} marker class, and every
     * source class in the marker's hierarchy (which is where {@code @Gherkin2JUnitOptions} typically
     * lives, so editing options bumps that source's timestamp and forces regeneration). On a later
     * run the generator reads that recorded value back off the previously generated class and, if it
     * equals the freshly computed newest input time, leaves the class untouched instead of
     * re-parsing and re-generating it. If the previously generated class is missing or carries no
     * recorded timestamp (for example after a clean build, or because it predates this option), the
     * class is always regenerated — so the optimization can never leave stale output behind.
     * <p>
     * When {@code false} (default): no {@code @SourceTimestamp} is emitted and every run regenerates
     * the class unconditionally.
     * <p>
     * <strong>Limitation.</strong> Detection is driven by the <em>newest</em> last-modified time
     * across the inputs, so it only notices changes that advance that maximum. Normal editing bumps
     * a file's time to "now", making it the newest input, so ordinary edits are always detected. But
     * a non-monotonic timestamp move — most commonly a {@code git checkout} of an older revision, or
     * any edit whose resulting time stays below another input's time — does not advance the maximum
     * and is therefore not detected, so the class is not regenerated. If that matters for your
     * workflow, leave this option disabled (a clean build always regenerates).
     *
     * @return true to skip regenerating unchanged specs, false to always regenerate
     */
    boolean skipUnchangedSpecs() default false;

    /**
     * Whether every decimal number in the spec files is typed {@code BigDecimal}.
     * <p>
     * When {@code false} (default): a decimal number is a {@code Double}, unless the digits after its point end in a
     * zero, like {@code "10.60"}, which makes it a {@code BigDecimal} that keeps the zero.
     * <p>
     * When {@code true}: every decimal number is a {@code BigDecimal}, like {@code "19.99"} or {@code "1.5e3"}, in step
     * values, data table columns and Examples columns alike, and a whole number used next to decimals widens to a
     * {@code BigDecimal} too. Whole numbers on their own stay {@code Integer} or {@code Long}. A step method or row
     * type written by hand keeps the types it declares, so a {@code double} parameter still gets a {@code double}.
     *
     * @return true to type every decimal number BigDecimal, false to type only decimals ending in a zero BigDecimal
     */
    boolean alwaysUseBigDecimal() default false;

    /**
     * -- EXPERIMENTAL OPTION --
     * <br/><br/>
     * Regular expressions matching text to strip from the spec file before it is turned into test code.
     * Every match is removed, so what a pattern matches decides what disappears.
     * <p>
     * Teams often annotate specs with revision markers tying wording back to an issue tracker, for example
     * {@code <CHANGED BR-123>premium</CHANGED BR-123>} or {@code <NEW BY BR-456>loyalty tier</NEW BY BR-456>}.
     * Left in place, such markers reach generated Java: they change step method names (so adding a marker
     * renames an abstract method and breaks the hand-written subclass that overrides it), corrupt record
     * type and field names derived from data table headers, and emit unbalanced HTML into JavaDoc.
     * <p>
     * A pattern that matches only a marker removes that marker and <b>keeps</b> the text it wrapped. A
     * pattern that matches an opening marker, the text between, and a closing marker removes the wrapped
     * text <b>along with</b> the markers — use the {@code (?s)} flag so such a pattern may span lines.
     * Recommended starter patterns for the two shapes:
     * <pre>
     * &#64;Gherkin2JUnitOptions(
     *     stripPatterns = {
     *         // removes the marked text as well - list these first
     *         "(?is)&lt;\s*REMOVED\b[^&lt;&gt;]*&gt;.*?&lt;/\s*REMOVED\b[^&lt;&gt;]*&gt;",
     *         // removes only the markers, keeping the text they wrap
     *         "(?i)(&lt;\s*(NEW|CHANGED)\s+[^&lt;&gt;]*&gt;|&lt;/\s*(NEW|CHANGED)\b[^&lt;&gt;]*&gt;)"
     *     }
     * )
     * </pre>
     * Patterns are applied <b>in the order they are declared</b>, and the order matters when they overlap:
     * a marker-only pattern listed first can strip the markers a wrapping pattern was relying on, leaving
     * text the author had marked as removed. List the wrapping patterns first.
     * <p>
     * Markers are not treated as a balanced structure — each match is removed on its own, so an unpaired
     * marker is removed just the same, and a marker pair may span any number of lines without affecting
     * what sits between them.
     * <p>
     * Requiring whitespace and content after the keyword in the opening form, as above, is what stops a
     * pattern from also matching a bare Scenario Outline placeholder such as {@code <changed>}. A looser
     * pattern that does match one will strip it, silently removing the step's parameter.
     * <p>
     * A pattern may wrap whole Gherkin constructs — several steps, an entire Scenario, or rows of a data
     * table or {@code Examples} table. Any line left containing only whitespace once a match is removed is
     * dropped entirely, so removing a table row does not leave a blank line that would terminate the table.
     * Note that this shifts the source line numbers of everything below the removed text.
     * <p>
     * Defaults to an empty array, which leaves the spec file untouched.
     * <p>
     * Note: This feature is experimental and the API may change in future versions.
     *
     * @return regular expressions matching text to strip from the spec file
     */
    String[] stripPatterns() default {};

    /**
     * -- EXPERIMENTAL OPTION --
     * <br/><br/>
     * Pairs of regular expressions marking the two ends of a span of text to strip from the spec file
     * before it is turned into test code. Everything from the start marker to the end marker is removed,
     * markers included.
     * <p>
     * This is the safer way to express what {@link #stripPatterns()} can also express as a single regex.
     * Writing {@code "(?is)<REMOVED[^<>]*>.*?</REMOVED[^<>]*>"} by hand has three failure modes that all
     * produce a successful build with quietly wrong output: omitting {@code (?s)} makes a span crossing a
     * newline silently fail to match; writing {@code .*} instead of {@code .*?} makes the span run to the
     * <em>last</em> closing marker in the file, deleting everything in between; and an unclosed marker
     * simply does not match. Declaring the two ends separately removes the first two possibilities
     * entirely.
     * <pre>
     * &#64;Gherkin2JUnitOptions(
     *     stripBetweenPatterns = {
     *         &#64;StripBetween(start = "&lt;\\s*REMOVED\\b[^&lt;&gt;]*&gt;", end = "&lt;/\\s*REMOVED\\b[^&lt;&gt;]*&gt;")
     *     },
     *     stripPatterns = {"(?i)&lt;/?(NEW|CHANGED)\\b[^&lt;&gt;]*&gt;"}
     * )
     * </pre>
     * Each {@code start} pairs with the <b>nearest</b> following {@code end}, so two spans on one line are
     * removed independently and the text between them survives. Nesting is not supported — a second
     * {@code start} appearing before the first {@code end} is simply consumed by the outer span. A
     * {@code start} with no following {@code end} leaves the text untouched.
     * <p>
     * A span may wrap whole Gherkin constructs — several steps, an entire Scenario, or rows of a data
     * table or {@code Examples} table. Any line left containing only whitespace once the span is removed is
     * dropped entirely, so removing a table row does not leave a blank line that would terminate the table.
     * Note that this shifts the source line numbers of everything below the span. Markers that sit on their
     * own lines give the cleanest result; a span that starts or ends mid-line leaves the remainder of that
     * line at column zero.
     * <p>
     * These pairs are applied <b>before</b> {@link #stripPatterns()}, so a span still disappears wholesale
     * even when a pattern there would also have matched its opening and closing markers individually.
     * <p>
     * Defaults to an empty array, which leaves the spec file untouched.
     * <p>
     * Note: This feature is experimental and the API may change in future versions.
     *
     * @return pairs of regular expressions marking spans of text to strip
     * @see #stripPatterns()
     */
    StripBetween[] stripBetweenPatterns() default {};

}