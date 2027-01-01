package dev.specbinder.processor.gherkin.utils;

import dev.specbinder.processor.utils.ConstructorMappingUtils;
import dev.specbinder.processor.utils.ParameterNamingUtils;

import javax.lang.model.element.TypeElement;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Metadata about a generated record type for LIST_OF_OBJECT_PARAMS data table handling.
 * This class stores information about the record name and its fields (columns),
 * and supports merging columns from multiple data table usages.
 */
public class RecordMetadata {

    private final String recordName;
    private final List<String> columnNames;
    private final List<String> columnTypes;

    // The field names of the columns whose name holds an Examples placeholder in one of the record's data tables
    private final Set<String> placeholderFieldNames = new HashSet<>();

    // Fields for tracking existing type from base class hierarchy
    private TypeElement existingType;
    private ConstructorMappingUtils.MappingResult constructorMapping;

    // Flag indicating that we need to generate an overloaded method
    // This happens when an inherited method exists but its List parameter type
    // doesn't have a constructor that can accept all data table columns
    private boolean needsOverloadedMethod;

    /**
     * Creates a new RecordMetadata with the specified record name.
     *
     * @param recordName the name of the record type (e.g., "Users")
     */
    public RecordMetadata(String recordName) {
        this.recordName = recordName;
        this.columnNames = new ArrayList<>();
        this.columnTypes = new ArrayList<>();
    }

    /**
     * Merges columns from a data table into this record.
     * Maintains insertion order. Columns of different data tables whose names give the same field name, e.g. "first
     * name" and "First Name", are one column, kept under the name it was first written with. Within one data table such
     * columns are a repeated name: each stays a column of its own, so the record gets that field twice and doesn't
     * compile, rather than losing a value.
     * All columns are currently treated as String type.
     *
     * @param newColumns the list of column names to merge
     */
    public void mergeColumns(List<String> newColumns) {
        for (int i = 0; i < newColumns.size(); i++) {
            if (recordIndexOf(newColumns, i) < 0) {
                columnNames.add(newColumns.get(i));
                columnTypes.add("String");
            }
        }
    }

    /**
     * Merges columns with their inferred types from a data table into this record.
     * Maintains insertion order. Columns of different data tables whose names give the same field name, e.g. "first
     * name" and "First Name", are one column, kept under the name it was first written with. Within one data table such
     * columns are a repeated name: each stays a column of its own, so the record gets that field twice and doesn't
     * compile, rather than losing a value.
     * If a column already exists with a different type, the type is updated to String
     * to ensure compatibility with all usages.
     *
     * @param newColumns the list of column names to merge
     * @param newTypes the list of inferred types corresponding to the column names
     */
    public void mergeColumnsWithTypes(List<String> newColumns, List<String> newTypes) {
        if (newColumns.size() != newTypes.size()) {
            throw new IllegalArgumentException(
                    "Column names and types must have the same size. Got " +
                    newColumns.size() + " columns and " + newTypes.size() + " types."
            );
        }

        for (int i = 0; i < newColumns.size(); i++) {
            String column = newColumns.get(i);
            String type = newTypes.get(i);

            int existingIndex = recordIndexOf(newColumns, i);
            if (existingIndex >= 0) {
                // Column already exists - check if types match
                String existingType = columnTypes.get(existingIndex);
                if (!existingType.equals(type)) {
                    // Type conflict - fall back to String
                    columnTypes.set(existingIndex, "String");
                }
            } else {
                // New column - add it with its type
                columnNames.add(column);
                columnTypes.add(type);
            }
        }
    }

    /**
     * Gets the record name.
     *
     * @return the record name (e.g., "Users")
     */
    public String getRecordName() {
        return recordName;
    }

    /**
     * Gets the ordered list of column names for this record.
     *
     * @return the list of column names
     */
    public List<String> getColumnNames() {
        return columnNames;
    }

    /**
     * Returns the index of this record's column that gives the same field name as the given column name, e.g. the
     * column "first name" for "First Name".
     *
     * @param columnName the column name, as written in a data table
     * @return the index of the column, or -1 when this record has no such column
     */
    public int indexOfColumn(String columnName) {
        return indexOfSameField(columnNames, columnName);
    }

    /**
     * Returns the index of the column name in the list that gives the same field name as the given column name, e.g.
     * "first name" for "First Name". The columns of different data tables for one record can be written differently.
     *
     * @param columnNames the column names to look in, e.g. the header of a data table
     * @param columnName the column name to look for
     * @return the index of the first column name giving the same field name, or -1 when there is none
     */
    public static int indexOfSameField(List<String> columnNames, String columnName) {
        return indexOfSameField(columnNames, columnName, 0);
    }

