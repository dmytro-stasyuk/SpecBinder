package dev.specbinder.processor.gherkin;

import com.squareup.javapoet.AnnotationSpec;
import com.squareup.javapoet.MethodSpec;
import com.squareup.javapoet.ParameterSpec;
import com.squareup.javapoet.TypeSpec;
import dev.specbinder.processor.config.GeneratorOptions;
import dev.specbinder.processor.gherkin.utils.DataTableCollector;
import dev.specbinder.processor.gherkin.utils.EnumImportCollector;
import dev.specbinder.processor.support.BaseTypeSupport;
import dev.specbinder.processor.support.LoggingSupport;
import dev.specbinder.processor.support.OptionsSupport;
import dev.specbinder.processor.utils.DescriptionEmitter;
import dev.specbinder.processor.utils.ElementMethodUtils;
import dev.specbinder.processor.utils.JavaDocUtils;
import dev.specbinder.processor.utils.StepKeywordUtils.ResolvedStepKeyword;
import io.cucumber.messages.types.Background;
import io.cucumber.messages.types.Step;
import org.apache.commons.lang3.StringUtils;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;

import javax.annotation.processing.ProcessingEnvironment;
import javax.lang.model.element.Modifier;
import javax.lang.model.element.TypeElement;
import java.util.*;

class BackgroundProcessor implements LoggingSupport, OptionsSupport, BaseTypeSupport {

    private final ProcessingEnvironment processingEnv;
    private final GeneratorOptions options;
    private final TypeElement baseType;
    private final Set<String> baseClassMethodNames;
    private final DataTableCollector dataTableCollector;
    private final EnumImportCollector enumImportCollector;
    private final Map<String, List<Class<?>>> preComputedStepTypes;

    BackgroundProcessor(ProcessingEnvironment processingEnv, GeneratorOptions options, TypeElement baseType,
                        DataTableCollector dataTableCollector, EnumImportCollector enumImportCollector,
                        Map<String, List<Class<?>>> preComputedStepTypes) {
        this.processingEnv = processingEnv;
        this.options = options;
        this.baseType = baseType;
        this.dataTableCollector = dataTableCollector;
        this.enumImportCollector = enumImportCollector;
        this.preComputedStepTypes = preComputedStepTypes;

        baseClassMethodNames = ElementMethodUtils.getAllInheritedMethodNames(processingEnv, baseType);
    }

    public ProcessingEnvironment getProcessingEnv() {
        return processingEnv;
    }

    public GeneratorOptions getOptions() {
        return options;
    }

    public TypeElement getBaseType() {
        return baseType;
    }


    MethodSpec.Builder processFeatureBackground(Background background, TypeSpec.Builder classBuilder) {

        return processBackground(background, classBuilder, "background");
    }

    MethodSpec.Builder processRuleBackground(Background background, TypeSpec.Builder classBuilder) {

        return processBackground(background, classBuilder, "ruleBackground");
    }

