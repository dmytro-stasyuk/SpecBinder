package dev.specbinder.specreader;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Pins the Java names {@link ParameterNames} gives to column headers. The annotation processor names a data table's
 * row record components with it and the execution reporter finds a column's row field with it, so a change here
 * changes both the generated code and the reports.
 */
class ParameterNamesTest {

    @Test
    void namesEachHeaderAsTheGeneratedCodeDoes() {

        Map<String, String> expected = new LinkedHashMap<>();
        expected.put("id", "id");
        expected.put("payment terms", "paymentTerms");
        expected.put("User Name", "userName");
        expected.put("customer-ID", "customerID");
        expected.put("e-mail", "email");
        expected.put("ZIP", "ZIP");
        expected.put("VAT number", "VATNumber");
        expected.put("first.name", "firstName");

        Map<String, String> actual = new LinkedHashMap<>();
        for (String header : expected.keySet()) {
            actual.put(header, ParameterNames.toParameterName(header));
        }

        assertEquals(expected, actual, "parameter names by header");
    }
}
