package com.github.seregamorph.testsmartcontext;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.platform.engine.discovery.DiscoverySelectors.selectClass;

import java.util.Arrays;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.platform.launcher.core.LauncherDiscoveryRequestBuilder;
import org.junit.platform.launcher.core.LauncherFactory;
import org.junit.platform.launcher.listeners.SummaryGeneratingListener;
import org.springframework.context.ApplicationContext;
import org.springframework.context.SmartLifecycle;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.support.GenericApplicationContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.ContextHierarchy;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;

class CurrentTestClassInLogsTest {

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

    /**
     * Spring builds the configuration for the class that declares {@link ContextHierarchy}, not for the running test.
     */
    @Test
    public void shouldNameTheTestClassWhenItsBaseClassDeclaresTheHierarchy() {
        run(HierarchyTest.class);

        String name = HierarchyTest.class.getName();
        assertEquals(Arrays.asList("Creating " + name, "Created " + name), RecordingContextEventLoggerListener.events);
    }

    /**
     * Lifecycle beans start before the context publishes its own refreshed event, so the child is first.
     */
    @Test
    public void shouldNameTheTestClassWhenALifecycleBeanStartsAChildContext() {
        run(ChildContextTest.class);

        String name = ChildContextTest.class.getName();
        assertEquals(Arrays.asList("Creating " + name, "Created " + name, "Created " + name),
            RecordingContextEventLoggerListener.events);
    }

    private static void run(Class<?> testClass) {
        SummaryGeneratingListener summary = new SummaryGeneratingListener();
        LauncherFactory.create().execute(
            LauncherDiscoveryRequestBuilder.request().selectors(selectClass(testClass)).build(), summary);
        assertEquals(1, summary.getSummary().getTestsSucceededCount(), summary.getSummary().getFailures().toString());
    }

    @Configuration
    public static class HierarchyConfig {
    }

    @Configuration
    public static class ChildContextConfig {

        @Bean
        public ChildContextStarter childContextStarter(ApplicationContext parent) {
            return new ChildContextStarter(parent);
        }
    }

    /**
     * Does the same as Spring Boot with a separate management.server.port.
     */
    public static class ChildContextStarter implements SmartLifecycle {

        private final ApplicationContext parent;
        private GenericApplicationContext child;

        ChildContextStarter(ApplicationContext parent) {
            this.parent = parent;
        }

        @Override
        public void start() {
            child = new GenericApplicationContext(parent);
            child.refresh();
        }

        @Override
        public void stop() {
            child.close();
            child = null;
        }

        @Override
        public boolean isRunning() {
            return child != null;
        }
    }

    @ExtendWith(SpringExtension.class)
    @ContextHierarchy(@ContextConfiguration(classes = HierarchyConfig.class))
    public abstract static class HierarchyBase {
    }

    public static class HierarchyTest extends HierarchyBase {

        @Test
        public void test() {
        }
    }

    @TestInstance(TestInstance.Lifecycle.PER_CLASS)
    @SpringJUnitConfig(ChildContextConfig.class)
    public static class ChildContextTest {

        @Test
        public void test() {
        }
    }
}
