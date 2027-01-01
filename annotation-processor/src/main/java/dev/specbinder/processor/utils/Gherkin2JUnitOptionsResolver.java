package dev.specbinder.processor.utils;

import dev.specbinder.annotations.*;
import dev.specbinder.annotations.Gherkin2JUnitOptions.Verbosity;
import dev.specbinder.processor.config.GeneratorOptions;
import dev.specbinder.specreader.KeywordSynonyms;
import dev.specbinder.specreader.StripBetweenPattern;

import javax.annotation.processing.ProcessingEnvironment;
import javax.lang.model.element.*;
import javax.lang.model.util.Elements;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static dev.specbinder.annotations.Gherkin2JUnitOptions.DATA_TABLE_PARAMETER_TYPE.LIST_OF_OBJECT_PARAMS;
import static dev.specbinder.annotations.Gherkin2JUnitOptions.EMPTY_ELEMENT_BEHAVIOUR.FAIL;

/**
 * Utility class for resolving and merging Gherkin2JUnitOptions annotations from a class hierarchy.
 *
 * This class supports partial inheritance of options, where a child class can override specific
 * options while inheriting others from its parent classes.
 */
public class Gherkin2JUnitOptionsResolver {

    private Gherkin2JUnitOptionsResolver() {
        // utility class
    }

    /**
     * Resolves GeneratorOptions from the Gherkin2JUnitOptions annotation hierarchy.
     *
     * This method collects all Gherkin2JUnitOptions annotations from the class hierarchy
     * and merges them, with child values taking precedence over parent values.
     *
     * The merging strategy uses AnnotationMirror to detect which values were explicitly set
     * in the source code versus left at their annotation defaults. Only explicitly set values
     * override the accumulated result. This applies uniformly to all property types (boolean,
     * String, enum), enabling true partial inheritance across the entire class hierarchy.
     *
     * When AnnotationMirrors are not available (e.g. in test environments with mocked TypeElements),
     * falls back to reading annotations directly via {@code getAnnotation()}.
     *
     * @param annotatedClass the class to resolve options for
     * @param processingEnv the processing environment
     * @return the resolved GeneratorOptions, or a default instance if no annotations are found
     */
    public static GeneratorOptions resolveOptions(TypeElement annotatedClass, ProcessingEnvironment processingEnv) {
        List<AnnotationMirror> annotationMirrors = TypeMirrorUtils.collectAnnotationMirrorsFromHierarchy(
                annotatedClass, Gherkin2JUnitOptions.class, processingEnv
        );

        if (!annotationMirrors.isEmpty()) {
            return resolveFromAnnotationMirrors(annotationMirrors, processingEnv);
        }

        // Fallback: read annotations directly (supports test environments with mocked TypeElements)
        List<Gherkin2JUnitOptions> annotations = TypeMirrorUtils.collectAnnotationsFromHierarchy(
                annotatedClass, Gherkin2JUnitOptions.class, processingEnv
        );

        if (!annotations.isEmpty()) {
            return createFromAnnotation(annotations.get(annotations.size() - 1));
        }

        return new GeneratorOptions();
    }

