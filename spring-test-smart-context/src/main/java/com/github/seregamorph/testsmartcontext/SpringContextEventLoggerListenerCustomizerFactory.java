package com.github.seregamorph.testsmartcontext;

import java.util.Iterator;
import java.util.List;
import java.util.ServiceLoader;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.lang.NonNull;
import org.springframework.test.context.BootstrapUtilsHelper;
import org.springframework.test.context.ContextConfigurationAttributes;
import org.springframework.test.context.ContextCustomizer;
import org.springframework.test.context.ContextCustomizerFactory;
import org.springframework.test.context.MergedContextConfiguration;

/**
 * @author Sergey Chernov
 */
public class SpringContextEventLoggerListenerCustomizerFactory implements ContextCustomizerFactory {

    @Override
    public ContextCustomizer createContextCustomizer(
        @NonNull Class<?> testClass,
        @NonNull List<ContextConfigurationAttributes> configAttributes
    ) {
        return new ContextCustomizerImpl();
    }

    private static class ContextCustomizerImpl implements ContextCustomizer {

        @Override
        public void customizeContext(ConfigurableApplicationContext context, MergedContextConfiguration mergedConfig) {
            context.addApplicationListener(createListener(mergedConfig.getTestClass()));
        }

        @Override
        public boolean equals(Object obj) {
            // we need either static singleton ContextCustomizerImpl or equals like this to produce
            // equal org.springframework.test.context.MergedContextConfiguration
            return getClass() == obj.getClass();
        }

        @Override
        public int hashCode() {
            return 0;
        }
    }

    // With @TestInstance(PER_CLASS) the context is loaded before beforeTestClass, so the current test class is either
    // not defined yet or refers to the enclosing class
    private static SpringContextEventLoggerListener createListener(Class<?> testClass) {
        // without SmartDirtiesContextTestExecutionListener keep the class undefined to log the warning
        if (testClass.equals(CurrentTestContext.getCurrentTestClass())
            || !isSmartDirtiesListenerRegistered(testClass)) {
            return getSpringContextEventLoggerListener();
        }
        CurrentTestContext.pushCurrentTestClass(testClass);
        try {
            return getSpringContextEventLoggerListener();
        } finally {
            CurrentTestContext.popCurrentTestClass();
        }
    }

    private static boolean isSmartDirtiesListenerRegistered(Class<?> testClass) {
        return BootstrapUtilsHelper.resolveTestContextBootstrapper(testClass).getTestExecutionListeners().stream()
            .anyMatch(listener -> listener instanceof SmartDirtiesContextTestExecutionListener);
    }

    private static SpringContextEventLoggerListener getSpringContextEventLoggerListener() {
        // overridden logic in demo-test-kit
        ServiceLoader<SpringContextEventLoggerListener> loader = ServiceLoader.load(SpringContextEventLoggerListener.class,
            SpringContextEventLoggerListenerCustomizerFactory.class.getClassLoader());

        Iterator<SpringContextEventLoggerListener> iterator = loader.iterator();
        if (iterator.hasNext()) {
            return iterator.next();
        } else {
            return new SpringContextEventLoggerListener();
        }
    }
}
