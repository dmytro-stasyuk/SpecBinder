# Example 12: Vertical Data Tables

Demonstrates **vertical data tables**: a data table whose first row opens with `!` instead of `|` is read vertically.
The names run down the first column, and each further column — a **value column** — is one record. A customer with
eleven details needs eleven columns written normally, and only two written vertically. The step method receives the
same records either way.

## What this demonstrates

- A vertical table with one value column — Alice's eleven details, in the `Background`
- A vertical table with two value columns, which gives two records — Bob and Carol
- A normal table and a vertical table sharing `CustomersParam`, because the text of their steps ends with the same
  word; a column that a table leaves out is `null` in that table's records
- `Examples` placeholders in the value cells of a vertical table, in a `Scenario Outline`
- A composite step's sub-steps reading the values of its vertical table by name — `"<$street>"`, `"<$city>"`
- `@ExtendWith(SpecBinderReporter.class)` recording each vertical table with the same data as the table written
  normally

No option turns vertical tables on: a table whose first row opens with `!` is read vertically wherever it is written.

## The same table, two layouts

Written normally, Alice's details need a table wider than most editor windows:

```gherkin
Given the shop has these customers:
  | first name | last name | email                    | phone            | date of birth | street          | city   | postcode | country        | tier | newsletter |
  | Alice      | Martin    | alice.martin@example.com | +44 20 7946 0018 | 1988-03-14    | 12 Station Road | London | N1 9GU   | United Kingdom | gold | true       |
```

The spec writes the table vertically. Only the first row changes — a `!` takes the place of the first `|`:

```gherkin
Given the shop has these customers:
  ! first name    | Alice                    |
  | last name     | Martin                   |
  | email         | alice.martin@example.com |
  | phone         | +44 20 7946 0018         |
  | date of birth | 1988-03-14               |
  | street        | 12 Station Road          |
  | city          | London                   |
  | postcode      | N1 9GU                   |
  | country       | United Kingdom           |
  | tier          | gold                     |
  | newsletter    | true                     |
```

## How a vertical table is generated

The step method and the `Param` class are the ones the table written normally gives: the class is named after the
last word of the step text, with one field per name, and each value column becomes one record:

```java
public abstract void theShopRegistersTheseCustomers(List<CustomersParam> customers);

/*
 * When the shop registers these customers:
 *   ! first name    | Bob                    | Carol                   |
 *   | last name     | Turner                 | Evans                   |
 *   …
 */
theShopRegistersTheseCustomers(
        List.of(
                new CustomersParam("Bob", "Turner", "bob.turner@example.com", "+44 161 496 0754", "1975-11-02",
                        "8 Mill Lane", "Manchester", "M4 6FS", "United Kingdom", "silver", false),
                new CustomersParam("Carol", "Evans", "carol.evans@example.com", "+44 29 2018 0921", "1992-06-25",
                        "3 Bute Street", "Cardiff", "CF10 5AL", "United Kingdom", "bronze", true)
        ));
```

The comment above the call shows the table as written, with the `!`. The fields are typed as for a normal table:
`newsletter` holds `true` and `false`, so it is a `Boolean`.

`the shop should have these customers:` checks the customers with a normal table of three columns, and shares
`CustomersParam` with the vertical tables. `CustomerRecordsTest` compares only the columns the table has:

```gherkin
Then the shop should have these customers:
  | first name | email                    | city       |
  | Alice      | alice.martin@example.com | London     |
  | Bob        | bob.turner@example.com   | Manchester |
  | Carol      | carol.evans@example.com  | Cardiff    |
```

### In a Scenario Outline

A value cell holding only a placeholder gets the test method's parameter:

```java
public void scenario_2(String firstName, String lastName, String email, Boolean newsletter,
        String recipients) {
    /*
     * When a customer fills in the sign-up form:
     *   ! first name | <first name> |
     *   | last name  | <last name>  |
     *   | email      | <email>      |
     *   | newsletter | <newsletter> |
     */
    aCustomerFillsInTheSignUpForm(
            List.of(
                    new FormParam(firstName, lastName, email, newsletter)
            ));
    // ...
}
```

### With composite steps

With `enableCompositeSteps = true`, the sub-steps of a composite step refer to the values of its vertical table by
name. `"<$street>"` is the value next to `street`, which works when the table has a single value column; with more
value columns, `"<$street[1]>"` picks the second, counting from 0.

```java
$p1MovesToANewAddress("alice.martin@example.com",
        List.of(
                new AddressParam("27 Oak Avenue", "Leeds", "LS6 2AB", "United Kingdom")
        ), (p1, dataTable) -> {
    openTheChangeOfAddressFormFor$p1(p1);
    enter$p1AsTheStreet(dataTable.get(0).street());
    enter$p1AsTheCity(dataTable.get(0).city());
    enter$p1AsThePostcode(dataTable.get(0).postcode());
    enter$p1AsTheCountry(dataTable.get(0).country());
    saveTheChangeOfAddress();
});
```

## The marker class

```java
@Gherkin2JUnit
@Gherkin2JUnitOptions(enableCompositeSteps = true)
@ExtendWith(SpecBinderReporter.class)
public abstract class CustomerRecordsFeature {
}
```

The bare `@Gherkin2JUnit` discovers the co-located `CustomerRecords.specb` by convention. `enableCompositeSteps` is
only for the "A customer moves house" scenario.

## Class hierarchy

```
CustomerRecordsFeature.java          (marker, @Gherkin2JUnit + enableCompositeSteps = true + the reporter)
  └→ CustomerRecordsScenarios.java   (generated, abstract — one step method per step, as for normal tables)
      └→ CustomerRecordsTest.java    (your concrete class, implements the steps — the class JUnit runs)
```

## Files

| File | Purpose |
|------|---------|
| `src/test/java/.../CustomerRecords.specb` | The spec, with vertical tables in its Background, a Scenario, the Scenario Outline and a composite step |
| `src/test/java/.../CustomerRecordsFeature.java` | Marker class turning on composite steps and the execution reporter |
| `src/test/java/.../CustomerRecordsTest.java` | Concrete test implementing the steps against `CustomerRecords` |
| `src/main/java/.../CustomerRecords.java` | Tiny in-memory customer records, with a sign-up and a change of address form |
| `pom.xml` | Execution reporter dependency; enables test execution |

## Run it

With Java 21 or newer, from the repository root:

```bash
./mvnw -pl examples/going-further/example-12 -am test
```

All **4 scenario executions should pass** — two Scenarios and the Scenario Outline's two rows. A failure fails the
build. The generated class is in `target/generated-test-sources/test-annotations/`.

## Execution report

The run writes
`target/specbinder-reports/dev/specbinder/examples/goingfurther/verticaltables/CustomerRecordsTest.json`. A vertical
table is recorded with the same data as the table written normally: the names as the column headers, and one entry in
`value` per value column:

```json
{
  "methodName" : "$p1MovesToANewAddress",
  "text" : "When \"alice.martin@example.com\" moves to a new address:",
  "arguments" : [ { "type" : "simple", "value" : "alice.martin@example.com" }, {
    "type" : "dataTable",
    "columns" : [ { "header" : "street", "field" : "street" }, { "header" : "city", "field" : "city" },
                  { "header" : "postcode", "field" : "postcode" }, { "header" : "country", "field" : "country" } ],
    "value" : [ { "street" : "27 Oak Avenue", "city" : "Leeds", "postcode" : "LS6 2AB", "country" : "United Kingdom" } ]
  } ],
  "status" : "passed"
}
```
