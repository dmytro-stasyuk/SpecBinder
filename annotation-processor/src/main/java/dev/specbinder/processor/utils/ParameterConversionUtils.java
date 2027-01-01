package dev.specbinder.processor.utils;

import com.palantir.javapoet.TypeName;
import io.cucumber.messages.types.Examples;
import io.cucumber.messages.types.TableCell;
import io.cucumber.messages.types.TableRow;

import javax.annotation.processing.ProcessingEnvironment;
import javax.lang.model.element.*;
import javax.lang.model.type.DeclaredType;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Utility class for converting string parameter values to typed literals.
 */
public class ParameterConversionUtils {

    // A whole number with leading zeros, like 0042 or -007; a zero on its own doesn't match
    private static final Pattern LEADING_ZEROS_PATTERN = Pattern.compile("[+-]?0\\d+");

    // A plain decimal whose digits after the point end in a zero, like 10.60 or 0.00; scientific notation doesn't match
    private static final Pattern DECIMAL_ENDING_IN_ZERO_PATTERN = Pattern.compile("[+-]?\\d+\\.\\d*0");

    private static EnumFactoryMethodResolver factoryMethodResolver;

    private ParameterConversionUtils() {
        // utility class
    }

    /**
     * Sets the factory method resolver for enum type conversion.
     * Should be called at the start of annotation processing.
     *
     * @param resolver the resolver to use for enum factory method invocation
     */
    public static void setFactoryMethodResolver(EnumFactoryMethodResolver resolver) {
        factoryMethodResolver = resolver;
    }

    /**
     * Gets the current factory method resolver, or null if not set.
     *
     * @return the current factory method resolver, or {@code null} if not set
     */
    public static EnumFactoryMethodResolver getFactoryMethodResolver() {
        return factoryMethodResolver;
    }

    /**
     * Checks if a string value can be converted to the target type.
     *
     * @param value the string value to convert
     * @param targetType the target type mirror
     * @return true if the value can be converted, false otherwise
     */
    public static boolean canConvert(String value, TypeMirror targetType) {
        TypeKind typeKind = targetType.getKind();
        String typeName = targetType.toString();

        // Handle primitive types
        if (typeKind == TypeKind.INT || "java.lang.Integer".equals(typeName)) {
            return canParseInt(value);
        } else if (typeKind == TypeKind.LONG || "java.lang.Long".equals(typeName)) {
            return canParseLong(value);
        } else if (typeKind == TypeKind.FLOAT || "java.lang.Float".equals(typeName)) {
            return canParseFloat(value);
        } else if (typeKind == TypeKind.DOUBLE || "java.lang.Double".equals(typeName)) {
            return canParseDouble(value);
        } else if (typeKind == TypeKind.BYTE || "java.lang.Byte".equals(typeName)) {
            return canParseByte(value);
        } else if (typeKind == TypeKind.SHORT || "java.lang.Short".equals(typeName)) {
            return canParseShort(value);
        } else if (typeKind == TypeKind.BOOLEAN || "java.lang.Boolean".equals(typeName)) {
            return canParseBoolean(value);
        } else if (typeKind == TypeKind.CHAR || "java.lang.Character".equals(typeName)) {
            return value.length() == 1;
        } else if (typeKind == TypeKind.DECLARED && isEnumType(targetType)) {
            // Always consider enum types as convertible for method matching purposes.
            // If the value can't be resolved to a constant (via direct match or factory method),
            // the raw string literal will be placed at the call site, causing a compilation error.
            return true;
        } else if ("java.lang.String".equals(typeName)) {
            return true;
        } else if ("java.math.BigDecimal".equals(typeName)) {
            return canParseDouble(value);
        } else if ("java.math.BigInteger".equals(typeName)) {
            return canParseLong(value);
        }

        // Any other type (Object, custom types like Person, Account, etc.) cannot be auto-converted
        return false;
    }

    /**
     * Checks if a string value can be converted to an inferred type; a whole number written with leading zeros can't
     * be converted to a number type, as its zeros are part of it.
     *
     * @param value the string value to convert
     * @param type the inferred type, a boxed type, BigDecimal, BigInteger or String
     * @return true if the value can be converted, false otherwise
     */
    public static boolean canConvert(String value, Class<?> type) {
        if (type == String.class) {
            return true;
        }
        if (type == Boolean.class) {
            return canParseBoolean(value);
        }
        if (type == Character.class) {
            return value.length() == 1;
        }
        if (hasLeadingZeros(value)) {
            return false;
        }
        if (type == Integer.class) {
            return canParseInt(value);
        } else if (type == Long.class) {
            return canParseLong(value);
        } else if (type == Double.class || type == Float.class) {
            return canParseDouble(value);
        } else if (type == BigDecimal.class) {
            return canParseBigDecimal(value);
        } else if (type == BigInteger.class) {
            return canParseLong(value);
        }
        return false;
    }