    private static GeneratorOptions resolveFromAnnotationMirrors(
            List<AnnotationMirror> annotationMirrors, ProcessingEnvironment processingEnv) {

        // Start with defaults
        boolean shouldBeAbstract = true;
        String classSuffixIfConcrete = "Test";
        String classSuffixIfAbstract = "Scenarios";
        String emptyScenarioBehavior = FAIL.name();
        String emptyRuleBehavior = FAIL.name();
        String unimplementedStepBehavior = FAIL.name();
        String tagForEmptyScenarios = "new";
        String tagForEmptyRules = "new";
        String emptySpecBehavior = FAIL.name();
        String tagForEmptySpecs = "new";
        boolean addCucumberStepAnnotations = false;
        boolean placeGeneratedClassNextToAnnotatedClass = false;
        String dataTableParameterType = LIST_OF_OBJECT_PARAMS.name();
        boolean singleRecordDataTableAsObject = false;
        boolean captureDeclaredDataTableColumns = false;
        boolean enableCompositeSteps = false;
        boolean useQualifiedEnumConstants = false;
        boolean useStepKeywordInStepMethodName = false;
        boolean useCucumberAnnotationsForStepMatching = false;
        String[] supportedFileExtensions = new String[]{"feature", "specb"};
        KeywordLanguage[] keywordLanguages = new KeywordLanguage[]{KeywordLanguage.ENGLISH};
        String[] skipGenerationForTags = new String[]{};
        Verbosity verbosity = Verbosity.NORMAL;
        boolean emitScenarioHash = true;
        boolean descriptionAsAnnotation = false;
        int maxStringLiteralBytes = 65000;
        boolean skipUnchangedSpecs = false;
        String[] stripPatterns = new String[]{};
        StripBetweenPattern[] stripBetweenPatterns = new StripBetweenPattern[]{};
        boolean alwaysUseBigDecimal = false;
        boolean enableExecutionReports = false;
        // merged keyword by keyword rather than replaced, so each class's entries are kept until all are read
        List<List<KeywordSynonyms.Entry>> declaredKeywordSynonyms = new ArrayList<>();

        Elements elements = processingEnv.getElementUtils();

        // Merge annotations from parent to child (so child values override parent values)
        for (AnnotationMirror mirror : annotationMirrors) {
            // getElementValues() returns ONLY explicitly set values (not annotation defaults)
            Set<String> explicitlySetNames = mirror.getElementValues().keySet().stream()
                    .map(e -> e.getSimpleName().toString())
                    .collect(Collectors.toSet());

            // Get all values including defaults for reading actual values
            Map<? extends ExecutableElement, ? extends AnnotationValue> allValues =
                    elements.getElementValuesWithDefaults(mirror);

            for (Map.Entry<? extends ExecutableElement, ? extends AnnotationValue> entry : allValues.entrySet()) {
                String name = entry.getKey().getSimpleName().toString();

                // Only override if this value was explicitly set in the annotation
                if (!explicitlySetNames.contains(name)) {
                    continue;
                }

                Object value = entry.getValue().getValue();
                switch (name) {
                    case "shouldBeAbstract":
                        shouldBeAbstract = (Boolean) value;
                        break;
                    case "classSuffixIfConcrete":
                        classSuffixIfConcrete = (String) value;
                        break;
                    case "classSuffixIfAbstract":
                        classSuffixIfAbstract = (String) value;
                        break;
                    case "emptyScenarioBehavior":
                        if (value instanceof VariableElement) {
                            emptyScenarioBehavior = ((VariableElement) value).getSimpleName().toString();
                        }
                        break;
                    case "emptyRuleBehavior":
                        if (value instanceof VariableElement) {
                            emptyRuleBehavior = ((VariableElement) value).getSimpleName().toString();
                        }
                        break;
                    case "unimplementedStepBehavior":
                        if (value instanceof VariableElement) {
                            unimplementedStepBehavior = ((VariableElement) value).getSimpleName().toString();
                        }
                        break;
                    case "tagForEmptyScenarios":
                        tagForEmptyScenarios = (String) value;
                        break;
                    case "tagForEmptyRules":
                        tagForEmptyRules = (String) value;
                        break;
                    case "emptySpecBehavior":
                        if (value instanceof VariableElement) {
                            emptySpecBehavior = ((VariableElement) value).getSimpleName().toString();
                        }
                        break;
                    case "tagForEmptySpecs":
                        tagForEmptySpecs = (String) value;
                        break;
                    case "addCucumberStepAnnotations":
                        addCucumberStepAnnotations = (Boolean) value;
                        break;
                    case "placeGeneratedClassNextToAnnotatedClass":
                        // option removed, always false
                        break;
                    case "dataTableParameterType":
                        if (value instanceof VariableElement) {
                            dataTableParameterType = ((VariableElement) value).getSimpleName().toString();
                        }
                        break;
                    case "singleRecordDataTableAsObject":
                        singleRecordDataTableAsObject = (Boolean) value;
                        break;
                    case "captureDeclaredDataTableColumns":
                        captureDeclaredDataTableColumns = (Boolean) value;
                        break;
                    case "enableCompositeSteps":
                        enableCompositeSteps = (Boolean) value;
                        break;
                    case "useQualifiedEnumConstants":
                        useQualifiedEnumConstants = (Boolean) value;
                        break;
                    case "useStepKeywordInStepMethodName":
                        useStepKeywordInStepMethodName = (Boolean) value;
                        break;
                    case "useCucumberAnnotationsForStepMatching":
                        useCucumberAnnotationsForStepMatching = (Boolean) value;
                        break;
                    case "supportedFileExtensions":
                        if (value instanceof List<?> list) {
                            supportedFileExtensions = list.stream()
                                    .map(item -> {
                                        if (item instanceof AnnotationValue av) {
                                            return (String) av.getValue();
                                        }
                                        return item.toString();
                                    })
                                    .toArray(String[]::new);
                        }
                        break;
                    case "keywordLanguages":
                        if (value instanceof List<?> list) {
                            keywordLanguages = list.stream()
                                    .map(item -> item instanceof AnnotationValue av ? av.getValue() : item)
                                    .filter(VariableElement.class::isInstance)
                                    .map(item -> KeywordLanguage.valueOf(
                                            ((VariableElement) item).getSimpleName().toString()))
                                    .toArray(KeywordLanguage[]::new);
                        }
                        break;
                    case "keywordSynonyms":
                        if (value instanceof List<?> list) {
                            declaredKeywordSynonyms.add(toKeywordSynonymEntries(list, elements));
                        }
                        break;
                    case "skipGenerationForTags":
                        if (value instanceof List<?> list) {
                            skipGenerationForTags = list.stream()
                                    .map(item -> {
                                        if (item instanceof AnnotationValue av) {
                                            return (String) av.getValue();
                                        }
                                        return item.toString();
                                    })
                                    .toArray(String[]::new);
                        }
                        break;
                    case "verbosity":
                        if (value instanceof VariableElement) {
                            verbosity = Verbosity.valueOf(((VariableElement) value).getSimpleName().toString());
                        }
                        break;
                    case "emitScenarioHash":
                        emitScenarioHash = (Boolean) value;
                        break;
                    case "descriptionAsAnnotation":
                        descriptionAsAnnotation = (Boolean) value;
                        break;
                    case "maxStringLiteralBytes":
                        maxStringLiteralBytes = (Integer) value;
                        break;
                    case "skipUnchangedSpecs":
                        skipUnchangedSpecs = (Boolean) value;
                        break;
                    case "alwaysUseBigDecimal":
                        alwaysUseBigDecimal = (Boolean) value;
                        break;
                    case "enableExecutionReports":
                        enableExecutionReports = (Boolean) value;
                        break;
                    case "stripPatterns":
                        if (value instanceof List<?> list) {
                            stripPatterns = toStringArray(list);
                        }
                        break;
                    case "stripBetweenPatterns":
                        if (value instanceof List<?> list) {
                            stripBetweenPatterns = toStripBetweenPatterns(list, elements);
                        }
                        break;
                    default:
                        break;
                }
            }
        }

        return new GeneratorOptions(
                shouldBeAbstract,
                classSuffixIfConcrete,
                classSuffixIfAbstract,
                emptyScenarioBehavior,
                emptyRuleBehavior,
                unimplementedStepBehavior,
                tagForEmptyScenarios,
                tagForEmptyRules,
                emptySpecBehavior,
                tagForEmptySpecs,
                addCucumberStepAnnotations,
                placeGeneratedClassNextToAnnotatedClass,
                dataTableParameterType,
                singleRecordDataTableAsObject,
                captureDeclaredDataTableColumns,
                enableCompositeSteps,
                useQualifiedEnumConstants,
                useStepKeywordInStepMethodName,
                useCucumberAnnotationsForStepMatching,
                supportedFileExtensions,
                keywordLanguages,
                KeywordSynonyms.merge(declaredKeywordSynonyms),
                skipGenerationForTags,
                verbosity,
                emitScenarioHash,
                descriptionAsAnnotation,
                maxStringLiteralBytes,
                skipUnchangedSpecs,
                stripPatterns,
                stripBetweenPatterns,
                alwaysUseBigDecimal,
                enableExecutionReports
        );
    }

