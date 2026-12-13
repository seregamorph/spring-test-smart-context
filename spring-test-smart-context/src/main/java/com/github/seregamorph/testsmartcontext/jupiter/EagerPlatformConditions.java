package com.github.seregamorph.testsmartcontext.jupiter;

import java.lang.annotation.Annotation;
import java.lang.reflect.Proxy;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.condition.DisabledForJreRange;
import org.junit.jupiter.api.condition.DisabledOnJre;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.EnabledForJreRange;
import org.junit.jupiter.api.condition.EnabledOnJre;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.extension.ExecutionCondition;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.junit.platform.commons.support.AnnotationSupport;
import org.junit.platform.commons.support.ReflectionSupport;

/**
 * Leave native-image and architecture checks to execution. The native marker can change, and initializing
 * Jupiter's OS condition here would also capture os.arch for subsequent tests.
 */
final class EagerPlatformConditions {

    private static final List<Class<? extends Annotation>> CONDITIONS = Arrays.asList(
        DisabledOnOs.class, EnabledOnOs.class,
        DisabledOnJre.class, EnabledOnJre.class,
        DisabledForJreRange.class, EnabledForJreRange.class);

    private static final ClassValue<Boolean> hasCondition = new ClassValue<Boolean>() {
        @Override
        protected Boolean computeValue(Class<?> type) {
            if (type == Disabled.class || CONDITIONS.contains(type)
                || AnnotationSupport.isAnnotated(type, Disabled.class)) {
                return true;
            }
            for (Class<? extends Annotation> condition : CONDITIONS) {
                if (AnnotationSupport.isAnnotated(type, condition)) {
                    return true;
                }
            }
            return false;
        }
    };

    private static boolean mayHaveCondition(Class<?> testClass) {
        // Jupiter also searches implemented interfaces for conditions that getAnnotations() misses.
        if (testClass.getInterfaces().length != 0) {
            return true;
        }
        for (Annotation annotation : testClass.getAnnotations()) {
            if (hasCondition.get(annotation.annotationType())) {
                return true;
            }
        }
        return false;
    }

    static boolean isDisabled(Class<?> testClass) {
        if (testClass.isAnnotationPresent(Disabled.class)) {
            return true;
        }
        if (!mayHaveCondition(testClass)) {
            return false;
        }
        if (AnnotationSupport.isAnnotated(testClass, Disabled.class)) {
            return true;
        }
        for (Class<? extends Annotation> type : CONDITIONS) {
            Optional<? extends Annotation> condition = AnnotationSupport.findAnnotation(testClass, type);
            if (condition.isPresent() && isDisabled(testClass, condition.get())) {
                return true;
            }
        }
        return false;
    }

    private static boolean isDisabled(Class<?> testClass, Annotation condition) {
        try {
            if (condition instanceof DisabledOnOs) {
                DisabledOnOs os = (DisabledOnOs) condition;
                return os.architectures().length == 0 && Arrays.stream(os.value()).anyMatch(OS::isCurrentOs);
            }
            if (condition instanceof EnabledOnOs) {
                EnabledOnOs os = (EnabledOnOs) condition;
                return os.architectures().length == 0 && os.value().length > 0
                    && Arrays.stream(os.value()).noneMatch(OS::isCurrentOs);
            }
            // Reuse the installed Jupiter version's rules, including numeric JRE versions.
            ExtendWith extensions = condition.annotationType().getAnnotation(ExtendWith.class);
            if (extensions == null || extensions.value().length != 1) {
                return false;
            }
            Class<? extends ExecutionCondition> conditionType = extensions.value()[0]
                .asSubclass(ExecutionCondition.class);
            // Jupiter has not created the class extension context during ordering. The proxy supplies
            // getElement() for JRE conditions and defers evaluation if they need more context.
            ExtensionContext context = (ExtensionContext) Proxy.newProxyInstance(
                ExtensionContext.class.getClassLoader(), new Class<?>[] {ExtensionContext.class},
                (proxy, method, arguments) -> {
                    if (method.getName().equals("getElement")) {
                        return Optional.of(testClass);
                    }
                    throw new UnsupportedOperationException("Not available during discovery: " + method.getName());
                });
            return ReflectionSupport.newInstance(conditionType).evaluateExecutionCondition(context).isDisabled();
        } catch (RuntimeException | LinkageError e) {
            // A changed/inaccessible implementation or invalid annotation must keep the normal execution path.
            // Jupiter will still evaluate the condition and report configuration errors at execution time.
            return false;
        }
    }

    private EagerPlatformConditions() {
    }
}
