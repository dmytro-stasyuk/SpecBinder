# Example 4: SpecBinder Execution Reporter

This example showcases the `dev.specbinder:execution-reporter` module — a JUnit 5 extension that
writes one JSON file per feature under the project's build output directory. It is switched on with the
`enableExecutionReports` option on the marker class.

## Run it

```bash
mvn test
```

After the run, look at:

```
target/specbinder-reports/dev/specbinder/examples/goingfurther/reporter/ShoppingCartTest.json
```

## What's in the report

The feature is crafted to exercise the listener's main code paths:

- Several plain scenarios that pass (real assertions in `ShoppingCartTest` against an in-memory `Cart`).
- One scenario that intentionally asserts the wrong total → `status: "failed"`, `error` block populated.
- One scenario whose `Given` step calls `Assumptions.abort(...)` → `status: "aborted"`.
- A `Rule` with two scenarios → routed under the spec's `rules[]` branch.
- A `Scenario Outline` with three example rows → represented as a `scenarioOutline` node with
  three entries inside `examples[]`, each carrying its own `examplesRow` map.

The schema is hierarchical:

```text
report            ← the run: when it ran, for how long, and the summary of every result
└── specs[]       ← one entry per spec in the file, here the one Feature
    ├── scenarios[]   ← plain scenarios + Scenario Outlines under the spec directly
    └── rules[]
        └── scenarios[]   ← scenarios that live under a Rule
```

A spec file holding several specs — several `Feature:` or `Ability:` blocks — gets one entry in `specs[]` for each,
in the file's order. Every node — spec, rule, scenario, outline, example — uses the same `displayName` field name.

## Generation options

```java
@Gherkin2JUnitOptions(enableExecutionReports = true, descriptionAsAnnotation = true)
```

- **`enableExecutionReports = true`** registers the execution reporter on the generated class, so every
  run of the spec writes its report. See *How activation works* below.
- **`descriptionAsAnnotation = true`** emits Gherkin descriptions (Feature / Rule / Scenario) as
  runtime-retained `@Description` annotations, which the reporter surfaces as `description` fields in
  the JSON. It defaults to `false`. This feature's `Feature:` and `Rule:` blocks both carry a
  description to show it at two levels.

**`emitScenarioHash`** needs no entry above: it is on by default. It stamps each scenario with a
`@ScenarioHash` (a hash of its executable steps) for spec-drift detection, and carries the report's
verbatim Gherkin step `text` and typed `arguments` — both gated on the hash still matching the
source spec file.

## How activation works

Add `dev.specbinder:execution-reporter` as a `test`-scope dependency (it brings in `annotations`, so it can take
that dependency's place), then set `enableExecutionReports = true` in the marker class's `@Gherkin2JUnitOptions`.
The generated `ShoppingCartScenarios` then carries `@ExtendWith(SpecBinderReporter.class)`. `SpecBinderReporter` is a
JUnit 5 extension, and because `@ExtendWith` is `@Inherited`, the concrete `ShoppingCartTest` that JUnit runs
inherits it, so one option covers the whole feature. The report is named after that concrete class. Only classes
carrying the extension produce a report — every other test is left untouched.

Without the `execution-reporter` dependency, the generated class doesn't compile: it fails with "cannot find symbol:
class SpecBinderReporter". The SpecBinder IntelliJ plugin shows a spec's report only when this option registered the
reporter; a reporter registered by hand still writes reports, but the IDE shows its own test results instead.

## Class hierarchy

```
ShoppingCartFeature.java          (marker, @Gherkin2JUnit + enableExecutionReports = true)
  └→ ShoppingCartScenarios.java   (generated, abstract — @ExtendWith(SpecBinderReporter.class),
                                   @Description and @ScenarioHash on each scenario)
      └→ ShoppingCartTest.java    (your concrete class, implements the steps — the class JUnit runs)
```

## Files

| File | Purpose |
|------|---------|
| `src/test/java/.../ShoppingCart.specb` | The spec, co-located with its marker |
| `src/test/java/.../ShoppingCartFeature.java` | Marker class enabling the reporter and `descriptionAsAnnotation` |
| `src/test/java/.../ShoppingCartTest.java` | Concrete test implementing the steps — including the failing and aborted ones |
| `src/test/java/.../Cart.java` | Tiny in-memory cart used by the steps |

## Note on `skipped` status

This example doesn't include a `skipped` scenario because SpecBinder doesn't currently translate
a Gherkin `@disabled` tag to JUnit's `@Disabled`. The listener's `skipped`-status code path is
verified by the unit tests in the `execution-reporter` module itself.
