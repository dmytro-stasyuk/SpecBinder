package dev.specbinder.reporter.internal;

import org.junit.jupiter.params.provider.CsvSource;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * The values of the Examples row a Scenario Outline invocation ran, read from the outline method's
 * {@code @CsvSource} tables — SpecBinder copies each Examples table of the spec into one, its headings first.
 * <p>
 * Read from the table rather than from the invocation's display name, whose format is JUnit's to choose: JUnit 6
 * puts each text value in quotes, a value holding ", " can't be told from the separator between two values, and
 * a long value is cut short. JUnit numbers the invocations 1, 2, 3 … through the method's tables in order, so the
 * number names the row.
 * <p>
 * Kept apart from the reporter so that JUnit's params API is only loaded for an outline, whose
 * {@code @ParameterizedTest} brings it along anyway.
 */
public final class ExamplesRowReader {

    private ExamplesRowReader() {
    }

    /**
     * The row's values keyed by column heading, in table order, an empty cell as an empty value; {@code null} when
     * the method holds no {@code @CsvSource} table with headings, or fewer rows than {@code invocationIndex}.
     *
     * @param testMethod      the outline method JUnit invoked
     * @param invocationIndex JUnit's 1-based number of the invocation
     */
    public static Map<String, String> read(Method testMethod, int invocationIndex) {
        if (testMethod == null || invocationIndex < 1) {
            return null;
        }
        int remaining = invocationIndex;
        for (CsvSource table : testMethod.getAnnotationsByType(CsvSource.class)) {
            if (!table.useHeadersInDisplayName()) {
                return null;
            }
            List<String> records = recordsOf(table);
            if (records.isEmpty()) {
                continue;
            }
            int rowCount = records.size() - 1;
            if (remaining > rowCount) {
                remaining -= rowCount;
                continue;
            }
            String delimiter = delimiterOf(table);
            List<String> headings = cellsOf(records.get(0), delimiter);
            List<String> values = cellsOf(records.get(remaining), delimiter);
            Map<String, String> row = new LinkedHashMap<>();
            for (int i = 0; i < headings.size() && i < values.size(); i++) {
                row.put(headings.get(i), values.get(i));
            }
            return row.isEmpty() ? null : row;
        }
        return null;
    }

    /**
     * The table's records, headings first, as JUnit reads them: blank lines are skipped, and so are the lines of
     * a text block that start with {@code #}, which JUnit takes as comments.
     */
    private static List<String> recordsOf(CsvSource table) {
        boolean textBlock = !table.textBlock().isEmpty();
        String[] lines = textBlock ? table.textBlock().split("\\R") : table.value();
        List<String> records = new ArrayList<>(lines.length);
        for (String line : lines) {
            String stripped = line.strip();
            if (stripped.isEmpty() || (textBlock && stripped.startsWith("#"))) {
                continue;
            }
            records.add(line);
        }
        return records;
    }

    private static String delimiterOf(CsvSource table) {
        if (!table.delimiterString().isEmpty()) {
            return table.delimiterString();
        }
        return table.delimiter() == '\0' ? "," : String.valueOf(table.delimiter());
    }

    /** A record's cells, each stripped of the padding around it as JUnit strips it; a trailing empty cell kept. */
    private static List<String> cellsOf(String record, String delimiter) {
        String[] cells = record.split(Pattern.quote(delimiter), -1);
        List<String> stripped = new ArrayList<>(cells.length);
        for (String cell : cells) {
            stripped.add(cell.strip());
        }
        return stripped;
    }
}
