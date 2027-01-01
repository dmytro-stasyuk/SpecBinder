package dev.specbinder.processor.gherkin.utils;

import dev.specbinder.processor.exception.ProcessingException;
import dev.specbinder.processor.utils.NullAndEmptyCells;
import io.cucumber.messages.types.TableCell;
import io.cucumber.messages.types.TableRow;

import java.util.*;
import java.util.function.BiFunction;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Collects metadata about data tables in a feature for LIST_OF_OBJECT_PARAMS generation.
 * This class is used during the first pass of processing to identify all record types
 * that need to be generated and merge their column definitions.
 */
public class DataTableCollector {

    private static final Pattern PLACEHOLDER = Pattern.compile("<([^>]+)>");

    private final Map<String, RecordMetadata> recordMetadataMap = new LinkedHashMap<>();
    // The record name of each composite step's data table that isn't named after its parent step, by composite step
    // method name
    private final Map<String, String> compositeStepRecordNames = new HashMap<>();

    // Whether every decimal column is typed BigDecimal, rather than only one with a decimal ending in a zero
    private final boolean alwaysUseBigDecimal;

    /**
     * Constructs a new DataTableCollector.
     */
    public DataTableCollector() {
        this(false);
    }

    /**
     * Constructs a new DataTableCollector.
     *
     * @param alwaysUseBigDecimal whether every decimal column is typed BigDecimal
     */
    public DataTableCollector(boolean alwaysUseBigDecimal) {
        this.alwaysUseBigDecimal = alwaysUseBigDecimal;
    }

    /**
     * Registers a data table usage with its step text and column headers.
     * If a record with the same name already exists, the columns are merged.
     *
     * @param stepText      the full step text including keyword (e.g., "Given the following users")
     * @param columnHeaders the list of column headers from the data table
     */
    public void registerDataTable(String stepText, List<String> columnHeaders) {
        String recordName = deriveRecordNameFromStepText(stepText);

        RecordMetadata metadata = recordMetadataMap.computeIfAbsent(
                recordName,
                k -> new RecordMetadata(recordName)
        );

        metadata.mergeColumns(columnHeaders);
    }

    /**
     * Records the record name a composite step's data table is built with, when it isn't named after its parent step,
     * e.g. after the sub-step taking the data table as {@code "<$dataTable>"}.
     *
     * @param compositeMethodName the composite step method name
     * @param recordName the record name of the composite step's data table
     */
    public void setCompositeStepRecordName(String compositeMethodName, String recordName) {
        compositeStepRecordNames.put(compositeMethodName, recordName);
    }

    /**
     * Returns the record name a composite step's data table is built with, or null when it is named after its parent
     * step like the data table of a regular step.
     *
     * @param compositeMethodName the composite step method name
     * @return the record name of the composite step's data table, or null
     */
    public String getCompositeStepRecordName(String compositeMethodName) {
        return compositeStepRecordNames.get(compositeMethodName);
    }

    /**
     * Derives a record name from step text by extracting the last word.
     * The last word is cleaned of punctuation, capitalized, and "Param" suffix is added.
     *
     * @param stepText the step text (e.g., "Given the following users:")
     * @return the derived record name (e.g., "UsersParam")
     * @throws ProcessingException if a valid record name cannot be derived
     */
    public String deriveRecordNameFromStepText(String stepText) {
        String lastWord = extractLastWord(stepText);

        // Capitalize first letter for record name (PascalCase) and add "Param" suffix
        return Character.toUpperCase(lastWord.charAt(0)) + lastWord.substring(1) + "Param";
    }

    /**
     * Derives a parameter name from step text by extracting the last word.
     * The last word is cleaned of punctuation and converted to camelCase (lowercase first letter).
     *
     * @param stepText the step text (e.g., "Given the following users:")
     * @return the derived parameter name (e.g., "users")
     * @throws ProcessingException if a valid parameter name cannot be derived
     */
    public String deriveParameterNameFromStepText(String stepText) {
        String lastWord = extractLastWord(stepText);

        // Lowercase first letter for parameter name (camelCase)
        return Character.toLowerCase(lastWord.charAt(0)) + lastWord.substring(1);
    }

