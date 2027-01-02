# Changelog

All notable changes to SpecBinder will be documented in this file.
The format is based on [Keep a Changelog](https://keepachangelog.com),
and this project adheres to [Semantic Versioning](https://semver.org).

## Unreleased

### Added

- With `@Gherkin2JUnitOptions(captureDeclaredDataTableColumns = true)`, each data table row names the fields its table fills, as `row.declaredFieldNames()`, so a check can compare only the fields the spec mentions. Generated row types then become classes rather than records; a row class of your own implementing `DeclaredColumns` gets the names with or without the option.

### Changed

- **⚠️ BREAKING:** A data table cell or Examples value written `null` now passes `null`, one written `""` an empty string, and one written `"null"` the text null. They used to pass their text as written, and a number column holding a `null` cell now keeps its number type instead of becoming a `String`.
- **⚠️ BREAKING:** When several steps share a data table row record, each field is now typed from the values of all their tables, and an Examples column filling a field takes its type. A field used to become a `String` when one table left it blank or held narrower numbers, like `9` beside `8.99`.

### Fixed

- In the execution report, a data table now shows each value under its own column when its row record is shared with tables of other columns, as when several steps end alike. A table with fewer of the record's columns, or the same ones in another order, used to pair its headers with the wrong fields, so the SpecBinder IntelliJ plugin showed values under the wrong column or cells as empty.
- Steps whose data tables share a row record, as when several steps end alike, can now write a column's name differently, like `first name` in one table and `First Name` in another. The record used to get that field twice, so the generated test class didn't compile.
- A data table or Examples table that repeats a column name, or leaves one empty, is now reported rather than crashing the generator or silently losing a value: the generated class doesn't compile at that field, or a table read as maps fails its test.
- A Scenario Outline placeholder inside longer text is now filled in as written, whatever its column name or value holds. A column like `price (USD)` used to stay unfilled, and a value like `$100` made the test throw.
- A Scenario Outline placeholder used as a data table column name, like `<contact>`, is now reported: the generated class doesn't compile at that field. The step used to get the same fixed field in every example, never the example's value.
- A Rule's scenarios, and those of each spec in a file holding several, now run at the same time when the spec's scenarios do, as with `@Execution(CONCURRENT)` on the marker. They always ran one after another.
- A test class's execution report is now written even when a step gets a value the report can't hold, like a Cucumber `DataTable` in a scenario whose spec changed since generation, or JUnit's `TestInfo`. One such value used to lose the whole report.
- In the execution report, a step's values no longer include those JUnit injects, like a `@TempDir` folder, so a data table passed before one shows as the table again.

### Removed

- **⚠️ BREAKING:** The `addSourceLineNumbers` option, which put spec line numbers into display names and step comments, is removed. A marker or base class that sets it no longer compiles until the setting is deleted.

## [2026.55.0] - 2026-12-28

### Added

- A step whose data table holds one record in every use can now take that record as one object instead of a one-element `List`, like `aRegisteredCustomer(CustomerParam customer)`, with `@Gherkin2JUnitOptions(singleRecordDataTableAsObject = true)`. A step with a use holding no records or several still takes a `List`, and a step method written in the base class decides for itself, with or without the option. Turning the option on changes the signature of existing step methods whose uses all hold one record.
- A scenario in an English spec can now open with `Counter Example:` instead of `Scenario:` or `Example:`, with nothing to configure, and its test's display name keeps the word, e.g. `Counter Example: an order to Norway`.

### Changed

- With `emptySpecBehavior = ABORT`, the placeholder test of a spec without scenarios now aborts with `Spec has no scenarios` whatever the spec's keyword, instead of `Feature has no scenarios` or `Ability has no scenarios`. The `FAIL` and `COMPILATION_ERROR` messages are unchanged.
- The `useStepKeywordInStepMethodName` option is deprecated and will be removed in a future release, after which step method names never start with the step keyword. Setting it now gives a compiler warning; step methods written with it on will need renaming, e.g. `givenUserExists()` to `userExists()`.
- The `addCucumberStepAnnotations` option is deprecated and will be removed in a future release, after which generated step methods no longer carry `@Given` / `@When` / `@Then`. Setting it now gives a compiler warning. `useCucumberAnnotationsForStepMatching` stays, so step methods you have annotated yourself are still matched to their steps.

### Fixed

- A data table with a header row but no data rows now reaches its step as an empty list. With the default generated row types, the call used to leave the table out, so the generated test class didn't compile.
- In the execution report, a scenario with a data table passed as a list of maps (`dataTableParameterType = LIST_OF_MAPS`) no longer gets an extra step entry that shifts the Gherkin text of every following step by one. The table also gets the right columns, so the SpecBinder IntelliJ plugin draws its cells instead of leaving them empty.
- The execution report of a spec with a step taking a Cucumber `DataTable` (`dataTableParameterType = CUCUMBER_DATA_TABLE`) is now written; such a step used to stop the whole report from being written. The table is recorded as written in the spec.
- In the execution report, each Scenario Outline row now records the values of its Examples row as the spec holds them, on JUnit 6 too. Under JUnit 6 the values were recorded in quotes, and on any JUnit version a row with a value holding a comma, such as `20009, 20010`, was recorded with no values at all, so the SpecBinder IntelliJ plugin showed such rows as not executed and didn't link them to their lines in the spec. A cell holding the text `null` is now recorded as `null` rather than as an empty cell.
- The execution report is now written for test classes compiled for Java 25. The reporter couldn't read their bytecode and wrote no report at all.

### Removed

## [2026.54.0] - 2026-12-17

### Added

- A scenario that fails or is aborted outside any of its steps, such as the placeholder test of a spec without scenarios, now records why as an `error` on its own entry in the execution report, so the report says why it didn't pass.
- Execution reports can now be turned on with `@Gherkin2JUnitOptions(enableExecutionReports = true)`, which registers the execution reporter on every generated test class, so no `@ExtendWith` needs writing by hand. The `execution-reporter` artifact is still added as a test dependency of its own, and the SpecBinder IntelliJ plugin shows a spec's report only when this option registered the reporter.
- An English spec can now open with `User Story:` or `Narrative:` instead of `Feature:`, with nothing to configure, and the generated class's display name keeps the word, e.g. `User Story: Checkout`. Both work wherever English keywords do, also in a file of several specs, and a `replace = true` Feature entry in `keywordSynonyms` turns them off. A line starting with either word now starts a new spec, as one starting with `Ability:` already does.

### Changed

- **⚠️ BREAKING:** The execution report now lists the specs of its spec file under `specs`, each with its own `id`, `displayName`, `description`, `scenarios` and `rules`, so a file holding several specs reports each one on its own. A file holding one spec has a single entry, with the test class as its `id`, while the run's details stay at the top. The report schema version is now 10, so anything reading reports needs updating.
- **⚠️ BREAKING:** An `ExecutionBoundaryListener` is now told `specTestStarted`/`specTestFinished` around a test class's run of a spec file, carrying the test class and the file, and `specStarted`/`specFinished` around each spec in it, a file holding one spec included; `featureStarted` and `featureFinished` are gone. `ruleStarted` is now heard only for Gherkin Rules, no longer for the class a spec runs in.
- **⚠️ BREAKING:** A Scenario or Rule tagged with a tag named in `skipGenerationForTags` now generates no code at all, as a tagged spec already did, instead of a test that aborts. The scenarios, Rules and specs after it are numbered as if it weren't in the file, so their generated names shift when you tag or untag one, and a Rule or spec whose every scenario is tagged gets its empty placeholder test.
- The type a data table's rows are mapped to is now a Java record, with the same constructor and accessors, so step methods reading the rows keep working. Rows now compare equal when their values are, so a list of expected rows can be checked with a single `assertEquals`, and a failure message shows a row's values instead of an object id. A column named `toString` or `clone` no longer compiles, as Java doesn't allow those names in a record.
- **⚠️ BREAKING:** A doc string now reaches its step exactly as written between the triple quotes, with no line break added at its end, and with any trailing spaces on its last line kept. A step that compares a doc string with text ending in a line break must drop that line break; one that trimmed it keeps working.
- SpecBinder now needs Java 17 or later instead of 21, so projects that build on Java 17, such as Spring Boot 3 projects, can use it. The test classes it generates compile for Java 17 too.

### Fixed

- In a spec file holding several specs, the execution report now carries every step's Gherkin text, re-running part of the file keeps the other specs' results instead of writing an empty report, and a step used only inside a spec's Rule reports its real outcome instead of showing as skipped.
- A data table whose row type you wrote yourself with a `BigDecimal` or `BigInteger` field no longer makes the generated test class fail to compile with `cannot find symbol: class BigDecimal`, so a decimal column can be tightened to `BigDecimal` like any other.
- When tests run in parallel, the execution report no longer loses Rules, scenarios or Outline rows, and its pass and fail counts add up. Before, two Rules of a spec starting at the same moment could leave one of them, with every scenario under it, out of the report, so the IntelliJ plugin showed them as not run.
- The execution report now records an empty cell of a Scenario Outline's Examples row as empty, as the spec shows it, instead of as the text `null`, so the IntelliJ plugin can match that row to its line in the spec and show its result. The step still receives `null` for the empty cell, as before.
- When tests run in parallel, the execution report now lists specs, Rules and scenarios in the order the spec file has them, rather than the order they happened to start in, so the report reads the same from run to run.
- A Scenario Outline whose Examples values reach an enum through the enum's own factory method, such as `monday` for a `DayOfWeek` built by `DayOfWeek.of(…)`, no longer fails when the test runs with "Failed to convert String". The values are now converted by that factory method, and a value it rejects still fails the build.

### Removed

## [2026.53.0] - 2026-12-07

### Added

- Every decimal number in a spec can now be a `BigDecimal`, like `"19.99"`, not only one ending in a zero, with `@Gherkin2JUnitOptions(alwaysUseBigDecimal = true)`. Step values, data tables and Examples tables all reach the steps as exact values of one type, while whole numbers stay whole numbers and step methods written by hand keep their types.
- In a composite step, an Examples placeholder without quotes, like `<qty>`, is now one of the parent step's values that sub-steps can refer to, and sub-steps can write their references without quotes too, like `<$p1>`.

### Changed

- Composite steps are no longer experimental and can be relied on like any other option. They stay off by default and are turned on with `@Gherkin2JUnitOptions(enableCompositeSteps = true)`.
- **⚠️ BREAKING:** A composite step's generated method now takes its sub-steps as a single lambda, `subSteps`, instead of a varargs list, so the generated code no longer causes unchecked warnings when compiled. A composite step method written by hand, in the base class or as an override, must take the single lambda too.
- **⚠️ BREAKING:** A whole number written with leading zeros in a step, a data table or an Examples table, like `"0042"`, is now a String, as the zeros are part of the value, and a step method written by hand that takes it as a number fails to compile. It used to reach the step as the octal number 34, and `"0089"` didn't compile at all.
- **⚠️ BREAKING:** A decimal whose last digit is a zero, like `"10.60"`, is now a `BigDecimal` in a step, a data table or an Examples table, so the step gets 10.60 as written instead of the Double 10.6. Step methods and row types that SpecBinder writes for such values take a `BigDecimal`, while a step method or row type written by hand that takes a double still gets the double.
- **⚠️ BREAKING:** A step that has both quoted values and Examples placeholders without quotes now numbers its values left to right, as they are written. `I add <qty> items of "<product>"` used to get `iAdd$p2ItemsOf$p1(product, qty)` and now gets `iAdd$p1ItemsOf$p2(qty, product)`, so a step method written by hand for it needs renaming and its parameters reordering; the build fails at each one. An AI coding agent can fix them all when asked to "rename and reorder the step methods the build reports".
- **⚠️ BREAKING:** A spec file holding a single Feature with no scenarios or Rules yet now gets a placeholder test, as an empty Rule or Scenario does, so the draft shows up in the test run rather than producing no tests at all. The test fails by default and is tagged `new`; `emptySpecBehavior` and `tagForEmptySpecs` now apply to every spec, and `emptySpecBehavior = ABORT` reports the test as aborted instead.
- The placeholder test of a spec with no scenarios is now called `noScenariosInSpec` whatever the spec's keyword, rather than `noScenariosInAbility` or `noScenariosInFeature`, so test filters and reports name it the same way for every spec.
- **⚠️ BREAKING:** A sub-step's reference to a row of its composite step's data table now counts from 0, as does one to a value column of a vertical table, so `<$name[0]>` is the first record and `<$name[1]>` the second. An existing reference quietly reads the next record instead, and only one past the last record fails the build, so every index needs 1 taken off. An AI coding agent can make the change when asked to "subtract 1 from every `<$column[n]>` row index in my sub-steps".

### Fixed

- A step written with sub-steps in one place and without them in another now gets a regular step method for the use without sub-steps, next to its composite step method. That use used to fail at run time as not yet implemented, or the test didn't compile when it came first or when its values had different types in the two uses.
- A step method that sub-steps call is now typed across all its uses: the values its sub-steps receive, their own values and its uses as a regular step, whatever their keyword. The composite step value or data table cell it receives takes that type too, so a sub-step given `"3"` by its parent step, while the same step elsewhere has text, now compiles with `"3"` passed as a String.
- A step used both in a Scenario Outline and in other scenarios is now typed across all its uses, the Examples column filling it included, and the column takes that type too. A number column next to a text value elsewhere used to make the test fail to compile; the column now becomes a String, and a step method written by hand that takes an int or long gets it converted.
- **⚠️ BREAKING:** A number placed inside a longer text, like a composite step value in a sub-step's text or an Examples value in a quoted value, now goes in as the spec writes it: `"1.50e3"` used to become `1500.0`, and `"+5"` became `5`. Such a value is now a String, so a generated step method taking it whole takes a String too, while a step method written by hand that takes it as a number gets it parsed.

### Removed

## [2026.52.0] - 2026-11-17

### Added

- A composite step's data table is now passed to its composite method as `dataTable`, and its sub-steps can read single cells as `"<$email>"` or `"<$name[2]>"`, or take the whole table as their own by ending with `"<$dataTable>"`. The cells of a sub-step's own data table can also hold the parent step's values, such as `<$p1>`.
- Composite steps now also work in Feature and Rule Backgrounds, and in Scenario Outlines, where Examples values in the parent step are passed on to its sub-steps.
- Composite steps can now take up to five values, a data table counting as one, passed to the sub-steps through the new `QuadConsumer` and `PentaConsumer`. Six or more still fail the build.
- A composite step's DocString is now passed to its composite method as `docString`. A sub-step ending with `"<$docString>"` takes it as its own DocString, and anywhere else in double quotes it is passed as a value. A sub-step's own DocString can hold references too, such as `Dear <$p1>` or `<$docString>`.
- A step's data table can now be written vertically by opening its first row with `!` instead of `|`: the names run down the first column, and each further column is one record. A table with many fields stays narrow, and its step receives the same data as from the table written normally. In a composite step, `<$name[2]>` refers to the name's value in the second value column.
- The execution report now shows a composite step as one step holding its sub-steps, each with its own spec line, the values it ran with, its status and timing. A failing sub-step carries the error and fails its composite step, and the steps after it are reported as skipped. A sub-step taking its composite step's data table or DocString shows it as a typed argument, like a step written with its own.

### Changed

- **⚠️ BREAKING:** Sub-steps now refer to their parent step's values as `"<$p1>"`, in double quotes like any step value, and can combine them with other text, as in `"CUST-<$p1>"`. A bare `$p1` is now plain step text, so sub-steps using it need to switch to `"<$p1>"`. A reference that matches nothing fails the build with an error listing the references available, and one written outside double quotes is plain step text.
- **⚠️ BREAKING:** The values of a composite step are now typed like those of regular steps, so `"3"` arrives as an `Integer`, or take the type of the base class step method that receives them. Implementations of composite and sub-step methods written for `String` values may need new parameter types.
- **⚠️ BREAKING:** Composite steps with three values now use SpecBinder's own `dev.specbinder.annotations.output.composite.TriConsumer` instead of the one from Apache Commons Lang, so test projects no longer need that library. Implementations that import the old type need their import changed.
- Each sub-step call in a composite step's lambda now has a comment holding the sub-step line as written in the spec, like the calls of regular steps.
- **⚠️ BREAKING:** The `@BeforeEach` method generated for a Background no longer takes a `TestInfo` it doesn't use. Like a scenario's test method, it declares `TestInfo` only when one of its steps needs it. Test classes that override or call `background(TestInfo testInfo)` or `ruleBackground(TestInfo testInfo)` need the parameter removed.
- **⚠️ BREAKING:** A keyword synonym can no longer start with `!`, which now opens a vertical table. The build fails with a message asking for the synonym to be written without the `!`.
- In the execution report, the DocString of a step that never ran now ends with a line break, like the DocString a step receives when it runs.

### Fixed

- A sub-step's own data table is now passed to its step method; the generated call used to leave it out.
- A `$` in a data table cell no longer breaks generation with the `LIST_OF_MAPS` and `CUCUMBER_DATA_TABLE` data table types.
- A row class from the base class whose fields aren't all private, such as one with a `public final` field, is now used to build a step's data table. Such a class used to be passed over, and the generated test didn't compile.
- In the execution report, the steps after a composite step now carry their own spec lines. They used to show the text of the step before them, and the composite step listed the test's internal state among its arguments.

### Removed

## [2026.51.0] - 2026-11-08

### Added

- The new `keywordLanguages` option sets which languages' keywords a spec without a `# language:` header may use — for example `keywordLanguages = {KeywordLanguage.ENGLISH, KeywordLanguage.GERMAN}` — and the keywords of the listed languages can be mixed freely, even from one line to the next. A header still wins, and the default stays English only. Execution reports show each step as the spec writes it, whichever language its keyword is in.
- The new `keywordSynonyms` option gives any Gherkin keyword your team's own words — for example `@KeywordSynonym(keyword = GherkinKeyword.GIVEN, synonyms = "Assuming")` makes `Assuming a cart` a Given step. Synonyms are accepted next to a keyword's usual words, or instead of them with `replace = true`, in every spec, including those with a `# language:` header.

### Changed

- Build errors about a spec's content, such as an `And` step with no step before it, now start with the path of the spec file they come from — for example `In spec file - 'com/example/Cart.feature': …` — so it is clear which file to fix.
- A spec line that can't be read where it stands now fails the build with an error naming the line, what was found there and what was expected instead — for example `Line - 4 can't be read: found 'Invalid user clicks button', but expected a step, a table, a doc string, tags, or an Examples, Scenario or Rule line`. This replaces the vague `Unable to parse Feature` error, and a doc string that is never closed is now reported as such.

### Fixed

- Spec files with a `# language:` header now handle step keywords of several words, such as `Gegeben sei` or `Etant donné qu'`, which used to leave part of the keyword in step method names, and composite steps, which used to fail the build. The steps' methods get their correct names, so implementations of the old names need renaming. A header naming a language Gherkin doesn't have now fails with an error naming the file, line and language, rather than a vague parse error.
- Execution reports now show the step text of specs that use `stripPatterns` or `stripBetweenPatterns`, with the stripped text left out just as in the generated code. Such scenarios used to be reported with no step text at all.

### Removed

## [2026.50.0] - 2026-11-04

### Added

- The test class that runs a generated abstract class is now shown under the spec's own name, followed by the class name — for example `Feature: Shopping cart (ShoppingCartTest)` — in the IDE's test runner and in build reports, matching the `Rule:` and `Scenario:` entries below it. Putting your own `@DisplayName` on that class still overrides it.
- A spec file can now hold several Features (or Abilities, Business Needs and other synonyms) one after another, so related specs can be drafted, reviewed and run together before each moves into its own file. Each one becomes a nested class of the single generated test class, and they share its step methods.
- The new `emptySpecBehavior` and `tagForEmptySpecs` options set what happens to a Feature with no scenarios or Rules yet in such a file, just as `emptyRuleBehavior` and `tagForEmptyRules` do for an empty Rule. By default its placeholder test fails and is tagged `new`.

### Changed

- **⚠️ BREAKING:** The `SKIP` value of `emptyScenarioBehavior`, `emptyRuleBehavior` and `unimplementedStepBehavior` is now called `ABORT`, because the generated test is reported by JUnit as aborted, not skipped. What the generated tests do is unchanged, but any configuration that uses `SKIP` has to switch to `ABORT` before it compiles again.

### Fixed

- Spec files written in a language other than English (chosen with a `# language:` header) now generate their tests instead of failing on step keywords such as `Angenommen`. Their Rules also keep their own keyword in the test name, for example `Regel: …` rather than `Rule: …`.

### Removed

## [2026.49.0] - 2026-09-30

### Added

### Changed

- **⚠️ BREAKING:** The execution report is now named after the test class that ran rather than the spec file, so a spec run by more than one concrete test class produces a report for each instead of the last run silently replacing the others. Reports move from `specbinder-reports/<spec path>.json` to `specbinder-reports/<package>/<ClassName>.json` and the report schema version is now 9, so anything reading the old location needs updating; reports already on disk are left behind until the next clean build

### Fixed

### Removed

## [2026.48.0] - 2026-09-16

### Added

### Changed

- Execution reporter: `executedAt` in the per-feature JSON report now names the most recent moment among the scenarios the report holds, rather than the oldest. Since a run's own results are always newer than anything carried over from an earlier one, the field now reads as when the report was last brought up to date — the natural thing to show against a spec — where previously re-running a single scenario left the header pinned to whichever scenario had gone longest without running. Consumers displaying this as a "last run" time no longer need to derive it from the scenarios themselves. An outline node's moment likewise comes from its most recent example row instead of its earliest

### Fixed

- `@Gherkin2JUnitOptions(addCucumberStepAnnotations = true)` no longer fails the build when a step's quoted parameter sits directly against punctuation or against another parameter — for example `Given user "Bob", aged "thirty"`, `Then the order is "confirmed".` or `Given the full name is "Ada" "Lovelace"`. Generation aborted with an `unused arguments: expected N, received N+1` error, because the pattern written into the generated step annotation only recognised a parameter with whitespace on both sides — leaving the annotation one capture group short for every parameter that touched a comma, a full stop, a percent sign, or the parameter beside it. The failure was expensive to trace, since it aborts processing before any class is written and so surfaces as unrelated files missing their generated classes rather than as an error against the step responsible. Every parameter now becomes its own `(?<pN>.*)` capture group wherever it sits in the step text

### Removed

## [2026.47.0] - 2026-09-02

### Added

- Execution reporter: re-running only part of a spec — a single scenario, a single Rule, or one example row of a Scenario Outline — now folds that run's results into the per-feature JSON report already on disk instead of replacing the file. Previously any partial run left behind a report describing only what had just run, discarding every other scenario's outcome, so keeping a complete picture meant re-running the whole spec every time. A scenario that did not run keeps the outcome of its last execution, and the report's summary, start time and total duration are re-derived from everything the merged report holds. Results are matched to scenarios by position and by content together, because neither survives editing on its own: a scenario that moved keeps its outcome, one whose own steps changed keeps the hash recorded against it so a consumer can still tell the outcome describes an older version, and one deleted from the spec is dropped rather than lingering as a failure nothing can clear. Example rows are matched on their values rather than their place in the `Examples` table, so reordering the table does not shuffle outcomes between rows, and a row no longer in the table takes its result with it; the merged rows are laid out in the order the table now reads. Merging happens only when the file on disk fits the run — readable, describing this same feature, and carrying the current report schema version — so a stale or foreign report is replaced rather than allowed to contribute results. A full run needs no special handling and produces exactly what it did before

### Changed

- `@Gherkin2JUnitOptions(emitScenarioHash = ...)` now defaults to `true`, so every generated `@Test` and `@ParameterizedTest` method carries a `@ScenarioHash` annotation unless the option is explicitly set to `false`. The option had quietly grown into far more than its name suggests: with it switched off the execution report also loses the original Gherkin step text, a Scenario Outline's template steps and its typed step arguments, and any way to tell an outcome recorded against an older version of a scenario from one describing the spec as it stands today — so the previous default handed most projects a materially thinner report than they had any reason to expect. Existing projects need no source change and the generated tests behave exactly as before; only something pinning the exact text of a generated class or the exact JSON of an execution report will notice the added annotation and the richer report. Set `emitScenarioHash = false` on the marker class to keep the previous output. The processor's verbose startup log reports the new default accordingly

### Fixed

### Removed

## [2026.46.0] - 2026-08-29

### Added

- **(experimental)** New opt-in `@Gherkin2JUnitOptions(stripBetweenPatterns = {...})` option that declares the two ends of a span of spec file text as separate patterns — `@StripBetween(start = "...", end = "...")` — and strips everything from the start marker to the end marker, markers included. It is the safer companion to `stripPatterns` for deleting text retired by an issue, such as `<REMOVED BR-789>legacy discount </REMOVED BR-789>`. Expressing the same span as a single regex has three traps that each produce a successful build with quietly wrong output: forgetting the dot-all flag makes a span crossing a newline silently fail to match; a greedy quantifier makes the span run to the last closing marker in the file, deleting everything in between; and an unclosed marker simply does not match. Declaring the ends separately removes the first two entirely, because the span is located by position rather than by one regex — so neither pattern needs a flag to cross lines, and each start always pairs with the nearest following end. A span may wrap whole Gherkin constructs such as several steps, an entire Scenario, or table rows; nesting is not supported, and a start with no following end leaves the text untouched. These pairs are applied before `stripPatterns`, so a span still disappears wholesale even when a pattern there would also have matched its markers individually; the default is an empty list, which leaves the spec file untouched

### Changed

### Fixed

### Removed

## [2026.45.0] - 2026-08-24

### Added

- Execution reporter: a Scenario Outline in the per-feature JSON report now carries a `templateSteps` array on the outline node — a single view of the outline's own steps with their `<>` placeholders intact, each entry pairing the called `methodName` with the original Gherkin `text`. A template step whose spec has a trailing DocString or DataTable also carries it as a typed `arguments` entry in template form — placeholders left unresolved, and DataTables keyed by their column headers without the runtime `columns` mapping since no row object is bound to the template. This complements the per-row `examples`, which resolve those placeholders to concrete values, so consumers can render the outline template once instead of re-deriving it from every row. Gated on the same scenario-hash match as step `text`; omitted when the hash is absent or the spec has been edited since the test was generated
- Execution reporter: a Scenario Outline in the per-feature JSON report now carries an aggregate `status` on the outline node, rolled up from its example rows worst-first — failed if any row failed, else aborted if any row aborted, else skipped if any row was skipped, else passed. Previously the outline node had no status of its own, so consumers had to derive one from the rows; an outline whose rows all passed could be shown as not-executed
- **(experimental)** New opt-in `@Gherkin2JUnitOptions(stripPatterns = {...})` option that strips matching text out of a spec file before it is turned into test code. Teams that annotate specs with revision markers tying wording back to an issue tracker — for example `<CHANGED BR-123>premium</CHANGED BR-123>` or `<REMOVED BR-789>legacy discount </REMOVED BR-789>` — previously found those markers reaching the generated code: they became part of step method names, so adding or editing a marker renamed an abstract step method and broke the hand-written test class implementing it, and they corrupted field names derived from data table headers and emitted unbalanced HTML into JavaDoc. Every match of every configured regular expression is removed, so the shape of the pattern decides what disappears: match only a marker and the text it wrapped survives, match an opening marker through a closing marker and the wrapped text goes with it. Text is stripped everywhere it can appear — step text, Feature/Rule/Scenario names, descriptions, doc strings, data tables and `Examples` tables, including header cells. A pattern may wrap whole Gherkin constructs such as several steps, an entire Scenario, or table rows; any line left holding only whitespace is dropped, so removing a table row does not leave a gap that would break the table, though this shifts the source line numbers of everything below it. Patterns are applied in the order declared, which matters when they overlap — a marker-only pattern listed first can strip the markers a wrapping pattern was relying on, so list wrapping patterns first. A match that takes all of a step’s text but leaves its keyword behind fails the build with a message naming the line; the default is an empty list, which leaves the spec file untouched

### Changed

- The `@BeforeEach` method generated from a feature-level `Background` is now named `background` (previously `featureBackground`). Rule-level background methods are unchanged (`ruleBackground`)
- Internal terminology cleanup: the annotation processor's internal identifiers and comments that still used the old "inject" wording were renamed to "resolved" (e.g. the trailing parameters propagated from a matched base step method), completing the alignment behind the earlier `@JUnitInject` → `@JUnitResolved` rename. No behavior or public API change
- **⚠️ BREAKING:** Scenario Outline example rows are now named `Example: [...]` instead of `Example 1: [...]` — the row number was dropped from the generated `@ParameterizedTest` display name, so IDE/CI test output and the `displayName` in execution reports no longer include it. Tooling that matches on the `Example N:` prefix must be updated; rows remain distinguishable by their `[argument = value, ...]` suffix

### Fixed

- Execution reporter: per-step outcomes are now captured for tests that use a per-class test-instance lifecycle (JUnit's `@TestInstance(Lifecycle.PER_CLASS)`, such as a base class with a non-static `@BeforeAll`). Previously every step in such a feature was reported as `skipped` in the JSON report even when it actually ran and passed or failed; now each step's true status, timing, and error are recorded just as they are under the default per-method lifecycle

### Removed

- **⚠️ BREAKING:** Execution reporter: the `sourceLine` field has been removed from every node of the per-feature JSON report — scenarios, Scenario Outlines, example rows and Rules. The field could only ever be populated when the generated test code carried a source-line marker, which generation does not produce, so in practice it was absent from real reports and present only in hand-written test classes. Scenarios and Rules are no longer re-sorted by source line either; they now appear in the order they executed, which for generated code is spec order. Tooling reading `sourceLine` should locate a scenario by its `scenarioHash` or its `id` instead

## [2026.44.0] - 2026-07-11

### Added

- The `@Gherkin2JUnit` path now accepts a leading `./` to anchor matching at the annotated class's own package directory instead of the classpath root — for both glob patterns (e.g. `"./**/*.feature"`) and individual files (e.g. `"./Cart.feature"`). This lets a marker class pick up the feature files sitting alongside it without repeating its full package path; generated class names and packages still mirror each matched file's real location. A `./` pattern that matches nothing reports the pattern exactly as written
- New opt-in `@Gherkin2JUnitOptions(skipUnchangedSpecs = true)` flag that skips regenerating a test class when none of its generation inputs have changed since it was last generated — cutting wasted work on incremental builds for projects with many feature files. The generator stamps each generated class with a `@SourceTimestamp` recording the newest last-modified time across the spec file, the marker class, and the marker's class hierarchy (where options typically live, so editing options forces regeneration); on a later run it re-stamps only when that value has advanced. A previously generated class that is missing or carries no recorded timestamp — for example after a clean build — always regenerates, so the optimization never leaves stale output behind. Detection follows the newest input time, so a change that does not advance it (such as a `git checkout` of an older revision) is not picked up; the default remains `false`

### Changed

- `@Gherkin2JUnitOptions(skipGenerationForTags = ...)` now keeps tagged Scenarios and Rules visible in the generated test class as skipped tests instead of omitting them entirely: the `@Test` method is still generated with its Gherkin steps rendered as a comment, and its body reports the test as skipped via `Assumptions.assumeTrue(false, ...)`; a tagged Rule's nested class is generated with each of its scenarios skipped this way. A tagged Feature generates no test class at all — the whole feature is dropped from generation. This surfaces manual or work-in-progress items as skipped in test reports rather than silently disappearing from the suite
- The `@ScenarioHash` value now ignores inter-word whitespace within a step, so steps that differ only in the number of spaces between words produce the same hash — matching the existing behavior where blank lines between steps and the step keyword (`Given`/`When`/`Then`/`And`/`But`/`*`) already have no effect. Downstream tooling comparing hashes against live source no longer sees spurious changes from cosmetic re-spacing

### Fixed

- Execution reporter: a hand-written `@BeforeEach` lifecycle method on a base or marker class (for example a `setUp()` that builds a test fixture) is no longer mistaken for a Gherkin `Background`. Only `@BeforeEach` methods on SpecBinder-generated test classes contribute background steps now, so infrastructure setup — and any non-serializable values it passes around — no longer leak into the per-feature JSON report as spurious background steps or step arguments
- Execution reporter: the per-feature JSON report is now written atomically — serialized in full, then moved into place — so a failure partway through serialization can no longer leave a truncated, unparseable report on disk. A previously written valid report survives intact, and a consumer reading the file never observes a partially written report
- Gherkin description text (under a Feature, Rule, Scenario, or Background) that contains a `*/` sequence — for example a glob pattern such as `**/*.feature` — no longer produces uncompilable generated test code. Such descriptions are rendered as a JavaDoc comment by default, and the sequence previously closed that comment early; it is now emitted so it stays inside the comment and reads as written

### Removed

## [2026.43.0] - 2026-06-28

### Added

- Execution reporter: each step in the per-feature JSON report now carries a `publishedReporterEntries` array of `TestReporter.publishEntry(...)` calls made from that step's code, each with its key, value, and timestamp — so structured per-step diagnostics flow through to downstream tooling alongside status and timing
- Execution reporter: each step in the per-feature JSON report now carries a `text` field with the original Gherkin line (keyword + spec text verbatim) for Backgrounds, scenarios, and Scenario Outline example rows — so consumers can render a readable Given/When/Then trace without re-parsing the `.feature` file; omitted when the spec has been edited since the test was generated
- Execution reporter: each entry of a step's `arguments` array now self-describes its Gherkin kind via a `{type, value}` envelope — `type` is one of `simple`, `docString`, or `dataTable`. DocString entries additionally carry the opening-fence media-type identifier (e.g. `html` from `"""html`) on a `mediaType` field. DataTable entries additionally carry a `columns` array of `{header, field}` pairs in source-file column order, so consumers know both the spec-verbatim column heading and the JSON key used in each row — useful when SpecBinder rewrites multi-word headers like `User Name` to `userName`. Gated on the same scenario-hash match as `text` stamping; on a mismatch or absent hash, `arguments` stay as today's bare runtime values
- New opt-in `@Gherkin2JUnitOptions(descriptionAsAnnotation = true)` flag that emits Gherkin description text (under Feature / Rule / Scenario / Background) as a runtime-retained `@Description("""…""")` annotation on the corresponding generated class or method — placed immediately below `@DisplayName` — instead of the default JavaDoc block, so downstream tooling can read the description at runtime via reflection. The two emission modes are mutually exclusive; the default remains JavaDoc and existing projects see no change
- Execution reporter: when `descriptionAsAnnotation` is enabled, the per-feature JSON report now carries the Gherkin description text on a new `description` field at the Feature, Rule, and Scenario level (including the Scenario Outline parent — example rows share the parent's description) — so consumers can render the full Gherkin context next to each heading without re-parsing the `.feature` file; omitted when the option is off or the element has no description
- Execution reporter: steps marked `skipped` (because an earlier step in the same scenario failed) now also carry their `arguments` array in the per-feature JSON report, populated from the parsed `.feature` / `.specb` source instead of from a runtime call — so consumers can render the same DocString body, DataTable rows, and quoted inline values they would have seen had the step actually run. Excludes Scenario Outline example rows, whose spec text carries `<placeholder>` tokens rather than per-example values; gated on the same scenario-hash match as `text` stamping
- DocStrings that would exceed the JVM's per-string-literal byte limit (65535 bytes for one constant-pool entry) are now automatically emitted as multiple plain string-literal chunks joined at runtime via `String.join("", …)`, so generated test classes compile even when an individual DocString — e.g. a base64-encoded fixture or snapshot image — is very large. The `+` operator can't serve this purpose because javac compile-time-folds adjacent string-literal `+` expressions back into a single constant-pool entry; `String.join` defers concatenation to runtime so each chunk stays its own constant. Below the configurable cap the existing single Java text-block emission is preserved unchanged. A new `@Gherkin2JUnitOptions(maxStringLiteralBytes = N)` option configures the cap (default 65000, just under the JVM hard limit); tests can lower it to exercise the chunking with small inputs

### Changed

- **⚠️ BREAKING:** The `@JUnitInject` marker annotation has been renamed to `@JUnitResolved`, aligning with JUnit's own "parameter resolution" terminology (its `ParameterResolver` extension point) rather than implying dependency injection. Its behavior is unchanged — mark a custom resolver-supplied step-method parameter, or its type, so the parameter is propagated to the generated test method. Update any `import dev.specbinder.annotations.JUnitInject;` and `@JUnitInject` usages to the new name
- Class-level `@DisplayName` on the generated test class now reflects the Feature title line (e.g., `Feature: Shopping Cart`) instead of the annotated class name, matching the convention already used for `Rule:` and `Scenario:` `@DisplayName` values; when `addSourceLineNumbers` is enabled the line number is included as `Feature [N]: ...`. The class-level JavaDoc now contains only the feature description lines and is omitted entirely when the feature has no description, so reports and generated code read consistently with the Gherkin source
- Execution reporter: the per-feature JSON report's top-level `displayName` now reflects the Gherkin Feature title regardless of whether SpecBinder runs in concrete or abstract generation mode — in abstract mode the reporter now walks the JUnit test class's superclass chain to read the generated class's `@DisplayName` rather than falling back to the user-written concrete subclass's simple name
- Execution reporter: the per-feature JSON report's `generatedClass` field has been renamed to `testClass`, to accurately reflect that it names the test class that was actually run — which is not always the same as the generated class
- Execution reporter: per-feature JSON report's `schemaVersion` bumped from 6 to 8 to reflect the new typed-arguments envelope shape and the renamed `testClass` field
- **⚠️ BREAKING:** The default value of `@Gherkin2JUnitOptions(useCucumberAnnotationsForStepMatching = ...)` has been flipped from `true` to `false`. By default the generator now matches existing step implementations in the base/marker class by method name only, ignoring `@Given`/`@When`/`@Then` annotation values. Projects that relied on annotation-pattern matching — typically when migrating from Cucumber and keeping descriptive method names — must now opt back in with `@Gherkin2JUnitOptions(useCucumberAnnotationsForStepMatching = true)`, otherwise those steps will no longer be recognised as implemented and will be (re)generated

### Fixed

- Execution reporter: per-step `arguments` no longer accumulate nested `{type, value, …}` wrappers when the feature has Gherkin Rules — previously each Rule's `@Nested` JUnit class triggered an extra finalisation pass that re-wrapped the already-wrapped arguments, producing JSON like `value: {type: docString, value: {type: docString, value: …}}` with depth equal to (number of Rules + 1)

### Removed

## [2026.42.0] - 2026-06-04

### Added

- Propagation of JUnit 5's built-in injected parameters (`TestInfo`, `TestReporter`, `@TempDir Path` / `@TempDir File`) from base step methods through to the generated `@Test` / `@BeforeEach` / `@ParameterizedTest` methods — declared on the step method signature in the base/marker class, they are auto-forwarded on the step call and aggregated (deduplicated by name) across all steps of the enclosing scenario or background, with `@TempDir` and any other parameter annotations preserved verbatim on the generated method parameter
- New `@JUnitInject` marker annotation (`@Target({PARAMETER, TYPE})`) that extends the same propagation to custom user-defined types resolved by a JUnit `ParameterResolver` — placed on the parameter directly or once on the type's class declaration; works in concrete and abstract generation modes, in scenarios, scenario outlines, and backgrounds; all non-`@JUnitInject` annotations on the source parameter are preserved verbatim so the user's resolver can observe them at runtime

### Changed

### Fixed

### Removed

## [2026.41.0] - 2026-06-03

### Added

### Changed

### Fixed

### Removed

## [2026.40.0] - 2026-06-03

### Added

### Changed

### Fixed

### Removed

## [2026.39.0] - 2026-05-25

### Added

- Automatic wrapping of Gherkin values in a domain value object's static factory method when the target parameter or DataTable column maps to a non-enum custom type — covers quoted step parameters and `LIST_OF_OBJECT_PARAMS` cell values, including overload disambiguation by inferred value type with a unique-`String`-factory fallback

### Changed

- Default value of `@Gherkin2JUnitOptions.shouldBeAbstract` flipped from `false` to `true`, making abstract test class generation the new default — opt back into concrete generation with `@Gherkin2JUnitOptions(shouldBeAbstract = false)`

### Fixed

### Removed

## [2026.38.0] - 2026-05-05

### Added

- Execution reporter: a JUnit 5 extension that captures hierarchical execution results (feature, rule, scenario, step) and writes per-feature JSON reports to `target/specbinder-reports/`
- Step-level reporting via ByteBuddy bytecode instrumentation — intercepts step method calls at runtime to track individual step status, timing, and errors without requiring source-level changes
- Bytecode call-site scanner that discovers ordered step method sequences from generated test class bytecode

### Changed

- Scenario test methods inside rule nested classes are now named `rule_N_scenario_M` instead of `scenario_M` to include the rule index prefix

### Fixed

- DataTable object type naming when step text ends with non-alphanumeric characters (e.g., `"Given the following reports :"` with a trailing space before the colon)

### Removed

## [2026.37.0] - 2026-04-06

### Added

### Changed

- automated tests setup
- Simplified GitHub Release creation step in the release workflow

### Fixed

### Removed

## [2026.34.0] - 2026-04-06

### Added

### Changed

### Fixed

### Removed

## [2026.33.0] - 2026-04-06

### Added

### Changed

- Upgraded GitHub Actions to v5 to resolve Node.js 20 deprecation warnings

### Fixed

- Excluded auto-generated source code archives from GitHub Releases

### Removed

## [2026.32.0] - 2026-04-06

### Added

### Changed

- Upgraded GitHub Actions to v5 to resolve Node.js 20 deprecation warnings

### Fixed

- Excluded auto-generated source code archives from GitHub Releases

### Removed

## [2026.31.0] - 2026-04-06

### Added

### Changed

### Fixed

- Fixed GitHub Release creation failing due to shell interpretation of backticks in changelog notes

### Removed

## [2026.30.0] - 2026-04-06

### Added

- Support for escaping spaces and backslashes inside DocString step argument types

### Changed

- Adopted calendar year as the major version in the versioning scheme (e.g., `2026.30.0`)
- Excluded source code archives from GitHub Releases

### Fixed

### Removed

## [0.29.0] - 2026-04-06

### Added

### Changed

### Fixed

- Fixed release profile running on child modules by adding `inherited=false`

### Removed

## [0.28.0] - 2026-04-06

### Added

- Support for escaping spaces and backslashes in Gherkin elements
- Automated release workflow via GitHub Actions triggered by `rc` tag push
- Changelog stamping as part of the release process

### Changed

- Moved to automated versioning process with minor version increments

### Fixed

### Removed
