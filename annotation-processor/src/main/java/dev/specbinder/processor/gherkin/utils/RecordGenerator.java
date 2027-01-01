package dev.specbinder.processor.gherkin.utils;

import com.palantir.javapoet.*;
import dev.specbinder.annotations.output.datatable.DeclaredColumns;
import dev.specbinder.processor.utils.ParameterNamingUtils;

import javax.lang.model.element.Modifier;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Generates the type a data table's rows are mapped to, based on RecordMetadata: a record, or with
 * captureDeclaredDataTableColumns a class naming the fields its data table declares.
 */
public class RecordGenerator {

    private static final String DECLARED_FIELD_NAMES = "declaredFieldNames";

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
            componentsBuilder.addParameter(getTypeNameForColumnType(columnTypes.get(i)),
                    componentName(metadata, columnNames.get(i)));
        }

        // A nested record is implicitly static, so it's only declared public
        return TypeSpec.recordBuilder(metadata.getRecordName())
                .addModifiers(Modifier.PUBLIC)
                .recordConstructor(componentsBuilder.build())
                .build();
    }

    /**
     * Generates a public static final class implementing DeclaredColumns, with what the record generated for the same
     * metadata would have: a field for each data table column, in column order, a constructor taking them, an accessor
     * for each, and equals, hashCode and toString over them, toString printing what the record's would. The names of
     * the fields its data table declares are kept in a transient field, starting as null, set and got through
     * DeclaredColumns' methods, which copy them.
     *
     * @param metadata     the record metadata containing name and column information
     * @param rowClassName the name of the class, nested in the generated test class
     * @return a TypeSpec representing the class
     */
    public static TypeSpec generateRowClass(RecordMetadata metadata, ClassName rowClassName) {
        List<String> columnNames = metadata.getColumnNames();
        List<String> columnTypes = metadata.getColumnTypes();
        List<String> fieldNames = new ArrayList<>(columnNames.size());
        List<TypeName> fieldTypes = new ArrayList<>(columnNames.size());
        for (int i = 0; i < columnNames.size(); i++) {
            fieldNames.add(componentName(metadata, columnNames.get(i)));
            fieldTypes.add(getTypeNameForColumnType(columnTypes.get(i)));
        }

        TypeSpec.Builder rowClass = TypeSpec.classBuilder(rowClassName)
                .addModifiers(Modifier.PUBLIC, Modifier.STATIC, Modifier.FINAL)
                .addSuperinterface(ParameterizedTypeName.get(ClassName.get(DeclaredColumns.class), rowClassName));
        for (int i = 0; i < fieldNames.size(); i++) {
            rowClass.addField(FieldSpec.builder(fieldTypes.get(i), fieldNames.get(i), Modifier.PRIVATE, Modifier.FINAL)
                    .build());
        }
        ArrayTypeName names = ArrayTypeName.of(String.class);
        rowClass.addField(FieldSpec.builder(names, DECLARED_FIELD_NAMES, Modifier.PRIVATE, Modifier.TRANSIENT).build());

        MethodSpec.Builder constructor = MethodSpec.constructorBuilder().addModifiers(Modifier.PUBLIC);
        for (int i = 0; i < fieldNames.size(); i++) {
            constructor.addParameter(fieldTypes.get(i), fieldNames.get(i));
            constructor.addStatement("this.$N = $N", fieldNames.get(i), fieldNames.get(i));
        }
        rowClass.addMethod(constructor.build());

        for (int i = 0; i < fieldNames.size(); i++) {
            rowClass.addMethod(MethodSpec.methodBuilder(fieldNames.get(i))
                    .addModifiers(Modifier.PUBLIC)
                    .returns(fieldTypes.get(i))
                    .addStatement("return $N", fieldNames.get(i))
                    .build());
        }

        rowClass.addMethod(MethodSpec.methodBuilder(DECLARED_FIELD_NAMES)
                .addAnnotation(Override.class)
                .addModifiers(Modifier.PUBLIC)
                .returns(names)
                .addStatement("return $1N == null ? null : $1N.clone()", DECLARED_FIELD_NAMES)
                .build());
        rowClass.addMethod(MethodSpec.methodBuilder(DECLARED_FIELD_NAMES)
                .addAnnotation(Override.class)
                .addModifiers(Modifier.PUBLIC)
                .returns(rowClassName)
                .addParameter(names, DECLARED_FIELD_NAMES)
                .varargs()
                .addStatement("this.$1N = $1N.clone()", DECLARED_FIELD_NAMES)
                .addStatement("return this")
                .build());

        CodeBlock.Builder comparison = CodeBlock.builder();
        for (int i = 0; i < fieldNames.size(); i++) {
            // a statement's further lines are indented twice
            String format = i == 0 ? "return $T.equals(this.$N, that.$N)" : "\n&& $T.equals(this.$N, that.$N)";
            comparison.add(format, Objects.class, fieldNames.get(i), fieldNames.get(i));
        }
        rowClass.addMethod(MethodSpec.methodBuilder("equals")
                .addAnnotation(Override.class)
                .addModifiers(Modifier.PUBLIC)
                .returns(TypeName.BOOLEAN)
                .addParameter(Object.class, "o")
                .beginControlFlow("if (this == o)")
                .addStatement("return true")
                .endControlFlow()
                .beginControlFlow("if (!(o instanceof $T that))", rowClassName)
                .addStatement("return false")
                .endControlFlow()
                .addStatement(comparison.build())
                .build());

        rowClass.addMethod(MethodSpec.methodBuilder("hashCode")
                .addAnnotation(Override.class)
                .addModifiers(Modifier.PUBLIC)
                .returns(TypeName.INT)
                .addStatement("return $T.hash($L)", Objects.class, String.join(", ", fieldNames))
                .build());

        // "AccountsParam[name=" + name + ", email=" + email + "]"
        CodeBlock.Builder text = CodeBlock.builder();
        for (int i = 0; i < fieldNames.size(); i++) {
            String opening = (i == 0 ? rowClassName.simpleName() + "[" : ", ") + fieldNames.get(i) + "=";
            text.add(i == 0 ? "$S + $N" : " + $S + $N", opening, fieldNames.get(i));
        }
        text.add(" + $S", "]");
        rowClass.addMethod(MethodSpec.methodBuilder("toString")
                .addAnnotation(Override.class)
                .addModifiers(Modifier.PUBLIC)
                .returns(String.class)
                .addStatement("return $L", text.build())
                .build());

        return rowClass.build();
    }

    /**
     * Returns the name of the record component, or field, a data table column is mapped to. A column holding an
     * Examples placeholder keeps the placeholder in the name, so that the generated type doesn't compile.
     *
     * @param metadata   the record metadata
     * @param columnName the column name, as the record metadata has it
     * @return the component's name
     */
    public static String componentName(RecordMetadata metadata, String columnName) {
        return metadata.holdsPlaceholder(columnName)
                ? ParameterNamingUtils.toPlaceholderDeclaredName(columnName)
                : ParameterNamingUtils.toDeclaredName(columnName);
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