    /**
     * Converts a string value to a Java literal suitable for the target type.
     *
     * @param value the string value to convert
     * @param targetType the target type mirror
     * @return the Java literal as a string (e.g., "42", "42L", "19.99", "true")
     */
    public static String toLiteral(String value, TypeMirror targetType) {
        TypeKind typeKind = targetType.getKind();
        String typeName = targetType.toString();

        // A whole number written with leading zeros is text: a number parameter taking it fails to compile, rather
        // than getting the number without its zeros
        if (hasLeadingZeros(value) && isNumberType(targetType)) {
            return quotedStringLiteral(value);
        }

        // Handle primitive types
        if (typeKind == TypeKind.INT || "java.lang.Integer".equals(typeName)) {
            if (canParseInt(value)) {
                return value; // No suffix needed for int
            }
        } else if (typeKind == TypeKind.LONG || "java.lang.Long".equals(typeName)) {
            if (canParseLong(value)) {
                return value + "L"; // Add L suffix for long
            }
        } else if (typeKind == TypeKind.FLOAT || "java.lang.Float".equals(typeName)) {
            if (canParseFloat(value)) {
                return value + "F"; // Add F suffix for float
            }
        } else if (typeKind == TypeKind.DOUBLE || "java.lang.Double".equals(typeName)) {
            if (canParseDouble(value)) {
                // Check if the value already has a decimal point
                if (value.contains(".")) {
                    return value; // No suffix needed for double with decimal
                } else {
                    return value + ".0"; // Add .0 for whole numbers
                }
            }
        } else if (typeKind == TypeKind.BYTE || "java.lang.Byte".equals(typeName)) {
            if (canParseByte(value)) {
                return "(byte) " + value; // Cast for byte
            }
        } else if (typeKind == TypeKind.SHORT || "java.lang.Short".equals(typeName)) {
            if (canParseShort(value)) {
                return "(short) " + value; // Cast for short
            }
        } else if (typeKind == TypeKind.BOOLEAN || "java.lang.Boolean".equals(typeName)) {
            if (canParseBoolean(value)) {
                return value.toLowerCase(); // "true" or "false"
            }
        } else if (typeKind == TypeKind.CHAR || "java.lang.Character".equals(typeName)) {
            if (value.length() == 1) {
                return "'" + value + "'"; // Return as character literal
            }
        } else if (typeKind == TypeKind.DECLARED && isEnumType(targetType)) {
            if (canParseEnum(value, targetType)) {
                return toEnumLiteral(value, targetType);
            }
        } else if ("java.math.BigDecimal".equals(typeName)) {
            if (canParseDouble(value)) {
                return "new BigDecimal(\"" + value + "\")";
            }
        } else if ("java.math.BigInteger".equals(typeName)) {
            if (canParseLong(value)) {
                return "new BigInteger(\"" + value + "\")";
            }
        }

        // Default: return as quoted string
        return quotedStringLiteral(value);
    }

    /**
     * Returns a value as a Java string literal: backslashes and quotes escaped, and $ as $$ for JavaPoet's
     * CodeBlock.of(), which uses $ as format specifier.
     */
    private static String quotedStringLiteral(String value) {
        return "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"").replace("$", "$$") + "\"";
    }

    /**
     * Returns whether a type is a number type a value can be converted to: a numeric primitive, its wrapper,
     * BigDecimal or BigInteger.
     */
    private static boolean isNumberType(TypeMirror type) {
        return switch (type.getKind()) {
            case INT, LONG, SHORT, BYTE, FLOAT, DOUBLE -> true;
            default -> switch (type.toString()) {
                case "java.lang.Integer", "java.lang.Long", "java.lang.Short", "java.lang.Byte", "java.lang.Float",
                     "java.lang.Double", "java.math.BigDecimal", "java.math.BigInteger" -> true;
                default -> false;
            };
        };
    }

    /**
     * Returns whether a value is a whole number written with leading zeros, like "0042" or "-007"; a zero on its own
     * isn't. Such a value is text: its zeros are part of it, as it is an identifier rather than a quantity.
     *
     * @param value the string value
     * @return true for a whole number with leading zeros
     */
    public static boolean hasLeadingZeros(String value) {
        return value != null && LEADING_ZEROS_PATTERN.matcher(value).matches();
    }

    /**
     * Returns whether a value is a plain decimal whose digits after the point end in a zero, like "10.60" or "0.00".
     * Such a value is a BigDecimal, which keeps the zero; a Double would drop it.
     *
     * @param value the string value
     * @return true for a decimal ending in a zero
     */
    public static boolean isDecimalEndingInZero(String value) {
        return value != null && DECIMAL_ENDING_IN_ZERO_PATTERN.matcher(value).matches();
    }

    /**
     * Returns whether a number goes into a text as written when it has the given type: whether the type writes the
     * number back the same way, unlike "1.50e3", which a Double writes as 1500.0, or "+5", which an Integer writes as
     * 5.
     * A value the type can't hold, and a type other than a number type, leave the value as written.
     *
     * @param value the value as written
     * @param type the value's type
     * @return true when the type writes the value as written
     */
    public static boolean writtenUnchanged(String value, Class<?> type) {
        try {
            String written;
            if (type == Integer.class || type == int.class) {
                written = Integer.toString(Integer.parseInt(value));
            } else if (type == Long.class || type == long.class) {
                written = Long.toString(Long.parseLong(value));
            } else if (type == Double.class || type == double.class) {
                written = Double.toString(Double.parseDouble(value));
            } else if (type == Float.class || type == float.class) {
                written = Float.toString(Float.parseFloat(value));
            } else if (type == BigDecimal.class) {
                written = new BigDecimal(value).toPlainString();
            } else {
                return true;
            }
            return written.equals(value);
        } catch (NumberFormatException e) {
            return true;
        }
    }

