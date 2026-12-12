package dev.specbinder.processor.utils;

import com.palantir.javapoet.MethodSpec;
import com.palantir.javapoet.ParameterSpec;
import com.palantir.javapoet.TypeSpec;

import java.util.List;

/**
 * Reads what has been added to JavaPoet builders so far. The builders don't expose their contents, so these build a
 * copy to read them from; the copy doesn't see what is added to the builder afterwards.
 */
public class JavaPoetUtils {

    private JavaPoetUtils() {
        /**
         * utility class
         */
    }

    /**
     * Returns the methods added to a class so far.
     *
     * @param classBuilder the class being generated
     * @return the methods it holds at the time of the call
     */
    public static List<MethodSpec> methodsOf(TypeSpec.Builder classBuilder) {
        return classBuilder.build().methodSpecs();
    }

    /**
     * Returns the parameters added to a method so far.
     *
     * @param methodBuilder the method being generated
     * @return the parameters it has at the time of the call
     */
    public static List<ParameterSpec> parametersOf(MethodSpec.Builder methodBuilder) {
        return methodBuilder.build().parameters();
    }
}
