package dev.specbinder.processor.gherkin.utils;

import com.palantir.javapoet.ClassName;
import com.palantir.javapoet.MethodSpec;
import com.palantir.javapoet.TypeName;
import com.palantir.javapoet.TypeSpec;
import dev.specbinder.processor.utils.ParameterNamingUtils;

import javax.lang.model.element.Modifier;
import java.math.BigDecimal;
import java.util.List;

/**
 * Generates the record a data table's rows are mapped to, based on RecordMetadata.
 */
public class RecordGenerator {

    /**
     * Private constructor to prevent instantiation.
     */
    private RecordGenerator() {
        /**
         * utility class
         */
    }

    /**
     * Generates a public record with a component for each data table column, in column order.
     * Component names are sanitized to valid Java identifiers using ParameterNamingUtils. A column name giving no
     * Java name gives a component with no name, a repeated one a component twice, and one holding an Examples
     * placeholder a component with the placeholder in its name, e.g. {@code <contact>}: the record doesn't compile.
     * Component types are inferred from the column types in the metadata.
     *
     * @param metadata the record metadata containing name and column information
     * @return a TypeSpec representing the record
     */
    public static TypeSpec generateRecord(RecordMetadata metadata) {
        List<String> columnNames = metadata.getColumnNames();
        List<String> columnTypes = metadata.getColumnTypes();

        // The canonical constructor's parameters are the record's components
        MethodSpec.Builder componentsBuilder = MethodSpec.constructorBuilder();
        for (int i = 0; i < columnNames.size(); i++) {
            String columnName = columnNames.get(i);
            String componentName = metadata.holdsPlaceholder(columnName)
                    ? ParameterNamingUtils.toPlaceholderDeclaredName(columnName)
                    : ParameterNamingUtils.toDeclaredName(columnName);
            componentsBuilder.addParameter(getTypeNameForColumnType(columnTypes.get(i)), componentName);
        }

        // A nested record is implicitly static, so it's only declared public
        return TypeSpec.recordBuilder(metadata.getRecordName())
                .addModifiers(Modifier.PUBLIC)
                .recordConstructor(componentsBuilder.build())
                .build();
    }

    /**
     * Converts a column type string to the corresponding JavaPoet TypeName.
     * Supports Java wrapper types and String.
     *
     * @param columnType the column type string (e.g., "Boolean", "Integer", "String")
     * @return the corresponding TypeName
     */
    private static TypeName getTypeNameForColumnType(String columnType) {
        return switch (columnType) {
            case "Boolean" -> ClassName.get(Boolean.class);
            case "Integer" -> ClassName.get(Integer.class);
            case "Long" -> ClassName.get(Long.class);
            case "Double" -> ClassName.get(Double.class);
            case "BigDecimal" -> ClassName.get(BigDecimal.class);
            case "Character" -> ClassName.get(Character.class);
            default -> ClassName.get(String.class);
        };
    }
}