    /**
     * Extracts and validates the last word from step text.
     * The last word is cleaned of punctuation and converted to proper camel case if necessary.
     *
     * @param stepText the step text (e.g., "Given the following users:")
     * @return the cleaned last word (e.g., "users")
     * @throws ProcessingException if a valid word cannot be extracted
     */
    private String extractLastWord(String stepText) {
        String[] words = stepText.trim().split("\\s+");

        if (words.length < 2) {
            throw new ProcessingException(
                    "Cannot derive record name from step: " + stepText +
                            ". Step must have at least two words.");
        }

        // Walk backwards to find the last word containing alphanumeric characters
        String lastWord = null;
        for (int i = words.length - 1; i >= 0; i--) {
            String candidate = words[i];
            if (candidate.contains("-")) {
                candidate = convertHyphenatedToCamelCase(candidate);
            }
            candidate = candidate.replaceAll("[^a-zA-Z0-9]", "");
            if (!candidate.isEmpty() && Character.isJavaIdentifierStart(candidate.charAt(0))) {
                lastWord = candidate;
                break;
            }
        }

        if (lastWord == null) {
            throw new ProcessingException(
                    "Cannot derive valid record name from step: " + stepText +
                            ". No word contains valid Java identifier characters.");
        }

        // Handle all-caps words (e.g., "API" -> "Api")
        lastWord = convertAllCapsToProperCase(lastWord);

        return lastWord;
    }

    /**
     * Converts a hyphenated word to camel case.
     * Example: "user-settings" -> "userSettings"
     *
     * @param word the hyphenated word
     * @return the camel case version
     */
    private String convertHyphenatedToCamelCase(String word) {
        String[] parts = word.split("-");
        StringBuilder result = new StringBuilder();

        for (int i = 0; i < parts.length; i++) {
            String part = parts[i].replaceAll("[^a-zA-Z0-9]", "");
            if (part.isEmpty()) {
                continue;
            }

            if (i == 0) {
                // First part: keep lowercase
                result.append(part.toLowerCase());
            } else {
                // Subsequent parts: capitalize first letter
                result.append(Character.toUpperCase(part.charAt(0)));
                if (part.length() > 1) {
                    result.append(part.substring(1).toLowerCase());
                }
            }
        }

        return result.toString();
    }

    /**
     * Converts an all-caps word to proper case (only first letter uppercase).
     * Example: "API" -> "Api"
     *
     * @param word the word to convert
     * @return the proper case version, or the original word if not all-caps
     */
    private String convertAllCapsToProperCase(String word) {
        if (word.length() <= 1) {
            return word;
        }

        // Check if the word is all uppercase
        boolean isAllCaps = true;
        for (char c : word.toCharArray()) {
            if (Character.isLetter(c) && !Character.isUpperCase(c)) {
                isAllCaps = false;
                break;
            }
        }

        if (isAllCaps) {
            // Convert to: first letter uppercase, rest lowercase
            return Character.toUpperCase(word.charAt(0)) + word.substring(1).toLowerCase();
        }

        return word;
    }

    /**
     * Gets the map of record metadata collected so far.
     *
     * @return the map of record name to RecordMetadata
     */
    public Map<String, RecordMetadata> getRecordMetadataMap() {
        return recordMetadataMap;
    }

    /**
     * Registers a data table usage with type inference based on column values.
     * Analyzes all data rows to infer the most specific type for each column.
     * If a record with the same name already exists, the columns and types are merged.
     *
     * @param stepText the full step text including keyword (e.g., "Given the following users")
     * @param dataTableRows the list of table rows from the data table (header + data rows)
     */
    public void registerDataTableWithTypeInference(String stepText, List<TableRow> dataTableRows) {
        registerDataTableWithTypeInference(stepText, dataTableRows, (column, cellValue) -> null);
    }

    /**
     * Registers a data table usage with type inference based on column values, where some cells have a known type
     * instead of a type inferred from their text, e.g. a composite sub-step's cell holding only a reference to a
     * value of its parent step. A column whose known and inferred types differ becomes a String column.
     *
     * @param stepText the full step text including keyword (e.g., "Given the following users")
     * @param dataTableRows the list of table rows from the data table (header + data rows)
     * @param knownCellType returns the type of a cell with a known type from its column and value, or null for other
     *                      cells
     */
    public void registerDataTableWithTypeInference(String stepText, List<TableRow> dataTableRows,
                                                   BiFunction<String, String, String> knownCellType) {
        if (dataTableRows == null || dataTableRows.isEmpty()) {
            throw new ProcessingException("Data table has no rows for step: " + stepText);
        }

        // First row is headers
        TableRow headerRow = dataTableRows.get(0);
        List<String> columnHeaders = new ArrayList<>();
        for (TableCell cell : headerRow.getCells()) {
            columnHeaders.add(cell.getValue().trim());
        }

        // Collect values for each column from all data rows, and the types of cells with a known type
        int columnCount = columnHeaders.size();
        List<List<String>> columnValues = new ArrayList<>(columnCount);
        List<Set<String>> columnKnownTypes = new ArrayList<>(columnCount);
        for (int i = 0; i < columnCount; i++) {
            columnValues.add(new ArrayList<>());
            columnKnownTypes.add(new LinkedHashSet<>());
        }

        // Skip header row (index 0), process data rows starting from index 1
        for (int rowIndex = 1; rowIndex < dataTableRows.size(); rowIndex++) {
            TableRow dataRow = dataTableRows.get(rowIndex);
            List<TableCell> cells = dataRow.getCells();

            for (int colIndex = 0; colIndex < columnCount && colIndex < cells.size(); colIndex++) {
                String cellValue = cells.get(colIndex).getValue().trim();
                String cellType = knownCellType.apply(columnHeaders.get(colIndex), cellValue);
                if (cellType != null) {
                    columnKnownTypes.get(colIndex).add(cellType);
                } else {
                    columnValues.get(colIndex).add(cellValue);
                }
            }
        }

        // Infer type for each column
        List<String> inferredTypes = new ArrayList<>(columnCount);
        for (int i = 0; i < columnCount; i++) {
            inferredTypes.add(columnType(columnValues.get(i), columnKnownTypes.get(i)));
        }

        // Register the record with inferred types
        String recordName = deriveRecordNameFromStepText(stepText);

        RecordMetadata metadata = recordMetadataMap.computeIfAbsent(
                recordName,
                k -> new RecordMetadata(recordName)
        );

        metadata.mergeColumnsWithTypes(columnHeaders, inferredTypes);
    }

