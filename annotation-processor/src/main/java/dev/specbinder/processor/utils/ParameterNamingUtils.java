package dev.specbinder.processor.utils;

import dev.specbinder.specreader.ParameterNames;

import java.util.regex.Pattern;

/**
 * Utility class for generating method parameter names from Gherkin scenario parameters.
 */
public class ParameterNamingUtils {

    /**
     * Stands in, while a class is generated, for the name of a parameter or record component whose spec text gives no
     * Java name, e.g. an empty column name or "%": JavaPoet accepts only valid names, and the generated source is
     * written without it, so the parameter has no name and the class doesn't compile.
     */
    public static final String NO_NAME = "__specBinderNoName__";

    /**
     * Stands in, while a class is generated, for the "<" that opens the name of a record component whose data table
     * column name holds an Examples placeholder; {@link #PLACEHOLDER_CLOSE} stands in for the ">" that closes it.
     * JavaPoet accepts only valid names, and the generated source is written with the angle brackets, so the class
     * doesn't compile. Each is one character, the length of an angle bracket, so JavaPoet lays out the record's line
     * as it would with the brackets; both are runic letters, valid in a Java name and not expected in a spec.
     */
    private static final String PLACEHOLDER_OPEN = "\u16B2";

    /**
     * Stands in, while a class is generated, for the ">" that closes the name of a record component whose data table
     * column name holds an Examples placeholder; see {@link #PLACEHOLDER_OPEN}.
     */
    private static final String PLACEHOLDER_CLOSE = "\u16B3";

    /**
     * A record component name written with {@link #toPlaceholderDeclaredName}: the markers and the name between them.
     */
    private static final Pattern PLACEHOLDER_DECLARED_NAME = Pattern.compile(
            PLACEHOLDER_OPEN + "([\\p{javaJavaIdentifierPart}&&[^" + PLACEHOLDER_OPEN + PLACEHOLDER_CLOSE + "]]*)"
                    + PLACEHOLDER_CLOSE);

    private ParameterNamingUtils() {
        /**
         * utility class
         */
    }

    /**
     * Generates a method parameter name from a Gherkin scenario parameter. The naming lives in the spec reader, which
     * the execution reporter shares, so a report pairs each data table column with the row field it was passed into.
     * @param scenarioParameter the scenario parameter to convert
     * @return a sanitized method parameter name suitable for use in Java code
     */
    public static String toMethodParameterName(String scenarioParameter) {
        return ParameterNames.toParameterName(scenarioParameter);
    }

    /**
     * Returns the name generated code declares a parameter or record component with for spec text: its
     * {@link #toMethodParameterName parameter name}, or {@link #NO_NAME} when the text gives none, which the written
     * source leaves out.
     *
     * @param scenarioParameter the spec text to name, e.g. a column name
     * @return the name to declare the parameter or record component with
     */
    public static String toDeclaredName(String scenarioParameter) {
        String name = toMethodParameterName(scenarioParameter);
        return name.isEmpty() ? NO_NAME : name;
    }

    /**
     * Returns the name generated code declares a record component with for a data table column name that holds an
     * Examples placeholder: the {@link #toMethodParameterName parameter name} the whole column name gives, between
     * {@link #PLACEHOLDER_OPEN} and {@link #PLACEHOLDER_CLOSE}, which the written source turns into angle brackets, e.g.
     * {@code <contact>} for "&lt;contact&gt;" and {@code <kindEmail>} for "&lt;kind&gt; email".
     *
     * @param columnName the column name, as written in a data table
     * @return the name to declare the record component with
     */
    public static String toPlaceholderDeclaredName(String columnName) {
        return PLACEHOLDER_OPEN + toMethodParameterName(columnName) + PLACEHOLDER_CLOSE;
    }

    /**
     * Writes the record component names of generated source that {@link #toPlaceholderDeclaredName} gave with angle
     * brackets, e.g. {@code <contact>}, so the class doesn't compile.
     *
     * @param source the generated source
     * @return the source with each such name in angle brackets
     */
    public static String writePlaceholderDeclaredNames(String source) {
        return PLACEHOLDER_DECLARED_NAME.matcher(source).replaceAll("<$1>");
    }
}
