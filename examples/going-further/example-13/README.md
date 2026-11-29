# Example 13: Several Specs in One File

Demonstrates a spec file holding **several specs**: more than one `Feature:` line, or `Ability:`, `Business Need:` or
another synonym, one after another. Related specs can be drafted, reviewed and run together this way before each one
moves into a file of its own. The file still gives one generated class, and each spec becomes a `@Nested` class of it.

## What this demonstrates

- Three specs in `Library.specb` — the Features "Borrowing books", "Returning books" and "Reserving books"
- One generated class, `LibraryScenarios`, with a `@Nested` class for each spec: `Feature_1`, `Feature_2`, `Feature_3`
- Step methods shared by all the specs — `"Sam" is a member of the library` and
  `"Pride and Prejudice" should be on the shelf` are written in two specs and implemented once
- A `Background` in each spec, which runs only before the scenarios of its own spec
- Rules nested in the class of their spec, numbered from 1 within each spec — `Feature_1_Rule_1`, `Feature_2_Rule_1`
- Scenario methods named after their spec — `feature_1_scenario_1`, `feature_2_rule_1_scenario_1`
- A tag above a spec's keyword line — `@smoke` on "Returning books" — on that spec's nested class only
- A spec with no scenarios yet — "Reserving books" — which gets a placeholder test tagged `new`, reported as aborted
  because of `emptySpecBehavior = ABORT`

No option turns this on: a second `Feature:` line at the top level starts a new spec.

## The spec file

```gherkin
Feature: Borrowing books
  As a library member
  I want to borrow books
  So that I can read them at home

  Background:
    Given "Sam" is a member of the library
    And the library has a copy of "Pride and Prejudice"

  Scenario: Borrowing a book that is on the shelf
    ...

  Rule: A member can have at most 3 books on loan at a time
    ...

@smoke
Feature: Returning books
  Books come back at the front desk or through the return slot, and go back on the shelf the same day.

  Background:
    Given "Sam" is a member of the library
    And "Sam" has borrowed "Pride and Prejudice"

  Scenario: Returning a book on time
    ...

  Rule: A book kept longer than 21 days costs 0.20 for each extra day
    ...

Feature: Reserving books
  As a library member
  I want to reserve a book that is out on loan
  So that I get the book next when it comes back
```

## The generated class

```java
public abstract class LibraryScenarios extends LibrarySpecs {
    public abstract void $p1IsAMemberOfTheLibrary(String p1);   // used by two specs, declared once
    public abstract void $p1ShouldBeOnTheShelf(String p1);      // used by two specs, declared once
    // ... the other step methods

    @Nested @Order(1) @DisplayName("Feature: Borrowing books")
    public class Feature_1 {
        @BeforeEach public void background() { ... }
        @Test public void feature_1_scenario_1() { ... }

        @Nested @Order(1) @DisplayName("Rule: A member can have at most 3 books on loan at a time")
        public class Feature_1_Rule_1 {
            @Test public void feature_1_rule_1_scenario_1() { ... }
        }
    }

    @Nested @Order(2) @Tag("smoke") @DisplayName("Feature: Returning books")
    public class Feature_2 { ... }

    @Nested @Order(3) @Tag("new") @DisplayName("Feature: Reserving books")
    public class Feature_3 {
        @Test
        public void noScenariosInSpec() {
            Assumptions.assumeTrue(false, "Feature has no scenarios");
        }
    }
}
```

Each nested class is named after the spec's keyword and the spec's position in the file. The user story or other
description lines under a keyword line become the JavaDoc of that spec's nested class. `LibraryScenarios` itself has
no `@DisplayName`, so test reports show the test class by its own name, `LibraryTest`, with one entry per spec below it.

## The marker class

```java
@Gherkin2JUnit
@Gherkin2JUnitOptions(emptySpecBehavior = ABORT)
public abstract class LibrarySpecs {
}
```

The bare `@Gherkin2JUnit` discovers the co-located `Library.specb` by convention. `emptySpecBehavior = ABORT` is only
for "Reserving books": by default, the placeholder test of a spec with no scenarios fails.

## Class hierarchy

```
LibrarySpecs.java              (marker, @Gherkin2JUnit + emptySpecBehavior = ABORT)
  └→ LibraryScenarios.java     (generated, abstract — the step methods, and one @Nested class per spec)
      └→ LibraryTest.java      (your concrete class, implements the steps of all three specs — the class JUnit runs)
```

## Files

| File | Purpose |
|------|---------|
| `src/test/java/.../Library.specb` | The spec file, holding three Features |
| `src/test/java/.../LibrarySpecs.java` | Marker class, setting `emptySpecBehavior = ABORT` for the draft spec |
| `src/test/java/.../LibraryTest.java` | Concrete test implementing the steps of all three specs against `Library` |
| `src/main/java/.../Library.java` | Tiny in-memory library: members, copies on the shelf, loans and fines |
| `pom.xml` | Enables test execution |

## Run it

With Java 21 or newer, from the repository root:

```bash
./mvnw -pl examples/going-further/example-13 -am test
```

Maven reports **5 tests run, 1 skipped**: the four scenarios pass, and the placeholder test of "Reserving books" is
aborted, which Maven counts as skipped. A failure fails the build. The generated class is in
`target/generated-test-sources/test-annotations/`.

The `@smoke` tag is on the nested class of "Returning books" only, so filtering by the tag runs that spec alone — its
two scenarios:

```bash
./mvnw -pl examples/going-further/example-13 -am test -Dgroups=smoke
```