    /**
     * Converts an annotation array value to a String array, unwrapping AnnotationValue entries.
     */
    private static String[] toStringArray(List<?> list) {
        return list.stream()
                .map(item -> {
                    if (item instanceof AnnotationValue av) {
                        return (String) av.getValue();
                    }
                    return item.toString();
                })
                .toArray(String[]::new);
    }

    /**
     * Converts the nested {@code @StripBetween} annotation mirrors of an array member to resolved pairs.
     */
    private static StripBetweenPattern[] toStripBetweenPatterns(List<?> list, Elements elements) {
        List<StripBetweenPattern> pairs = new ArrayList<>();
        for (Object item : list) {
            Object element = item instanceof AnnotationValue av ? av.getValue() : item;
            if (element instanceof AnnotationMirror mirror) {
                pairs.add(new StripBetweenPattern(
                        readAnnotationMember(mirror, "start", elements),
                        readAnnotationMember(mirror, "end", elements)));
            }
        }
        return pairs.toArray(new StripBetweenPattern[0]);
    }

    /**
     * Converts real {@code @StripBetween} annotation instances to resolved pairs. Used by the fallback
     * path, where annotations are read directly rather than through mirrors.
     */
    private static StripBetweenPattern[] toStripBetweenPatterns(StripBetween[] betweenAnnotations) {
        if (betweenAnnotations == null) {
            return new StripBetweenPattern[0];
        }
        StripBetweenPattern[] pairs = new StripBetweenPattern[betweenAnnotations.length];
        for (int i = 0; i < betweenAnnotations.length; i++) {
            pairs[i] = new StripBetweenPattern(betweenAnnotations[i].start(), betweenAnnotations[i].end());
        }
        return pairs;
    }