    /**
     * Returns the type of a column from the values of its cells and the known types of its other cells: the known type
     * when the cells agree on one type, String otherwise.
     */
    private String columnType(List<String> values, Set<String> knownTypes) {
        if (knownTypes.isEmpty()) {
            return TypeInferenceUtils.inferTypeForColumn(values, alwaysUseBigDecimal);
        }
        Set<String> types = new LinkedHashSet<>(knownTypes);
        // Empty cells and cells written null become null, so they don't decide the type
        if (values.stream().anyMatch(value -> !NullAndEmptyCells.passesNull(value))) {
            types.add(TypeInferenceUtils.inferTypeForColumn(values, alwaysUseBigDecimal));
        }
        return types.size() == 1 ? types.iterator().next() : "String";
    }

    /**
     * Registers a data table usage with type inference from Examples table columns.
     * For Scenario Outlines, data table cells contain placeholders in angle brackets.
     * This method extracts placeholders from data table cells and infers types from
     * the corresponding Examples table columns.
     *
     * @param stepText the full step text including keyword (e.g., "Given the following users")
     * @param dataTableRows the list of table rows from the data table (header + data rows)
     * @param examples the list of Examples tables from the Scenario Outline
     */
    public void registerDataTableWithExamples(
            String stepText,
            List<TableRow> dataTableRows,
            List<io.cucumber.messages.types.Examples> examples) {

        if (dataTableRows == null || dataTableRows.isEmpty()) {
            throw new ProcessingException("Data table has no rows for step: " + stepText);
        }

        if (examples == null || examples.isEmpty()) {
            throw new ProcessingException("No Examples table found for Scenario Outline with step: " + stepText);
        }

        // Extract column headers from data table
        TableRow headerRow = dataTableRows.get(0);
        List<String> columnHeaders = new ArrayList<>();
        for (TableCell cell : headerRow.getCells()) {
            columnHeaders.add(cell.getValue().trim());
        }

        // Get the first Examples table (multiple Examples tables are merged into one in practice)
        io.cucumber.messages.types.Examples examplesTable = examples.get(0);
        TableRow examplesHeaderRow = examplesTable.getTableHeader().orElseThrow(
                () -> new ProcessingException("Examples table has no header for step: " + stepText)
        );

        // Build a map of Examples column name -> column values for type inference
        List<String> examplesColumnNames = new ArrayList<>();
        for (TableCell cell : examplesHeaderRow.getCells()) {
            examplesColumnNames.add(cell.getValue().trim());
        }

        // Collect values for each Examples column
        int examplesColumnCount = examplesColumnNames.size();
        List<List<String>> examplesColumnValues = new ArrayList<>(examplesColumnCount);
        for (int i = 0; i < examplesColumnCount; i++) {
            examplesColumnValues.add(new ArrayList<>());
        }

        for (TableRow exampleRow : examplesTable.getTableBody()) {
            List<TableCell> cells = exampleRow.getCells();
            for (int colIndex = 0; colIndex < examplesColumnCount && colIndex < cells.size(); colIndex++) {
                String cellValue = cells.get(colIndex).getValue().trim();
                examplesColumnValues.get(colIndex).add(cellValue);
            }
        }

        // For each data table column, determine its type by combining Examples values and literal values
        List<String> dataTableColumnTypes = new ArrayList<>(columnHeaders.size());

        for (int colIndex = 0; colIndex < columnHeaders.size(); colIndex++) {
            // Collect all cell values for this column across all data rows
            List<String> columnCellValues = new ArrayList<>();

            for (int rowIndex = 1; rowIndex < dataTableRows.size(); rowIndex++) {
                TableRow dataRow = dataTableRows.get(rowIndex);
                List<TableCell> cells = dataRow.getCells();

                if (colIndex < cells.size()) {
                    String cellValue = cells.get(colIndex).getValue().trim();
                    columnCellValues.add(cellValue);
                }
            }

            // Determine the type for this column
            String columnType = inferTypeForDataTableColumn(
                    columnCellValues,
                    examplesColumnNames,
                    examplesColumnValues
            );

            dataTableColumnTypes.add(columnType);
        }

        // Register the record with inferred types
        String recordName = deriveRecordNameFromStepText(stepText);

        RecordMetadata metadata = recordMetadataMap.computeIfAbsent(
                recordName,
                k -> new RecordMetadata(recordName)
        );

        metadata.mergeColumnsWithTypes(columnHeaders, dataTableColumnTypes);

        // A column name holding a placeholder takes another value in each example, so no one field can stand for it
        Set<String> placeholderNames = examplesColumnNames(examples);
        for (String columnHeader : columnHeaders) {
            if (holdsPlaceholder(columnHeader, placeholderNames)) {
                metadata.markPlaceholderColumn(columnHeader);
            }
        }
    }

