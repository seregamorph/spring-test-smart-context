package com.github.seregamorph.testsmartcontext;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.platform.engine.discovery.DiscoverySelectors.selectClass;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ConditionEvaluationResult;
import org.junit.jupiter.api.extension.ExecutionCondition;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.junit.platform.engine.support.descriptor.ClassSource;
import org.junit.platform.launcher.EngineFilter;
import org.junit.platform.launcher.TestPlan;
import org.junit.platform.launcher.core.LauncherDiscoveryRequestBuilder;
import org.junit.platform.launcher.core.LauncherFactory;
import org.junit.platform.launcher.listeners.SummaryGeneratingListener;
import org.junit.platform.launcher.listeners.TestExecutionSummary;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.context.BootstrapWith;
import org.springframework.test.context.MergedContextConfiguration;
import org.springframework.test.context.TestContextManager;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.test.context.support.DefaultTestContextBootstrapper;

/**
 * A class with a MergedContextConfiguration that cannot be built during discovery (e.g. Spring Boot
 * {@code @ServiceConnection} with Testcontainers requires Docker) must not fail the discovery of the whole suite.
 */
class SmartDirtiesInvalidConfigurationTest {

    private static final List<ConfigurableApplicationContext> contexts = new ArrayList<>();

    private Map<String, Map<Class<?>, SmartDirtiesTestsSupport.ClassGroupState>> prevEngineClassOrderStateMap;

    @BeforeEach
    public void reset() {
        prevEngineClassOrderStateMap = SmartDirtiesTestsSupport.setEngineClassOrderStateMap(null);
        contexts.clear();
    }

    @AfterEach
    public void restore() {
        new TestContextManager(ActiveA.class).getTestContext().markApplicationContextDirty(null);
        SmartDirtiesTestsSupport.setEngineClassOrderStateMap(prevEngineClassOrderStateMap);
    }

    @Test
    public void disabledClassWithInvalidConfigurationIsSkipped() {
        TestExecutionSummary summary = run(ActiveA.class, ActiveB.class, InvalidDisabledAtExecution.class,
            WithNested.class);

        assertEquals(0, summary.getTotalFailureCount(), summary.getFailures().toString());
        assertEquals(4, summary.getTestsSucceededCount());
        assertEquals(1, summary.getContainersSkippedCount());
        assertSharedContextClosed();
    }

    @Test
    public void enabledClassWithInvalidConfigurationFailsAlone() {
        TestExecutionSummary summary = run(ActiveA.class, ActiveB.class, InvalidEnabled.class, WithNested.class);

        assertEquals(4, summary.getTestsSucceededCount());
        assertEquals(1, summary.getTotalFailureCount());
        TestExecutionSummary.Failure failure = summary.getFailures().get(0);
        assertEquals(ClassSource.from(InvalidEnabled.class), failure.getTestIdentifier().getSource().get());
        assertSharedContextClosed();
    }

    private static void assertSharedContextClosed() {
        assertEquals(2, contexts.size());
        assertEquals(1, contexts.stream().distinct().count());
        assertFalse(contexts.get(0).isActive());
    }

    private static TestExecutionSummary run(Class<?>... classes) {
        LauncherDiscoveryRequestBuilder request = LauncherDiscoveryRequestBuilder.request()
            .filters(EngineFilter.includeEngines("junit-jupiter"));
        for (Class<?> clazz : classes) {
            request.selectors(selectClass(clazz));
        }
        SummaryGeneratingListener listener = new SummaryGeneratingListener();
        LauncherFactory.create().execute(request.build(), listener);
        return listener.getSummary();
    }

    public static class InvalidConfigurationBootstrapper extends DefaultTestContextBootstrapper {
        @Override
        protected MergedContextConfiguration processMergedContextConfiguration(MergedContextConfiguration config) {
            throw new IllegalStateException("Could not find a valid Docker environment");
        }
    }

    /**
     * Like {@code @Testcontainers(disabledWithoutDocker = true)}, evaluated only at execution.
     */
    public static class DisabledAtExecutionCondition implements ExecutionCondition {
        @Override
        public ConditionEvaluationResult evaluateExecutionCondition(ExtensionContext context) {
            return ConditionEvaluationResult.disabled("Docker is not available");
        }
    }

    @Configuration
    static class Config {
    }

    @SpringJUnitConfig(Config.class)
    static class ActiveA {
        @Autowired
        ConfigurableApplicationContext context;

        @Test
        void test() {
            assertTrue(context.isActive());
            contexts.add(context);
        }
    }

    static class ActiveB extends ActiveA {
    }

    @SpringJUnitConfig(Config.class)
    @BootstrapWith(InvalidConfigurationBootstrapper.class)
    @ExtendWith(DisabledAtExecutionCondition.class)
    static class InvalidDisabledAtExecution {
        @Test
        void test() {
        }
    }

    @SpringJUnitConfig(Config.class)
    @BootstrapWith(InvalidConfigurationBootstrapper.class)
    static class InvalidEnabled {
        @Test
        void test() {
        }
    }

    static class WithNested {
        @Test
        void outer() {
        }

        @Nested
        class Inner {
            @Test
            void inner() {
            }
        }
    }
}