    /**
     * Converts the nested {@code @KeywordSynonym} annotation mirrors of an array member to entries.
     */
    private static List<KeywordSynonyms.Entry> toKeywordSynonymEntries(List<?> list, Elements elements) {
        List<KeywordSynonyms.Entry> entries = new ArrayList<>();
        for (Object item : list) {
            Object element = item instanceof AnnotationValue av ? av.getValue() : item;
            if (element instanceof AnnotationMirror mirror) {
                Object keyword = readAnnotationValue(mirror, "keyword", elements);
                Object synonyms = readAnnotationValue(mirror, "synonyms", elements);
                Object replace = readAnnotationValue(mirror, "replace", elements);
                if (keyword instanceof VariableElement keywordConstant && synonyms instanceof List<?> synonymList) {
                    entries.add(new KeywordSynonyms.Entry(
                            GherkinKeyword.valueOf(keywordConstant.getSimpleName().toString()),
                            List.of(toStringArray(synonymList)),
                            Boolean.TRUE.equals(replace)));
                }
            }
        }
        return entries;
    }

    /**
     * Converts real {@code @KeywordSynonym} annotation instances to entries. Used by the fallback path, where
     * annotations are read directly rather than through mirrors.
     */
    private static List<KeywordSynonyms.Entry> toKeywordSynonymEntries(KeywordSynonym[] synonymAnnotations) {
        if (synonymAnnotations == null) {
            return List.of();
        }
        List<KeywordSynonyms.Entry> entries = new ArrayList<>();
        for (KeywordSynonym synonym : synonymAnnotations) {
            entries.add(new KeywordSynonyms.Entry(synonym.keyword(), List.of(synonym.synonyms()), synonym.replace()));
        }
        return entries;
    }

    /**
     * Reads a single member off a nested annotation mirror, its default included.
     */
    private static Object readAnnotationValue(AnnotationMirror mirror, String memberName, Elements elements) {
        for (Map.Entry<? extends ExecutableElement, ? extends AnnotationValue> entry
                : elements.getElementValuesWithDefaults(mirror).entrySet()) {
            if (entry.getKey().getSimpleName().contentEquals(memberName)) {
                return entry.getValue().getValue();
            }
        }
        return null;
    }

    /**
     * Reads a single String member off a nested annotation mirror.
     */
    private static String readAnnotationMember(AnnotationMirror mirror, String memberName, Elements elements) {
        for (Map.Entry<? extends ExecutableElement, ? extends AnnotationValue> entry
                : elements.getElementValuesWithDefaults(mirror).entrySet()) {
            if (entry.getKey().getSimpleName().contentEquals(memberName)) {
                Object memberValue = entry.getValue().getValue();
                return memberValue == null ? "" : memberValue.toString();
            }
        }
        return "";
    }

    /**
     * Creates GeneratorOptions from a Gherkin2JUnitOptions annotation instance.
     * Used as a fallback when AnnotationMirrors are not available. Reads the deprecated options too, as they still
     * work until they are removed.
     */
    @SuppressWarnings("removal")
    private static GeneratorOptions createFromAnnotation(Gherkin2JUnitOptions options) {
        return new GeneratorOptions(
                options.shouldBeAbstract(),
                options.classSuffixIfConcrete(),
                options.classSuffixIfAbstract(),
                options.emptyScenarioBehavior().name(),
                options.emptyRuleBehavior().name(),
                options.unimplementedStepBehavior().name(),
                options.tagForEmptyScenarios(),
                options.tagForEmptyRules(),
                options.emptySpecBehavior().name(),
                options.tagForEmptySpecs(),
                options.addCucumberStepAnnotations(),
                false, // placeGeneratedClassNextToAnnotatedClass - option removed
                options.dataTableParameterType().name(),
                options.singleRecordDataTableAsObject(),
                options.captureDeclaredDataTableColumns(),
                options.enableCompositeSteps(),
                options.useQualifiedEnumConstants(),
                options.useStepKeywordInStepMethodName(),
                options.useCucumberAnnotationsForStepMatching(),
                options.supportedFileExtensions(),
                options.keywordLanguages(),
                KeywordSynonyms.merge(List.of(toKeywordSynonymEntries(options.keywordSynonyms()))),
                options.skipGenerationForTags(),
                options.verbosity(),
                options.emitScenarioHash(),
                options.descriptionAsAnnotation(),
                options.maxStringLiteralBytes(),
                options.skipUnchangedSpecs(),
                options.stripPatterns(),
                toStripBetweenPatterns(options.stripBetweenPatterns()),
                options.alwaysUseBigDecimal(),
                options.enableExecutionReports()
        );
    }
}
