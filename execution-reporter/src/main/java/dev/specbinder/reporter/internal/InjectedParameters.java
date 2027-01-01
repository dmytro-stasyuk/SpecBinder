package dev.specbinder.reporter.internal;

import dev.specbinder.annotations.JUnitResolved;
import org.junit.jupiter.api.TestInfo;
import org.junit.jupiter.api.TestReporter;
import org.junit.jupiter.api.io.TempDir;

import java.lang.annotation.Annotation;
import java.lang.reflect.Method;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Which parameters of a step method take a value JUnit injects rather than one the spec gives: the values SpecBinder
 * passes on from the generated test method, so a step's recorded arguments can leave them out. They are, as the
 * annotation processor recognises them, JUnit's {@link TestInfo} and {@link TestReporter}, a {@link TempDir} folder,
 * and a value marked {@link JUnitResolved}, on the parameter or on its type.
 * <p>
 * The annotations may sit on any declaration of the method, not only the one called: in abstract mode the marker
 * declares {@code @TempDir Path folder} and the test class overrides the method without it. So every declaration up
 * the class hierarchy, and through interfaces, is looked at.
 */
public final class InjectedParameters {

    private static final Map<Method, boolean[]> BY_METHOD = new ConcurrentHashMap<>();

    private InjectedParameters() {
    }

    /**
     * For each parameter of {@code method}, whether JUnit injects its value.
     */
    public static boolean[] of(Method method) {
        return BY_METHOD.computeIfAbsent(method, InjectedParameters::find);
    }

    private static boolean[] find(Method method) {
        Class<?>[] types = method.getParameterTypes();
        boolean[] injected = new boolean[types.length];
        for (int i = 0; i < types.length; i++) {
            injected[i] = types[i] == TestInfo.class
                    || types[i] == TestReporter.class
                    || types[i].isAnnotationPresent(JUnitResolved.class);
        }
        markAnnotated(method.getDeclaringClass(), method.getName(), types, injected, new HashSet<>());
        return injected;
    }

    /**
     * Marks each parameter that {@code type}'s declaration of the method, or any declaration it overrides or
     * implements, annotates with {@link TempDir} or {@link JUnitResolved}.
     */
    private static void markAnnotated(Class<?> type, String name, Class<?>[] parameterTypes, boolean[] injected,
                                      Set<Class<?>> seen) {
        if (type == null || !seen.add(type)) {
            return;
        }
        try {
            Annotation[][] annotations = type.getDeclaredMethod(name, parameterTypes).getParameterAnnotations();
            for (int i = 0; i < injected.length && i < annotations.length; i++) {
                for (Annotation annotation : annotations[i]) {
                    if (annotation instanceof TempDir || annotation instanceof JUnitResolved) {
                        injected[i] = true;
                    }
                }
            }
        } catch (NoSuchMethodException e) {
            // this type doesn't declare the method itself; the types above it may
        }
        markAnnotated(type.getSuperclass(), name, parameterTypes, injected, seen);
        for (Class<?> implemented : type.getInterfaces()) {
            markAnnotated(implemented, name, parameterTypes, injected, seen);
        }
    }
}
