package dev.specbinder.processor.gherkin.utils;

import dev.specbinder.processor.utils.NullAndEmptyCells;
import dev.specbinder.processor.utils.ParameterConversionUtils;

import java.math.BigDecimal;
import java.util.List;

/**
 * Utility class for inferring types from data table column values.
 * Follows the type precedence order: Boolean, Integer, Long, BigDecimal, Double, Character, then String.
 */
public class TypeInferenceUtils {

    private TypeInferenceUtils() {
        // Private constructor to prevent instantiation
    }

    /**
     * Infers the most specific type that can accommodate all values in a column.
     * Type checking follows precedence order: Boolean, Integer, Long, BigDecimal, Double, Character, then String.
     * A whole number written with leading zeros, like 0042, makes the column a String, as its zeros are part of it,
     * and a decimal ending in a zero, like 10.60, makes it a BigDecimal, which keeps the zero.
     *
     * @param values the list of string values from a data table column
     * @return the Java type name (e.g., "Boolean", "Integer", "Long", "BigDecimal", "Double", "Character", "String")
     */
    public static String inferTypeForColumn(List<String> values) {
        return inferTypeForColumn(values, false);
    }

    /**
     * Infers the most specific type that can accommodate all values in a column, with every decimal column typed
     * BigDecimal when {@code alwaysUseBigDecimal} is set.
     *
     * @param values the list of string values from a data table column
     * @param alwaysUseBigDecimal whether every decimal column is typed BigDecimal, rather than only one with a decimal
     *                            ending in a zero
     * @return the Java type name (e.g., "Boolean", "Integer", "Long", "BigDecimal", "Double", "Character", "String")
     */
    public static String inferTypeForColumn(List<String> values, boolean alwaysUseBigDecimal) {
        if (values == null || values.isEmpty()) {
            return "String";
        }

        if (values.stream().anyMatch(ParameterConversionUtils::hasLeadingZeros)) {
            return "String";
        }

        // Try each type in precedence order
        // All values must be convertible to the type for it to be selected

        if (allValuesAreType(values, TypeInferenceUtils::isBoolean)) {
            return "Boolean";
        }

        if (allValuesAreType(values, TypeInferenceUtils::isInteger)) {
            return "Integer";
        }

        if (allValuesAreType(values, TypeInferenceUtils::isLong)) {
            return "Long";
        }

        if ((alwaysUseBigDecimal || values.stream().anyMatch(ParameterConversionUtils::isDecimalEndingInZero))
                && allValuesAreType(values, TypeInferenceUtils::isBigDecimal)) {
            return "BigDecimal";
        }

        if (allValuesAreType(values, TypeInferenceUtils::isDouble)) {
            return "Double";
        }

        if (allValuesAreType(values, TypeInferenceUtils::isCharacter)) {
            return "Character";
        }

        // Default fallback
        return "String";
    }

    /**
     * Checks if all non-empty values in the list match the given type predicate.
     * Empty values and values written null are skipped during type checking, as they will be
     * converted to null in the generated code.
     *
     * @param values the list of values to check
     * @param typePredicate the predicate to test each value
     * @return true if all non-empty values match the predicate, false otherwise
     */
    private static boolean allValuesAreType(List<String> values, TypePredicate typePredicate) {
        boolean hasNonEmptyValue = false;
        for (String value : values) {
            // Skip empty values and values written null - they will become null in generated code
            if (NullAndEmptyCells.passesNull(value)) {
                continue;
            }
            hasNonEmptyValue = true;
            if (!typePredicate.test(value)) {
                return false;
            }
        }
        // If all values were empty, return false to fall back to String type
        return hasNonEmptyValue;
    }

    /**
     * Checks if a value can be parsed as a Boolean.
     *
     * @param value the value to check
     * @return true if the value is "true" or "false" (case-insensitive), false otherwise
     */
    private static boolean isBoolean(String value) {
        return "true".equalsIgnoreCase(value) || "false".equalsIgnoreCase(value);
    }

    /**
     * Checks if a value can be parsed as an Integer (32-bit signed integer).
     *
     * @param value the value to check
     * @return true if the value can be parsed by Integer.parseInt(), false otherwise
     */
    private static boolean isInteger(String value) {
        try {
            Integer.parseInt(value);
            return true;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    /**
     * Checks if a value can be parsed as a Long (64-bit signed integer).
     *
     * @param value the value to check
     * @return true if the value can be parsed by Long.parseLong(), false otherwise
     */
    private static boolean isLong(String value) {
        try {
            Long.parseLong(value);
            return true;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    /**
     * Checks if a value can be parsed as a Double (floating-point number).
     *
     * @param value the value to check
     * @return true if the value can be parsed by Double.parseDouble(), false otherwise
     */
    private static boolean isDouble(String value) {
        try {
            Double.parseDouble(value);
            return true;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    /**
     * Checks if a value can be parsed as a BigDecimal.
     *
     * @param value the value to check
     * @return true if the value can be parsed by new BigDecimal(), false otherwise
     */
    private static boolean isBigDecimal(String value) {
        try {
            new BigDecimal(value);
            return true;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    /**
     * Checks if a value is exactly one character long.
     *
     * @param value the value to check
     * @return true if the value is exactly one character, false otherwise
     */
    private static boolean isCharacter(String value) {
        return value != null && value.length() == 1;
    }

    /**
     * Functional interface for type checking predicates.
     */
    @FunctionalInterface
    private interface TypePredicate {
        boolean test(String value);
    }
}