    /**
     * Returns the index of the data table column a column of this record takes its values from. A field name can be
     * repeated in a record, when a data table repeats a column name: the record's second field of a name takes the
     * values of the table's second column giving that name.
     *
     * @param recordColumnIndex the index of the record's column
     * @param tableColumnNames the column names of the data table, as written in it
     * @return the index of the data table's column, or -1 when the data table has no such column
     */
    public int tableIndexOf(int recordColumnIndex, List<String> tableColumnNames) {
        String columnName = columnNames.get(recordColumnIndex);
        int occurrence = occurrenceOfSameField(columnNames, recordColumnIndex);
        return indexOfSameField(tableColumnNames, columnName, occurrence);
    }

    /**
     * Returns the index of this record's column a data table's column is one with, as {@link #tableIndexOf} pairs
     * them: the data table's second column giving a field name is the record's second column giving it.
     */
    private int recordIndexOf(List<String> tableColumnNames, int tableColumnIndex) {
        String columnName = tableColumnNames.get(tableColumnIndex);
        int occurrence = occurrenceOfSameField(tableColumnNames, tableColumnIndex);
        return indexOfSameField(columnNames, columnName, occurrence);
    }

    /**
     * Returns how many column names before the given one give the same field name.
     */
    private static int occurrenceOfSameField(List<String> columnNames, int index) {
        String fieldName = ParameterNamingUtils.toMethodParameterName(columnNames.get(index));
        int occurrence = 0;
        for (int i = 0; i < index; i++) {
            if (ParameterNamingUtils.toMethodParameterName(columnNames.get(i)).equals(fieldName)) {
                occurrence++;
            }
        }
        return occurrence;
    }

    /**
     * Returns the index of the column name in the list that is the given occurrence, counted from 0, of a name giving
     * the same field name as the given column name, or -1 when there are fewer.
     */
    private static int indexOfSameField(List<String> columnNames, String columnName, int occurrence) {
        String fieldName = ParameterNamingUtils.toMethodParameterName(columnName);
        int found = 0;
        for (int i = 0; i < columnNames.size(); i++) {
            if (ParameterNamingUtils.toMethodParameterName(columnNames.get(i)).equals(fieldName)) {
                if (found == occurrence) {
                    return i;
                }
                found++;
            }
        }
        return -1;
    }

    /**
     * Marks a column whose name holds an Examples placeholder, e.g. "&lt;contact&gt;". The name takes another value in
     * each example, so no one field can stand for it: the record is written with the placeholder in the field's name.
     *
     * @param columnName the column name, as written in a data table
     */
    public void markPlaceholderColumn(String columnName) {
        placeholderFieldNames.add(ParameterNamingUtils.toMethodParameterName(columnName));
    }

    /**
     * Checks whether a column's name holds an Examples placeholder in one of this record's data tables, however the
     * column is written in the others.
     *
     * @param columnName the column name, as written in a data table
     * @return true when the column was {@link #markPlaceholderColumn marked}
     */
    public boolean holdsPlaceholder(String columnName) {
        return placeholderFieldNames.contains(ParameterNamingUtils.toMethodParameterName(columnName));
    }

    /**
     * Gets the ordered list of column types for this record.
     * Currently all types are "String".
     *
     * @return the list of column types
     */
    public List<String> getColumnTypes() {
        return columnTypes;
    }

    /**
     * Sets the existing type from the base class hierarchy and its constructor mapping.
     *
     * @param existingType the TypeElement representing the existing inner type
     * @param mapping the mapping result showing how data table columns map to constructor parameters
     */
    public void setExistingType(TypeElement existingType, ConstructorMappingUtils.MappingResult mapping) {
        this.existingType = existingType;
        this.constructorMapping = mapping;
    }

    /**
     * Checks if this record metadata has an existing type from the base class hierarchy.
     *
     * @return true if an existing type is being reused, false otherwise
     */
    public boolean hasExistingType() {
        return existingType != null;
    }

    /**
     * Gets the existing type from the base class hierarchy, if any.
     *
     * @return the TypeElement representing the existing inner type, or null if none
     */
    public TypeElement getExistingType() {
        return existingType;
    }

    /**
     * Gets the constructor mapping result for the existing type.
     *
     * @return the MappingResult showing how columns map to constructor parameters, or null if no existing type
     */
    public ConstructorMappingUtils.MappingResult getConstructorMapping() {
        return constructorMapping;
    }

    /**
     * Sets the flag indicating that an overloaded method needs to be generated.
     * This is set when an inherited method exists but its List parameter type
     * doesn't have a constructor that can accept all data table columns.
     *
     * @param needsOverloadedMethod true if an overloaded method should be generated
     */
    public void setNeedsOverloadedMethod(boolean needsOverloadedMethod) {
        this.needsOverloadedMethod = needsOverloadedMethod;
    }

    /**
     * Checks if an overloaded method needs to be generated for this record type.
     *
     * @return true if an overloaded method should be generated, false otherwise
     */
    public boolean needsOverloadedMethod() {
        return needsOverloadedMethod;
    }
}
