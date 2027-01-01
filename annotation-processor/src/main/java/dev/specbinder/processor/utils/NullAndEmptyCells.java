package dev.specbinder.processor.utils;

/**
 * The cells of data tables passed as objects, and the values of Examples tables, that stand for null or an empty
 * string: a cell written exactly {@code null} passes null, one written {@code ""} an empty string, and one written
 * {@code "null"} the text null. A blank cell passes null, as it always has. Any other cell passes its text as written,
 * double quotes included.
 * <p>
 * {@code null} doesn't decide its column's type, as a blank cell doesn't; {@code ""} and {@code "null"} are text.
 */
public final class NullAndEmptyCells {

    /**
     * A cell passing null.
     */
    public static final String NULL = "null";

    /**
     * A cell passing an empty string.
     */
    public static final String EMPTY_STRING = "\"\"";

    /**
     * A cell passing the text null.
     */
    public static final String NULL_TEXT = "\"null\"";

    private NullAndEmptyCells() {
    }

    /**
     * Whether a cell passes null: it is blank or written {@code null}. Such a cell doesn't decide its column's type.
     *
     * @param value the cell's value
     * @return true if the cell passes null
     */
    public static boolean passesNull(String value) {
        if (value == null) {
            return true;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() || NULL.equals(trimmed);
    }

    /**
     * Returns a cell's value as the types of its column are worked out from: blank for a cell written {@code null},
     * which passes null as a blank cell does, and the value as it is otherwise.
     *
     * @param value the cell's value
     * @return blank for a cell written null, the value otherwise
     */
    public static String forTyping(String value) {
        return value != null && NULL.equals(value.trim()) ? "" : value;
    }

    /**
     * Returns the Java literal a data table cell passing null, an empty string or the text null is written as, or null
     * for any other cell.
     *
     * @param value the cell's value, trimmed
     * @return {@code null}, {@code ""} or {@code "null"}, or null when the cell is none of them
     */
    public static String literalOf(String value) {
        return switch (value) {
            case NULL -> "null";
            case EMPTY_STRING -> "\"\"";
            case NULL_TEXT -> "\"null\"";
            default -> null;
        };
    }

    /**
     * Returns an Examples value as it is written in JUnit's {@code @CsvSource}, so that it arrives as a data table
     * cell written alike passes: {@code null} is left blank, {@code ""} becomes {@code ''} and {@code "null"} becomes
     * {@code 'null'}. Any other value is written as it is.
     *
     * @param value the Examples value
     * @return the value to write in the {@code @CsvSource}
     */
    public static String csvSourceValueOf(String value) {
        return switch (value.trim()) {
            case NULL -> "";
            case EMPTY_STRING -> "''";
            case NULL_TEXT -> "'null'";
            default -> value;
        };
    }
}
