package com.github.seregamorph.testsmartcontext.jupiter;

import java.lang.reflect.Proxy;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.extension.ExecutionCondition;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.Extension;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.junit.platform.commons.support.AnnotationSupport;
import org.junit.platform.commons.support.ReflectionSupport;

/**
 * Evaluates a subset of Jupiter execution conditions during class ordering. Conditions are discovered the same way
 * Jupiter registers declarative extensions: via {@link ExtendWith} meta-annotations (e.g. {@code @DisabledOnOs} is
 * declared as {@code @ExtendWith(DisabledOnOsCondition.class)}), so composed annotations, inherited and
 * interface-declared conditions are supported. Evaluation is delegated to the installed Jupiter implementation.
 * <p>
 * Only conditions which depend solely on the annotated element and immutable JVM facts are evaluated. Others
 * (system properties, environment, native image, custom and method-based conditions) are left for execution.
 */
final class EagerPlatformConditions {

    // Matched by name, as these implementations are package-private
    private static final Set<String> EAGER_CONDITIONS = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
        "org.junit.jupiter.api.condition.DisabledOnOsCondition",
        "org.junit.jupiter.api.condition.EnabledOnOsCondition",
        "org.junit.jupiter.api.condition.DisabledOnJreCondition",
        "org.junit.jupiter.api.condition.EnabledOnJreCondition",
        "org.junit.jupiter.api.condition.DisabledForJreRangeCondition",
        "org.junit.jupiter.api.condition.EnabledForJreRangeCondition")));

    static boolean isDisabled(Class<?> testClass) {
        // DisabledCondition is registered by the engine by default, it's not declared via @ExtendWith
        if (AnnotationSupport.isAnnotated(testClass, Disabled.class)) {
            return true;
        }
        for (ExtendWith extendWith : AnnotationSupport.findRepeatableAnnotations(testClass, ExtendWith.class)) {
            for (Class<? extends Extension> extensionType : extendWith.value()) {
                if (EAGER_CONDITIONS.contains(extensionType.getName()) && isDisabled(testClass, extensionType)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean isDisabled(Class<?> testClass, Class<? extends Extension> conditionType) {
        try {
            ExecutionCondition condition = (ExecutionCondition) ReflectionSupport.newInstance(conditionType);
            return condition.evaluateExecutionCondition(elementOnlyContext(testClass)).isDisabled();
        } catch (RuntimeException | LinkageError e) {
            // A changed/inaccessible implementation or invalid annotation must keep the normal execution path.
            // Jupiter will still evaluate the condition and report configuration errors at execution time.
            return false;
        }
    }

    private static ExtensionContext elementOnlyContext(Class<?> testClass) {
        // Jupiter has not created the class extension context during ordering. The proxy supplies getElement(),
        // which is sufficient for the eager conditions, and defers evaluation if they need more context.
        return (ExtensionContext) Proxy.newProxyInstance(
            ExtensionContext.class.getClassLoader(), new Class<?>[] {ExtensionContext.class},
            (proxy, method, arguments) -> {
                if (method.getName().equals("getElement")) {
                    return Optional.of(testClass);
                }
                throw new UnsupportedOperationException("Not available during discovery: " + method.getName());
            });
    }

    private EagerPlatformConditions() {
    }
}