    private static boolean canParseBigDecimal(String value) {
        try {
            new BigDecimal(value);
            return true;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    private static boolean canParseInt(String value) {
        try {
            Integer.parseInt(value);
            return true;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    private static boolean canParseLong(String value) {
        try {
            Long.parseLong(value);
            return true;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    private static boolean canParseDouble(String value) {
        try {
            Double.parseDouble(value);
            return true;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    private static boolean canParseFloat(String value) {
        try {
            Float.parseFloat(value);
            return true;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    private static boolean canParseByte(String value) {
        try {
            Byte.parseByte(value);
            return true;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    private static boolean canParseShort(String value) {
        try {
            Short.parseShort(value);
            return true;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    private static boolean canParseBoolean(String value) {
        return "true".equalsIgnoreCase(value) || "false".equalsIgnoreCase(value);
    }

    /**
     * Checks if the given TypeMirror represents an enum type.
     * @param typeMirror the type mirror to check
     * @return true if the type is an enum, false otherwise
     */
    public static boolean isEnumType(TypeMirror typeMirror) {
        if (typeMirror.getKind() != TypeKind.DECLARED) {
            return false;
        }
        DeclaredType declaredType = (DeclaredType) typeMirror;
        Element element = declaredType.asElement();
        return element.getKind() == ElementKind.ENUM;
    }

    /**
     * Gets the fully qualified name of an enum type for use in static imports.
     * Example: "features.MyFeature.DayOfWeek"
     * @param targetType the enum type mirror
     * @return the fully qualified name of the enum type
     */
    public static String getEnumQualifiedName(TypeMirror targetType) {
        DeclaredType declaredType = (DeclaredType) targetType;
        TypeElement enumElement = (TypeElement) declaredType.asElement();
        return enumElement.getQualifiedName().toString();
    }

    /**
     * Checks if the given string value can be parsed as an enum constant of the target type.
     * First tries direct constant matching (case-sensitive), then falls back to a suitable
     * static factory method if one exists on the enum type.
     *
     * @param value      the string value to check
     * @param targetType the enum type mirror
     * @return true if the value matches an enum constant or can be resolved via factory method
     */
    private static boolean canParseEnum(String value, TypeMirror targetType) {
        return resolveEnumConstantName(value, targetType) != null;
    }

    /**
     * Resolves a string value to an enum constant name.
     * First tries direct constant matching (case-sensitive). If no match, falls back to
     * invoking a suitable static factory method on the enum type (if exactly one exists).
     * @param value the string value to resolve
     * @param targetType the enum type mirror
     * @return the enum constant name (e.g., "MONDAY"), or null if it cannot be resolved
     */
    public static String resolveEnumConstantName(String value, TypeMirror targetType) {
        DeclaredType declaredType = (DeclaredType) targetType;
        TypeElement enumElement = (TypeElement) declaredType.asElement();

        // First, try direct constant match (case-sensitive)
        for (Element enclosed : enumElement.getEnclosedElements()) {
            if (enclosed.getKind() == ElementKind.ENUM_CONSTANT) {
                if (enclosed.getSimpleName().toString().equals(value)) {
                    return value;
                }
            }
        }

        // Fallback: try factory method resolution
        ExecutableElement factoryMethod = findSuitableFactoryMethod(enumElement);
        if (factoryMethod != null) {
            return invokeFactoryMethod(value, targetType, factoryMethod.getSimpleName().toString());
        }

        return null;
    }

    /**
     * Finds exactly one suitable static factory method on the enum type.
     * A suitable factory method is: non-private, static, accepts a single String parameter,
     * and returns the enum type. If zero or more than one suitable method exists, returns null.
     *
     * @param enumElement the enum type element to search
     * @return the single suitable factory method, or {@code null} if none or multiple found
     */
    private static ExecutableElement findSuitableFactoryMethod(TypeElement enumElement) {
        ExecutableElement factoryMethod = null;
        int count = 0;

        for (Element enclosed : enumElement.getEnclosedElements()) {
            if (enclosed.getKind() == ElementKind.METHOD) {
                ExecutableElement method = (ExecutableElement) enclosed;
                if (isSuitableFactoryMethod(method, enumElement)) {
                    count++;
                    factoryMethod = method;
                }
            }
        }

        return count == 1 ? factoryMethod : null;
    }

    /**
     * Checks if a method is a suitable factory method for the given enum type.
     * Must be: non-private, static, single String parameter, returns the enum type.
     * Excludes the compiler-generated valueOf(String) method since direct constant
     * matching is already performed before the factory method fallback.
     *
     * @param method      the method to check
     * @param enumElement the enum type element
     * @return true if the method is a suitable factory method
     */
    private static boolean isSuitableFactoryMethod(ExecutableElement method, TypeElement enumElement) {
        // Exclude compiler-generated valueOf(String) - already handled by direct constant matching
        if ("valueOf".equals(method.getSimpleName().toString())) {
            return false;
        }
        // Must be static
        if (!method.getModifiers().contains(Modifier.STATIC)) {
            return false;
        }
        // Must not be private
        if (method.getModifiers().contains(Modifier.PRIVATE)) {
            return false;
        }
        // Must have exactly one parameter
        if (method.getParameters().size() != 1) {
            return false;
        }
        // Parameter must be String
        if (!"java.lang.String".equals(method.getParameters().get(0).asType().toString())) {
            return false;
        }
        // Return type must be the enum type
        TypeMirror returnType = method.getReturnType();
        if (returnType.getKind() != TypeKind.DECLARED) {
            return false;
        }
        DeclaredType returnDeclaredType = (DeclaredType) returnType;
        return returnDeclaredType.asElement().equals(enumElement);
    }

    /**
     * Invokes the factory method to resolve a string value to an enum constant name.
     * Delegates to the EnumFactoryMethodResolver which handles both pre-compiled classes
     * and classes being compiled in the same javac invocation.
     *
     * @param value              the string value to resolve
     * @param targetType         the enum type mirror
     * @param factoryMethodName  the name of the factory method to invoke
     * @return the enum constant name (e.g., "MONDAY"), or {@code null} if resolution fails
     */
    private static String invokeFactoryMethod(String value, TypeMirror targetType, String factoryMethodName) {
        if (factoryMethodResolver != null) {
            return factoryMethodResolver.resolve(value, targetType, factoryMethodName);
        }
        return null;
    }

    /**
     * Converts a string value to an enum literal.
     * Resolves the value to the actual enum constant name (e.g., "monday" → "MONDAY")
     * using direct matching or factory method fallback.
     *
     * @param value      the string value to convert
     * @param targetType the enum type mirror
     * @return the resolved enum constant name, or the original value if resolution fails
     */
    private static String toEnumLiteral(String value, TypeMirror targetType) {
        String constantName = resolveEnumConstantName(value, targetType);
        return constantName != null ? constantName : value;
    }

    /**
     * Converts a string value to a qualified enum literal.
     * Returns the enum type simple name and resolved constant (e.g., "Status.AVAILABLE").
     * Resolves the value to the actual enum constant name using direct matching or factory method fallback.
     * @param value the string value to convert
     * @param targetType the target enum type
     * @return the qualified enum literal (e.g., "Status.AVAILABLE")
     */
    public static String toQualifiedEnumLiteral(String value, TypeMirror targetType) {
        String enumSimpleName = getEnumSimpleName(targetType);
        String constantName = resolveEnumConstantName(value, targetType);
        return enumSimpleName + "." + (constantName != null ? constantName : value);
    }

    /**
     * Gets the simple name of an enum type.
     * @param targetType the enum type mirror
     * @return the simple name of the enum type (e.g., "Status")
     */
    public static String getEnumSimpleName(TypeMirror targetType) {
        DeclaredType declaredType = (DeclaredType) targetType;
        TypeElement enumElement = (TypeElement) declaredType.asElement();
        return enumElement.getSimpleName().toString();
    }

    /**
     * Gets the simple name of the enclosing class of an enum type.
     * For nested enums like ProductsFeature.Status, returns "ProductsFeature".
     * @param targetType the enum type mirror
     * @return the simple name of the enclosing class, or null if the enum is not nested
     */
    public static String getEnclosingClassName(TypeMirror targetType) {
        DeclaredType declaredType = (DeclaredType) targetType;
        TypeElement enumElement = (TypeElement) declaredType.asElement();
        Element enclosingElement = enumElement.getEnclosingElement();
        if (enclosingElement != null && enclosingElement.getKind() == ElementKind.CLASS) {
            return ((TypeElement) enclosingElement).getSimpleName().toString();
        }
        return null;
    }

    /**
     * Result of inferring column types from Examples tables.
     */
    public static class InferredColumnTypes {
        /**
         * Type names for each column index.
         */
        public final Map<Integer, TypeName> typeNames;
        /**
         * Enum type mirrors for enum columns.
         */
        public final Map<Integer, TypeMirror> enumTypes;
        /**
         * For the enum columns whose values reach the enum only through its factory method: how the generated test
         * converts them, as JUnit converts text to an enum only by the constant's exact name.
         */
        public final Map<Integer, EnumFactoryConversion> enumFactoryConversions;

        /**
         * Constructor.
         * @param typeNames type names for each column index
         * @param enumTypes enum type mirrors for enum columns
         */
        public InferredColumnTypes(Map<Integer, TypeName> typeNames, Map<Integer, TypeMirror> enumTypes) {
            this(typeNames, enumTypes, Map.of());
        }

        /**
         * Constructor.
         * @param typeNames              type names for each column index
         * @param enumTypes              enum type mirrors for enum columns
         * @param enumFactoryConversions the enum columns converted through the enum's factory method
         */
        public InferredColumnTypes(Map<Integer, TypeName> typeNames, Map<Integer, TypeMirror> enumTypes,
                                   Map<Integer, EnumFactoryConversion> enumFactoryConversions) {
            this.typeNames = typeNames;
            this.enumTypes = enumTypes;
            this.enumFactoryConversions = enumFactoryConversions;
        }
    }

    /**
     * How the generated test converts an Examples column to an enum through the enum's factory method.
     *
     * @param factoryMethodName the name of the enum's factory method, which accepted every value of the column
     * @param hasEmptyValues    whether the column has empty cells, which reach the test as {@code null}
     */
    public record EnumFactoryConversion(String factoryMethodName, boolean hasEmptyValues) {
    }

    /**
     * Infers parameter types for each column in the Examples tables.
     * Analyzes all values in each column across all Examples sections and determines
     * the most appropriate type using the following precedence:
     * Enum (if all values match enum constants) -> Boolean -> Integer -> Long -> Double -> Character -> String
     *
     * @param examples list of Examples tables from a Scenario Outline
     * @param baseType the base class TypeElement (used to find enum types)
     * @param processingEnv the processing environment
     * @return InferredColumnTypes containing TypeNames and TypeMirrors for enum columns
     */
    public static InferredColumnTypes inferColumnTypes(List<Examples> examples, TypeElement baseType, ProcessingEnvironment processingEnv) {
        return inferColumnTypes(examples, baseType, processingEnv, null);
    }

    /**
     * Infers parameter types for each column in the Examples tables.
     * Analyzes all values in each column across all Examples sections and determines
     * the most appropriate type using the following precedence:
     * Enum (if all values match enum constants) -> Boolean -> Integer -> Long -> Double -> Character -> String
     *
     * @param examples list of Examples tables from a Scenario Outline
     * @param baseType the base class TypeElement (used to find enum types)
     * @param processingEnv the processing environment
     * @param parameterClassFieldTypes optional map of column name to TypeMirror for parameter class fields
     * @return InferredColumnTypes containing TypeNames and TypeMirrors for enum columns
     */
    public static InferredColumnTypes inferColumnTypes(List<Examples> examples, TypeElement baseType, ProcessingEnvironment processingEnv, Map<String, TypeMirror> parameterClassFieldTypes) {
        return inferColumnTypes(examples, baseType, processingEnv, parameterClassFieldTypes, false);
    }

    /**
     * Infers the types of the columns of Examples tables, with every decimal column typed BigDecimal when
     * {@code alwaysUseBigDecimal} is set.
     *
     * @param examples the list of Examples sections
     * @param baseType the base class TypeElement to search for enum types
     * @param processingEnv the processing environment
     * @param parameterClassFieldTypes optional map of column name to TypeMirror for parameter class fields
     * @param alwaysUseBigDecimal whether every decimal column is typed BigDecimal
     * @return InferredColumnTypes containing TypeNames and TypeMirrors for enum columns
     */
    public static InferredColumnTypes inferColumnTypes(List<Examples> examples, TypeElement baseType,
                                                       ProcessingEnvironment processingEnv,
                                                       Map<String, TypeMirror> parameterClassFieldTypes,
                                                       boolean alwaysUseBigDecimal) {
        if (examples == null || examples.isEmpty()) {
            return new InferredColumnTypes(Map.of(), Map.of());
        }

        // Get column names from the first Examples table header
        List<TableRow> tableHeader = examples.get(0).getTableHeader().stream().toList();
        if (tableHeader.isEmpty()) {
            return new InferredColumnTypes(Map.of(), Map.of());
        }

        List<String> columnNames = tableHeader.get(0).getCells().stream()
                .map(TableCell::getValue)
                .toList();

        int columnCount = columnNames.size();
        Map<Integer, TypeName> columnTypeNames = new HashMap<>();
        Map<Integer, TypeMirror> enumTypeMirrors = new HashMap<>();
        Map<Integer, EnumFactoryConversion> enumFactoryConversions = new HashMap<>();

        // For each column, analyze all values across all Examples sections
        for (int columnIndex = 0; columnIndex < columnCount; columnIndex++) {
            String columnName = columnNames.get(columnIndex);
            ColumnTypeInfo typeInfo = inferColumnType(examples, columnIndex, baseType, processingEnv, columnName,
                    parameterClassFieldTypes, alwaysUseBigDecimal);
            columnTypeNames.put(columnIndex, typeInfo.typeName);
            if (typeInfo.enumType != null) {
                enumTypeMirrors.put(columnIndex, typeInfo.enumType);
            }
            if (typeInfo.factoryConversion != null) {
                enumFactoryConversions.put(columnIndex, typeInfo.factoryConversion);
            }
        }

        return new InferredColumnTypes(columnTypeNames, enumTypeMirrors, enumFactoryConversions);
    }

    /**
     * Information about an inferred column type.
     */
    private static class ColumnTypeInfo {
        final TypeName typeName;
        final TypeMirror enumType; // null if not an enum
        final EnumFactoryConversion factoryConversion; // null unless the column reaches the enum through its factory method

        ColumnTypeInfo(TypeName typeName, TypeMirror enumType) {
            this(typeName, enumType, null);
        }

        ColumnTypeInfo(TypeName typeName, TypeMirror enumType, EnumFactoryConversion factoryConversion) {
            this.typeName = typeName;
            this.enumType = enumType;
            this.factoryConversion = factoryConversion;
        }
    }

    /**
     * Infers the type for a single column by analyzing all values in that column
     * across all Examples sections.
     *
     * @param examples list of Examples tables
     * @param columnIndex the column index to analyze
     * @param baseType the base class TypeElement (used to find enum types)
     * @param processingEnv the processing environment
     * @param columnName the name of the column being analyzed
     * @param parameterClassFieldTypes optional map of column name to TypeMirror for parameter class fields
     * @return the inferred column type info
     */
    private static ColumnTypeInfo inferColumnType(List<Examples> examples, int columnIndex, TypeElement baseType,
                                                  ProcessingEnvironment processingEnv, String columnName,
                                                  Map<String, TypeMirror> parameterClassFieldTypes,
                                                  boolean alwaysUseBigDecimal) {
        // Collect all values in this column across all Examples sections
        List<String> columnValues = new java.util.ArrayList<>();

        for (Examples examplesTable : examples) {
            List<TableRow> tableBody = examplesTable.getTableBody();

            for (TableRow row : tableBody) {
                List<TableCell> cells = row.getCells();
                if (columnIndex >= cells.size()) {
                    continue; // Skip if row doesn't have this column
                }
                // A value written null arrives as null, as a blank one does, so it doesn't decide the type either
                columnValues.add(NullAndEmptyCells.forTyping(cells.get(columnIndex).getValue()));
            }
        }

        // First, check if this column corresponds to a field in the parameter class
        // and if that field is an enum type
        if (parameterClassFieldTypes != null && columnName != null) {
            TypeMirror fieldType = parameterClassFieldTypes.get(columnName);
            if (fieldType != null && isEnumType(fieldType)) {
                // Verify all values match this enum's constants, or its factory method accepts them all
                DeclaredType declaredType = (DeclaredType) fieldType;
                TypeElement enumElement = (TypeElement) declaredType.asElement();
                ColumnTypeInfo enumColumn = enumColumnType(columnValues, enumElement);
                if (enumColumn != null) {
                    return enumColumn;
                }
            }
        }

        // If not found in parameter class, check if all values match enum constants from the base class
        ColumnTypeInfo matchingEnumColumn = findMatchingEnumType(columnValues, baseType, processingEnv);
        if (matchingEnumColumn != null) {
            return matchingEnumColumn;
        }

        // One value whose zeros are part of it, like 0042, makes the column text
        if (columnValues.stream().map(String::trim).anyMatch(ParameterConversionUtils::hasLeadingZeros)) {
            return new ColumnTypeInfo(TypeName.get(String.class), null);
        }

        // If not enum, check primitive types
        boolean allBoolean = true;
        boolean allInteger = true;
        boolean allLong = true;
        boolean allDouble = true;
        boolean allCharacter = true;
        boolean hasNonEmptyValue = false;

        for (String value : columnValues) {
            // Skip empty values - they will be converted to null in generated code
            String trimmedValue = value.trim();
            if (trimmedValue.isEmpty()) {
                continue;
            }
            hasNonEmptyValue = true;

            // Check type compatibility following precedence order
            if (allBoolean && !canParseBoolean(trimmedValue)) {
                allBoolean = false;
            }
            if (allInteger && !canParseInt(trimmedValue)) {
                allInteger = false;
            }
            if (allLong && !canParseLong(trimmedValue)) {
                allLong = false;
            }
            if (allDouble && !canParseDouble(trimmedValue)) {
                allDouble = false;
            }
            if (allCharacter && trimmedValue.length() != 1) {
                allCharacter = false;
            }
        }

        // If all values were empty, fall back to String type
        if (!hasNonEmptyValue) {
            return new ColumnTypeInfo(TypeName.get(String.class), null);
        }

        // Return the most specific type that all non-empty values can convert to
        // Following precedence: Boolean -> Integer -> Long -> Double -> Character -> String
        if (allBoolean) {
            return new ColumnTypeInfo(TypeName.get(Boolean.class), null);
        }
        if (allInteger) {
            return new ColumnTypeInfo(TypeName.get(Integer.class), null);
        }
        if (allLong) {
            return new ColumnTypeInfo(TypeName.get(Long.class), null);
        }
        // One decimal ending in a zero, like 10.60, makes the column a BigDecimal, which keeps the zero, unless it fills a
        // double field of a parameter class written by hand, which keeps getting a Double
        List<String> nonEmptyValues = columnValues.stream().map(String::trim).filter(value -> !value.isEmpty()).toList();
        TypeMirror fieldType = parameterClassFieldTypes != null && columnName != null
                ? parameterClassFieldTypes.get(columnName)
                : null;
        boolean fillsFloatingPointField = fieldType != null && switch (fieldType.getKind()) {
            case DOUBLE, FLOAT -> true;
            default -> "java.lang.Double".equals(fieldType.toString()) || "java.lang.Float".equals(fieldType.toString());
        };
        if (!fillsFloatingPointField && !nonEmptyValues.isEmpty()
                && (alwaysUseBigDecimal || nonEmptyValues.stream().anyMatch(ParameterConversionUtils::isDecimalEndingInZero))
                && nonEmptyValues.stream().allMatch(ParameterConversionUtils::canParseBigDecimal)) {
            return new ColumnTypeInfo(TypeName.get(BigDecimal.class), null);
        }
        if (allDouble) {
            return new ColumnTypeInfo(TypeName.get(Double.class), null);
        }
        if (allCharacter) {
            return new ColumnTypeInfo(TypeName.get(Character.class), null);
        }

        // Default fallback
        return new ColumnTypeInfo(TypeName.get(String.class), null);
    }

    /**
     * Finds an enum type from the base class where all given values match enum constants, or whose factory method
     * accepts them all.
     *
     * @param values the list of string values to check
     * @param baseType the base class TypeElement
     * @param processingEnv the processing environment
     * @return the column typed with the matching enum, or null if no match found
     */
    private static ColumnTypeInfo findMatchingEnumType(List<String> values, TypeElement baseType, ProcessingEnvironment processingEnv) {
        if (baseType == null || values.isEmpty()) {
            return null;
        }

        // Get all enum types from the base class (including nested enums)
        List<TypeElement> enumTypes = new java.util.ArrayList<>();
        collectEnumTypes(baseType, enumTypes);

        // Check each enum type to see if all values match its constants
        for (TypeElement enumType : enumTypes) {
            ColumnTypeInfo enumColumn = enumColumnType(values, enumType);
            if (enumColumn != null) {
                return enumColumn;
            }
        }

        return null;
    }

    /**
     * Collects all enum types from the given type element, including nested enums.
     *
     * @param typeElement the type element to search
     * @param enumTypes the list to collect enum types into
     */
    private static void collectEnumTypes(TypeElement typeElement, List<TypeElement> enumTypes) {
        for (Element enclosed : typeElement.getEnclosedElements()) {
            if (enclosed.getKind() == ElementKind.ENUM) {
                enumTypes.add((TypeElement) enclosed);
            }
            // Recursively check nested classes for enums
            if (enclosed.getKind() == ElementKind.CLASS && enclosed instanceof TypeElement) {
                collectEnumTypes((TypeElement) enclosed, enumTypes);
            }
        }
    }

    /**
     * Types an Examples column with the given enum when its values reach the enum: all of them are constants' names,
     * which JUnit converts, or the enum's factory method accepts every one of them, constants' names included, and the
     * generated test converts the column with it, as JUnit converts text to an enum only by the constant's exact name.
     * Empty values are skipped: they reach the test as {@code null}.
     *
     * @param values   the values of the column
     * @param enumType the enum type element
     * @return the column's type, or {@code null} when the values don't reach this enum, or all of them are empty
     */
    private static ColumnTypeInfo enumColumnType(List<String> values, TypeElement enumType) {
        java.util.Set<String> enumConstants = new java.util.HashSet<>();
        for (Element enclosed : enumType.getEnclosedElements()) {
            if (enclosed.getKind() == ElementKind.ENUM_CONSTANT) {
                enumConstants.add(enclosed.getSimpleName().toString());
            }
        }
        List<String> nonEmptyValues = values.stream().map(String::trim).filter(value -> !value.isEmpty()).toList();
        if (nonEmptyValues.isEmpty()) {
            return null;
        }
        TypeMirror enumTypeMirror = enumType.asType();
        if (enumConstants.containsAll(nonEmptyValues)) {
            return new ColumnTypeInfo(TypeName.get(enumTypeMirror), enumTypeMirror);
        }
        ExecutableElement factoryMethod = findSuitableFactoryMethod(enumType);
        if (factoryMethod == null) {
            return null;
        }
        String factoryMethodName = factoryMethod.getSimpleName().toString();
        for (String value : nonEmptyValues) {
            if (invokeFactoryMethod(value, enumTypeMirror, factoryMethodName) == null) {
                return null;
            }
        }
        boolean hasEmptyValues = nonEmptyValues.size() < values.size();
        return new ColumnTypeInfo(TypeName.get(enumTypeMirror), enumTypeMirror,
                new EnumFactoryConversion(factoryMethodName, hasEmptyValues));
    }

    /**
     * Infers the most specific type that can accommodate all given string values.
     * Follows type precedence: Boolean → Integer → Long → BigDecimal → Double → Character → String.
     * All values must be convertible to the type for it to be selected; BigDecimal is selected when one of them is a
     * decimal ending in a zero, like "10.60".
     *
     * @param values the list of string values to analyze
     * @return the inferred type that accommodates all values
     */
    public static Class<?> inferTypeForAllValues(List<String> values) {
        return inferTypeForAllValues(values, false);
    }

    /**
     * Infers the most specific type that can accommodate all given string values, with every decimal typed BigDecimal
     * when {@code alwaysUseBigDecimal} is set.
     *
     * @param values the list of string values to analyze
     * @param alwaysUseBigDecimal whether every decimal is typed BigDecimal, rather than only one ending in a zero
     * @return the inferred type that accommodates all values
     */
    public static Class<?> inferTypeForAllValues(List<String> values, boolean alwaysUseBigDecimal) {
        if (values == null || values.isEmpty()) {
            return String.class;
        }
        if (values.size() == 1) {
            return inferType(values.get(0), alwaysUseBigDecimal);
        }
        // One value whose zeros are part of it makes them all text
        if (values.stream().anyMatch(ParameterConversionUtils::hasLeadingZeros)) {
            return String.class;
        }

        // Check if ALL values can parse as each type in precedence order
        if (values.stream().allMatch(ParameterConversionUtils::canParseBoolean)) {
            return Boolean.class;
        }
        if (values.stream().allMatch(ParameterConversionUtils::canParseInt)) {
            return Integer.class;
        }
        if (values.stream().allMatch(ParameterConversionUtils::canParseLong)) {
            return Long.class;
        }
        // One decimal ending in a zero makes them all BigDecimals, to keep its zero, and with alwaysUseBigDecimal any
        // decimal does
        if ((alwaysUseBigDecimal || values.stream().anyMatch(ParameterConversionUtils::isDecimalEndingInZero))
                && values.stream().allMatch(ParameterConversionUtils::canParseBigDecimal)) {
            return BigDecimal.class;
        }
        if (values.stream().allMatch(ParameterConversionUtils::canParseDouble)) {
            return Double.class;
        }
        if (values.stream().allMatch(v -> v.length() == 1)) {
            return Character.class;
        }
        return String.class;
    }

    /**
     * Infers the most specific type that a string value can convert to.
     * Follows type precedence: Boolean → Integer → Long → BigDecimal → Double → Character → String
     * A whole number written with leading zeros, like "0042", is a String: the zeros are part of the value, which is
     * an identifier rather than a quantity. A decimal ending in a zero, like "10.60", is a BigDecimal, which keeps
     * the zero.
     *
     * @param value the string value to analyze
     * @return the inferred type (Boolean.class, Integer.class, Long.class, BigDecimal.class,
     *         Double.class, Character.class, or String.class)
     */
    public static Class<?> inferType(String value) {
        return inferType(value, false);
    }

    /**
     * Infers the most specific type that a string value can convert to, with every decimal typed BigDecimal when
     * {@code alwaysUseBigDecimal} is set.
     *
     * @param value the string value to analyze
     * @param alwaysUseBigDecimal whether every decimal is typed BigDecimal, rather than only one ending in a zero
     * @return the inferred type
     */
    public static Class<?> inferType(String value, boolean alwaysUseBigDecimal) {
        if (hasLeadingZeros(value)) {
            return String.class;
        }
        // Check type compatibility following precedence order
        if (canParseBoolean(value)) {
            return Boolean.class;
        }
        if (canParseInt(value)) {
            return Integer.class;
        }
        if (canParseLong(value)) {
            return Long.class;
        }
        if (alwaysUseBigDecimal ? canParseBigDecimal(value) : isDecimalEndingInZero(value)) {
            return BigDecimal.class;
        }
        if (canParseDouble(value)) {
            return Double.class;
        }
        if (value.length() == 1) {
            return Character.class;
        }

        // Default fallback
        return String.class;
    }

    /**
     * Extracts field types from a parameter class constructor.
     * Maps parameter names to their TypeMirrors.
     *
     * @param parameterClass the parameter class TypeElement
     * @param processingEnv the processing environment
     * @return a map of parameter name to TypeMirror, or null if constructor not found
     */
    public static Map<String, TypeMirror> extractParameterClassFieldTypes(TypeElement parameterClass, ProcessingEnvironment processingEnv) {
        if (parameterClass == null) {
            return null;
        }

        // Find the all-args constructor
        javax.lang.model.element.ExecutableElement constructor = findAllArgsConstructor(parameterClass);
        if (constructor == null) {
            return null;
        }

        // Extract parameter names and types
        Map<String, TypeMirror> fieldTypes = new HashMap<>();
        List<? extends javax.lang.model.element.VariableElement> parameters = constructor.getParameters();
        for (javax.lang.model.element.VariableElement param : parameters) {
            String paramName = param.getSimpleName().toString();
            TypeMirror paramType = param.asType();
            fieldTypes.put(paramName, paramType);
        }

        return fieldTypes;
    }

    /**
     * Finds the all-args constructor for a class.
     *
     * @param typeElement the class type
     * @return the constructor element, or null if not found
     */
    private static javax.lang.model.element.ExecutableElement findAllArgsConstructor(TypeElement typeElement) {
        // Find constructor with public or package-private visibility
        for (javax.lang.model.element.Element element : typeElement.getEnclosedElements()) {
            if (element.getKind() == javax.lang.model.element.ElementKind.CONSTRUCTOR) {
                javax.lang.model.element.ExecutableElement constructor = (javax.lang.model.element.ExecutableElement) element;

                // Skip private constructors
                if (constructor.getModifiers().contains(javax.lang.model.element.Modifier.PRIVATE)) {
                    continue;
                }

                // Return the first non-private constructor
                // (For parameter classes, there should typically be only one public constructor)
                return constructor;
            }
        }

        return null;
    }
}
