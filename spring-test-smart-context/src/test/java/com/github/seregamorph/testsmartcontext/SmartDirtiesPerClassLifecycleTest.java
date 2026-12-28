package com.github.seregamorph.testsmartcontext;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.platform.engine.discovery.DiscoverySelectors.selectClass;

import java.util.Arrays;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.platform.launcher.core.LauncherDiscoveryRequestBuilder;
import org.junit.platform.launcher.core.LauncherFactory;
import org.junit.platform.launcher.listeners.SummaryGeneratingListener;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.context.TestContextManager;
import org.springframework.test.context.TestExecutionListeners;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.test.context.support.DependencyInjectionTestExecutionListener;

class SmartDirtiesPerClassLifecycleTest {

    private Map<String, Map<Class<?>, SmartDirtiesTestsSupport.ClassGroupState>> prevEngineClassOrderStateMap;

    @BeforeEach
    public void reset() {
        prevEngineClassOrderStateMap = SmartDirtiesTestsSupport.setEngineClassOrderStateMap(null);
        RecordingContextEventLoggerListener.events.clear();
    }

    @AfterEach
    public void restore() {
        SmartDirtiesTestsSupport.setEngineClassOrderStateMap(prevEngineClassOrderStateMap);
    }

    @Test
    public void shouldResolveTestClassWhenContextIsCreatedBeforeTestClassCallback() {
        run(PerClass.class);

        assertEvents(PerClass.class.getName());
    }

    @Test
    public void shouldResolveNestedTestClassInsteadOfEnclosingOne() {
        run(Outer.class);

        String outer = Outer.class.getName();
        String nested = Outer.PerClassNested.class.getName();
        assertEquals(Arrays.asList("Creating " + outer, "Created " + outer, "Creating " + nested, "Created " + nested),
            RecordingContextEventLoggerListener.events);
        assertNull(CurrentTestContext.getCurrentTestClassName());
    }

    @Test
    public void shouldNotResolveTestClassWithoutSmartDirtiesListener() {
        run(WithoutListener.class);
        new TestContextManager(WithoutListener.class).getTestContext().markApplicationContextDirty(null);

        assertEvents(WithoutListener.class.getName());
    }

    private static void assertEvents(String testClassName) {
        assertEquals(Arrays.asList("Creating " + testClassName, "Created " + testClassName),
            RecordingContextEventLoggerListener.events);
        assertNull(CurrentTestContext.getCurrentTestClassName());
    }

    private static void run(Class<?> testClass) {
        SummaryGeneratingListener summary = new SummaryGeneratingListener();
        LauncherFactory.create().execute(
            LauncherDiscoveryRequestBuilder.request().selectors(selectClass(testClass)).build(), summary);
        assertEquals(0, summary.getSummary().getTotalFailureCount(), summary.getSummary().getFailures().toString());
    }

    @Configuration
    public static class PerClassConfig {
    }

    @Configuration
    public static class OuterConfig {
    }

    @Configuration
    public static class NestedConfig {
    }

    @Configuration
    public static class WithoutListenerConfig {
    }

    @TestInstance(TestInstance.Lifecycle.PER_CLASS)
    @SpringJUnitConfig(PerClassConfig.class)
    public static class PerClass {

        @Test
        public void test() {
        }
    }

    @SpringJUnitConfig(OuterConfig.class)
    public static class Outer {

        @Test
        public void test() {
        }

        @Nested
        @TestInstance(TestInstance.Lifecycle.PER_CLASS)
        @SpringJUnitConfig(NestedConfig.class)
        public class PerClassNested {

            @Test
            public void test() {
            }
        }
    }

    @TestInstance(TestInstance.Lifecycle.PER_CLASS)
    @SpringJUnitConfig(WithoutListenerConfig.class)
    @TestExecutionListeners(DependencyInjectionTestExecutionListener.class)
    public static class WithoutListener {

        @Test
        public void test() {
        }
    }
}