    /**
     * Returns the column names of all Examples tables of a Scenario Outline: the names its placeholders can have.
     */
    private static Set<String> examplesColumnNames(List<io.cucumber.messages.types.Examples> examples) {
        Set<String> names = new LinkedHashSet<>();
        for (io.cucumber.messages.types.Examples examplesTable : examples) {
            examplesTable.getTableHeader().ifPresent(header ->
                    header.getCells().forEach(cell -> names.add(cell.getValue().trim())));
        }
        return names;
    }

    /**
     * Checks whether a data table column name holds a placeholder, i.e. text in angle brackets that names a column of
     * the Examples table, e.g. "&lt;contact&gt;" or "&lt;kind&gt; email". Other text in angle brackets is part of the
     * name.
     */
    private static boolean holdsPlaceholder(String columnName, Set<String> examplesColumnNames) {
        Matcher matcher = PLACEHOLDER.matcher(columnName);
        while (matcher.find()) {
            if (examplesColumnNames.contains(matcher.group(1))) {
                return true;
            }
        }
        return false;
    }

    /**
     * Infers the type for a data table column by analyzing cell values and placeholder mappings.
     * Combines Examples column values (for placeholder cells) with literal values from the data table,
     * then infers the type from the combined set of values.
     *
     * @param columnCellValues the list of cell values for this column from all data rows
     * @param examplesColumnNames the list of Examples column names
     * @param examplesColumnValues the list of value lists for each Examples column
     * @return the inferred type for the data table column
     */
    private String inferTypeForDataTableColumn(
            List<String> columnCellValues,
            List<String> examplesColumnNames,
            List<List<String>> examplesColumnValues) {

        // Collect all values that should be considered for type inference:
        // - For placeholder cells: add the corresponding Examples column values
        // - For literal cells: add the literal value itself
        List<String> allValuesForInference = new ArrayList<>();

        for (String cellValue : columnCellValues) {
            if (isExactPlaceholder(cellValue)) {
                // Extract placeholder name (e.g., "<qty>" -> "qty")
                String placeholderName = extractPlaceholderName(cellValue);

                // Find the corresponding Examples column and add its values
                int examplesIndex = examplesColumnNames.indexOf(placeholderName);
                if (examplesIndex >= 0) {
                    allValuesForInference.addAll(examplesColumnValues.get(examplesIndex));
                }
            } else {
                // This is a literal value or mixed content
                allValuesForInference.add(cellValue);
            }
        }

        // Infer type from the combined values
        if (!allValuesForInference.isEmpty()) {
            return TypeInferenceUtils.inferTypeForColumn(allValuesForInference, alwaysUseBigDecimal);
        }

        // Default to String if unable to infer
        return "String";
    }

    /**
     * Checks if a cell value is an exact placeholder (e.g., "<qty>").
     *
     * @param cellValue the cell value to check
     * @return true if the cell value is an exact placeholder
     */
    private boolean isExactPlaceholder(String cellValue) {
        return cellValue.matches("^<[^>]+>$");
    }

    /**
     * Extracts the placeholder name from a placeholder string.
     * Example: "<qty>" -> "qty"
     *
     * @param placeholder the placeholder string (e.g., "<qty>")
     * @return the placeholder name (e.g., "qty")
     */
    private String extractPlaceholderName(String placeholder) {
        return placeholder.substring(1, placeholder.length() - 1);
    }

    /**
     * Checks if any data tables have been registered.
     *
     * @return true if at least one data table has been registered, false otherwise
     */
    public boolean hasDataTables() {
        return !recordMetadataMap.isEmpty();
    }
}
