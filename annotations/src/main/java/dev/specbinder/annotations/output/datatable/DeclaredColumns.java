package dev.specbinder.annotations.output.datatable;

/**
 * A data table row that names the fields its data table declares: the columns whose cells the row fills.
 *
 * <p>Several steps can pass their data tables as rows of one type while each table has only some of its columns. A
 * row's names tell a check which fields the spec mentions, so that it compares only those:
 * <pre>
 * Then the system has accounts:
 *   | name | email |
 *   | Bob  | null  |
 * </pre>
 * <pre>
 * assertThat(actual)
 *         .usingRecursiveComparison()
 *         .comparingOnlyFields(expected.declaredFieldNames())
 *         .isEqualTo(expected);
 * </pre>
 * A row declares a field when its cell is filled: with a value, {@code null}, {@code ""}, an Examples placeholder or a
 * reference to a composite step's value. A blank cell, and a column the table doesn't have, declare nothing.
 *
 * <p>The generated code builds each row through its constructor and chains the setter on it, naming the fields in the
 * order of the table's columns:
 * <pre>
 * new AccountsParam(
 *         "Bob",
 *         null,
 *         null
 * ).declaredFieldNames("name", "email")
 * </pre>
 * With {@link dev.specbinder.annotations.Gherkin2JUnitOptions#captureDeclaredDataTableColumns()
 * captureDeclaredDataTableColumns} the generated row types implement this interface. A row class of your own that
 * implements it gets each row's names whether that option is set or not. Keep the names in a {@code transient} field,
 * as the generated row classes do, so that the execution report leaves them out, and name your class as the type
 * argument, so that the setter returns it:
 * <pre>
 * public static class UserParam implements DeclaredColumns&lt;UserParam&gt; {
 *     private final String name;
 *     private final String email;
 *     private transient String[] declaredFieldNames;
 *
 *     public UserParam(String name, String email) {
 *         this.name = name;
 *         this.email = email;
 *     }
 *
 *     &#64;Override
 *     public String[] declaredFieldNames() {
 *         return declaredFieldNames;
 *     }
 *
 *     &#64;Override
 *     public UserParam declaredFieldNames(String... declaredFieldNames) {
 *         this.declaredFieldNames = declaredFieldNames;
 *         return this;
 *     }
 * }
 * </pre>
 * A record can't keep a value set after it is built, so a record of your own gets no names.
 *
 * @param <T> the row type implementing this interface, which the setter returns
 */
public interface DeclaredColumns<T extends DeclaredColumns<T>> {

    /**
     * Returns the Java names of the fields this row's data table declares, in the order of the table's columns.
     *
     * @return the names of the declared fields, or {@code null} for a row that wasn't built from a data table
     */
    String[] declaredFieldNames();

    /**
     * Sets the Java names of the fields this row's data table declares.
     *
     * @param declaredFieldNames the names of the declared fields, in the order of the table's columns
     * @return this row
     */
    T declaredFieldNames(String... declaredFieldNames);
}
