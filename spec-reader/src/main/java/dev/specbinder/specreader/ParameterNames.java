package dev.specbinder.specreader;

/**
 * The Java names SpecBinder gives to what a spec names in words: a data table's column header becomes the name of the
 * row record's component, or of the constructor parameter it is passed to, and an Examples column becomes the name of
 * a test method's parameter. The annotation processor names generated code with it, and the execution reporter uses
 * it to find the row field a data table column was passed into, so the two always agree.
 */
public final class ParameterNames {

    private ParameterNames() {
    }

    /**
     * The parameter name for a header or other spec text: its words, split at white space and dots, joined in
     * camelCase, with the first word starting in lower case. A word written all in capitals keeps its case, and
     * characters that can't be part of a Java name are left out — "payment terms" becomes {@code paymentTerms},
     * "customer-ID" {@code customerID} and "ZIP" {@code ZIP}.
     *
     * @param text the header or other spec text to name
     * @return the Java name SpecBinder gives it
     */
    public static String toParameterName(String text) {

        StringBuilder parameterNameBuilder = new StringBuilder();

        String[] words = text.split("[\\s.]+");

        for (int i = 0; i < words.length; i++) {

            String word = words[i];

            // Check if the entire word is uppercase (all letter characters are uppercase)
            boolean isAllUppercase = word.chars()
                .filter(Character::isLetter)
                .allMatch(Character::isUpperCase)
                && word.chars().anyMatch(Character::isLetter); // must have at least one letter

            // Remove invalid characters
            StringBuilder sanitizedWordBuilder = new StringBuilder();
            for (char c : word.toCharArray()) {

                if (sanitizedWordBuilder.length() == 0) {
                    // nothing added yet - so check if char is suitable as a starting char
                    if (Character.isJavaIdentifierStart(c)) {
                        char wordFirstChar;
                        if (isAllUppercase) {
                            // If the whole word is uppercase, preserve it as-is
                            wordFirstChar = c;
                        } else if (parameterNameBuilder.length() == 0) {
                            // first word in method name - so use lower case
                            wordFirstChar = Character.toLowerCase(c);
                        } else {
                            // not the first word - so use upper case
                            wordFirstChar = Character.toUpperCase(c);
                        }
                        sanitizedWordBuilder.append(wordFirstChar);
                    } else if (Character.isJavaIdentifierPart(c) && parameterNameBuilder.length() > 0) {
                        // It's a digit or other valid identifier part, and we already have something in the parameter name
                        sanitizedWordBuilder.append(c);
                    } else {
                        // skip - can't use this character
                    }

                } else {

                    if (Character.isJavaIdentifierPart(c)) {
                        // Preserve the original casing of all characters except the first character of each word
                        sanitizedWordBuilder.append(c);
                    } else {
                        // skip
                    }
                }

            }

            String sanitizedWord = sanitizedWordBuilder.toString();
            parameterNameBuilder.append(sanitizedWord);

        }

        return parameterNameBuilder.toString();
    }
}
