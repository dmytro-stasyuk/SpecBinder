package dev.specbinder.specreader;

import io.cucumber.gherkin.GherkinDialect;

import java.util.List;
import java.util.function.Function;
import java.util.stream.Stream;

/**
 * The kinds of Gherkin keyword, each with the English keyword a spec is rewritten to before it is parsed, and the
 * name it is called by in messages. The {@code *} step keyword is not among them, since it reads the same in every
 * language.
 * <p>
 * English has a few words SpecBinder adds to those Gherkin gives it, such as {@code User Story} for Feature; they are
 * English words like any other, so a spec can use them wherever it can use English keywords.
 */
enum KeywordKind {

    FEATURE("Feature", "Feature", true, GherkinDialect::getFeatureKeywords, List.of("User Story", "Narrative")),
    RULE("Rule", "Rule", true, GherkinDialect::getRuleKeywords, List.of()),
    BACKGROUND("Background", "Background", true, GherkinDialect::getBackgroundKeywords, List.of()),
    SCENARIO("Scenario", "Scenario", true, GherkinDialect::getScenarioKeywords, List.of("Counter Example")),
    SCENARIO_OUTLINE("Scenario Outline", "Scenario Outline", true, GherkinDialect::getScenarioOutlineKeywords,
            List.of()),
    EXAMPLES("Examples", "Examples", true, GherkinDialect::getExamplesKeywords, List.of()),
    GIVEN("Given ", "Given", false, GherkinDialect::getGivenKeywords, List.of()),
    WHEN("When ", "When", false, GherkinDialect::getWhenKeywords, List.of()),
    THEN("Then ", "Then", false, GherkinDialect::getThenKeywords, List.of()),
    AND("And ", "And", false, GherkinDialect::getAndKeywords, List.of()),
    BUT("But ", "But", false, GherkinDialect::getButKeywords, List.of());

    /**
     * The code of the language SpecBinder adds words of its own to.
     */
    private static final String ENGLISH = "en";

    private final String englishKeyword;
    private final String displayName;
    private final boolean titleKeyword;
    private final Function<GherkinDialect, List<String>> keywords;
    private final List<String> specBinderEnglishWords;

    KeywordKind(String englishKeyword, String displayName, boolean titleKeyword,
                Function<GherkinDialect, List<String>> keywords, List<String> specBinderEnglishWords) {
        this.englishKeyword = englishKeyword;
        this.displayName = displayName;
        this.titleKeyword = titleKeyword;
        this.keywords = keywords;
        this.specBinderEnglishWords = specBinderEnglishWords;
    }

    /**
     * The English keyword of this kind, as a spec line starts with it: followed by a space for a step keyword, and
     * by nothing for a title keyword, which the colon follows.
     */
    String englishKeyword() {
        return englishKeyword;
    }

    /**
     * The name of this kind in messages, e.g. {@code Then}.
     */
    String displayName() {
        return displayName;
    }

    /**
     * Whether a keyword of this kind starts a title line, such as {@code Feature: Checkout}, rather than a step.
     */
    boolean isTitleKeyword() {
        return titleKeyword;
    }

    /**
     * The keywords of this kind in the given language, without {@code *}: those Gherkin gives it, as the parser
     * matches them, followed, in English, by the words SpecBinder adds, written the same way.
     */
    List<String> keywordsOf(GherkinDialect dialect) {
        Stream<String> gherkinWords = keywords.apply(dialect).stream()
                .filter(keyword -> !keyword.strip().equals("*"));
        if (!dialect.getLanguage().equals(ENGLISH)) {
            return gherkinWords.toList();
        }
        return Stream.concat(gherkinWords, specBinderEnglishWords.stream().map(this::asKeyword)).toList();
    }

    /**
     * The words SpecBinder adds to English for this kind, which the parser doesn't know, e.g. {@code User Story} for
     * Feature, written as {@link #asKeyword(String)} writes them.
     */
    List<String> specBinderEnglishWords() {
        return specBinderEnglishWords.stream().map(this::asKeyword).toList();
    }

    /**
     * A word of this kind as a line starts with it, matched the way the parser matches a keyword of a language: a
     * title word as it is, since the colon follows it, and a step word followed by a space, unless it ends in an
     * apostrophe that joins it to the step text, as {@code qu'} does in French.
     */
    String asKeyword(String word) {
        if (titleKeyword || word.endsWith("'")) {
            return word;
        }
        return word + " ";
    }
}