    private MethodSpec.Builder processBackground(
            Background background,
            TypeSpec.Builder classBuilder,
            String backgroundMethodName) {

        List<MethodSpec> allMethodSpecs = classBuilder.methodSpecs;

        List<Step> backgroundSteps = background.getSteps();
        List<MethodSpec> backgroundStepsMethodSpecs = new ArrayList<>(backgroundSteps.size());
        List<ResolvedStepKeyword> resolvedStepKeywords = new ArrayList<>(backgroundSteps.size());

        MethodSpec.Builder backgroundMethodBuilder = MethodSpec
                .methodBuilder(backgroundMethodName)
                .addModifiers(Modifier.PUBLIC);

        addJUnitAnnotations(backgroundMethodBuilder, background);

        DescriptionEmitter.emit(backgroundMethodBuilder, background.getDescription(), options);

        List<ParameterSpec> allResolvedExtras = new ArrayList<>();

        // Composite steps are detected in Backgrounds like in Scenarios
        List<Object> stepGroups = options.isEnableCompositeSteps()
                ? ScenarioProcessor.detectCompositeStepGroups(backgroundSteps)
                : new ArrayList<>(backgroundSteps);

        for (Object stepGroup : stepGroups) {

            if (stepGroup instanceof CompositeStepGroup compositeGroup) {
                new CompositeStepProcessor(processingEnv, options, dataTableCollector, enumImportCollector, baseType,
                        preComputedStepTypes)
                        .processCompositeStep(compositeGroup, backgroundMethodBuilder, backgroundStepsMethodSpecs,
                                resolvedStepKeywords, classBuilder, allMethodSpecs, baseClassMethodNames,
                                null, null, null, null);
                continue;
            }
            Step scenarioStep = (Step) stepGroup;

            StepProcessor stepProcessor = new StepProcessor(processingEnv, options, dataTableCollector, enumImportCollector,
                    baseType, preComputedStepTypes);
            MethodSpec stepMethodSpec = stepProcessor.processStep(scenarioStep, backgroundMethodBuilder, backgroundStepsMethodSpecs, resolvedStepKeywords);
            backgroundStepsMethodSpecs.add(stepMethodSpec);
            allResolvedExtras.addAll(stepProcessor.getResolvedExtras());

            // A composite step method of the same name doesn't count: a use of the step without sub-steps gets a
            // regular step method as an overload of it
            String stepMethodName = stepMethodSpec.name;
            MethodSpec existingMethodSpec =
                    allMethodSpecs.stream().filter(methodSpec -> methodSpec.name.equals(stepMethodName)
                                    && !CompositeStepProcessor.isCompositeStepMethod(methodSpec))
                            .findFirst()
                            .orElse(null);

            if (existingMethodSpec == null) {
                // Check if base class has a compatible method (not just by name, but by signature)
                boolean baseClassHasCompatibleMethod = stepProcessor.hasCompatibleBaseMethod(scenarioStep, null);
                if (baseClassHasCompatibleMethod) {
                    logDebug("Skipping generation of method '" + stepMethodName + "', as base class already contains it");
                } else {
                    classBuilder.addMethod(stepMethodSpec);
                }
            }
        }

        // Aggregate JUnit-resolved parameters across all background steps, deduped by name,
        // and add them to the @BeforeEach method's parameter list. JavaPoet preserves
        // any @TempDir annotation carried by the ParameterSpec.
        Set<String> existingParamNames = new HashSet<>();
        for (ParameterSpec p : backgroundMethodBuilder.parameters) {
            existingParamNames.add(p.name);
        }
        for (ParameterSpec extra : allResolvedExtras) {
            if (existingParamNames.add(extra.name)) {
                backgroundMethodBuilder.addParameter(extra);
            }
        }

        return backgroundMethodBuilder;
    }

    private void addJUnitAnnotations(MethodSpec.Builder scenarioMethodBuilder, Background background) {

        String backgroundName = background.getName();
        String displayNameValue;
        if (StringUtils.isBlank(backgroundName)) {
            if (options.isAddSourceLineNumbers()) {
                displayNameValue = background.getKeyword() + " [" + background.getLocation().getLine() + "]:";
            } else {
                displayNameValue = background.getKeyword() + ":";
            }
        } else {
            backgroundName = backgroundName.replaceAll("\"", "\\\\\"");
            if (options.isAddSourceLineNumbers()) {
                displayNameValue = background.getKeyword() + " [" + background.getLocation().getLine() + "]: "
                        + backgroundName;
            } else {
                displayNameValue = background.getKeyword() + ": " + backgroundName;
            }
        }
        AnnotationSpec displayNameAnnotation = AnnotationSpec
                .builder(DisplayName.class)
                .addMember("value", "\"" + JavaDocUtils.escapeForJavaPoet(displayNameValue) + "\"")
                .build();

        AnnotationSpec testAnnotation = AnnotationSpec
                .builder(BeforeEach.class)
                .build();
        scenarioMethodBuilder
                .addAnnotation(testAnnotation)
                .addAnnotation(displayNameAnnotation);
    }

}
