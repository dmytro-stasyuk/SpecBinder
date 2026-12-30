package dev.specbinder.processor.utils;

import dev.specbinder.specreader.ParameterNames;

/**
 * Utility class for generating method parameter names from Gherkin scenario parameters.
 */
public class ParameterNamingUtils {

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
}
