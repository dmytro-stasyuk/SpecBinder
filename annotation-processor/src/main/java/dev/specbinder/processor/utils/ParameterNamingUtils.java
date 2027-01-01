package dev.specbinder.processor.utils;

import dev.specbinder.specreader.ParameterNames;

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
}
