package com.github.seregamorph.testsmartcontext;

import static com.github.seregamorph.testsmartcontext.SmartDirtiesMissingListenerCheck.POLICY_PROPERTY;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.github.seregamorph.testsmartcontext.SmartDirtiesMissingListenerCheck.Policy;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.platform.engine.discovery.DiscoverySelectors;
import org.junit.platform.launcher.EngineFilter;
import org.junit.platform.launcher.core.LauncherDiscoveryRequestBuilder;
import org.junit.platform.launcher.core.LauncherFactory;
import org.junit.platform.launcher.listeners.SummaryGeneratingListener;
import org.junit.platform.launcher.listeners.TestExecutionSummary;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.context.NestedTestConfiguration;
import org.springframework.test.context.TestContextManager;
import org.springframework.test.context.TestExecutionListeners;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.test.context.support.DependencyInjectionTestExecutionListener;

class SmartDirtiesMissingListenerCheckTest {

    private static final String WARNING = "SmartDirtiesContextTestExecutionListener is missing in ";

    private static final List<Marker> createdMarkers = new ArrayList<>();

    private Map<String, Map<Class<?>, SmartDirtiesTestsSupport.ClassGroupState>> prevEngineClassOrderStateMap;

    private String log;

    @BeforeEach
    void reset() {
        prevEngineClassOrderStateMap = SmartDirtiesTestsSupport.setEngineClassOrderStateMap(null);
        createdMarkers.clear();
    }

    @AfterEach
    void restore() {
        System.clearProperty(POLICY_PROPERTY);
        SmartDirtiesTestsSupport.setFailureCause(null);
        new TestContextManager(FirstDefaultListenersTest.class).getTestContext().markApplicationContextDirty(null);
        SmartDirtiesTestsSupport.setEngineClassOrderStateMap(prevEngineClassOrderStateMap);
    }

    @Test
    void contextIsClosedWhenAllClassesHaveTheListener() {
        assertSucceeded(2, execute(FirstDefaultListenersTest.class, SecondDefaultListenersTest.class));
        assertNoWarning();
        assertSingleContextClosed(1);
    }

    @Test
    void contextStaysOpenWhenTheFirstClassMissesTheListener() {
        assertSucceeded(2, execute(ReplacedListenersTest.class, SecondDefaultListenersTest.class));
        assertWarning(ReplacedListenersTest.class);
        assertSingleContextClosed(0);
    }

    @Test
    void contextStaysOpenWhenTheLastClassMissesTheListener() {
        assertSucceeded(2, execute(FirstDefaultListenersTest.class, ReplacedListenersTest.class));
        assertWarning(ReplacedListenersTest.class);
        assertSingleContextClosed(0);
    }

    @Test
    void allClassesAreListedInOneWarning() {
        assertSucceeded(3, execute(FirstDefaultListenersTest.class, ReplacedListenersTest.class,
            ReplacedListenersTooTest.class));
        assertWarning(ReplacedListenersTest.class, ReplacedListenersTooTest.class);
    }

    @Test
    void mergedOrExplicitListenerIsNotReported() {
        assertSucceeded(2, execute(ExplicitListenerTest.class, MergedListenersTest.class));
        assertNoWarning();
        assertSingleContextClosed(1);
    }

    @Test
    void inheritedAnnotationsFollowTheRulesOfSpring() {
        assertSucceeded(3, execute(InheritedExplicitListenerTest.class, InheritedMergedListenersTest.class,
            NotInheritedListenersTest.class));
        assertWarning(NotInheritedListenersTest.class);
    }

    @Test
    void unknownPolicyIsReportedAndHandledAsWarn() {
        System.setProperty(POLICY_PROPERTY, "FIAL");
        assertSucceeded(2, execute(FirstDefaultListenersTest.class, ReplacedListenersTest.class));
        assertTrue(log.contains("Unknown value 'FIAL' of " + POLICY_PROPERTY), log);
        assertWarning(ReplacedListenersTest.class);
    }

    @Test
    void unitTestAndDisabledClassesAreNotReported() {
        assertSucceeded(2, execute(DisabledClassTest.class, FirstDefaultListenersTest.class, PlainUnitTest.class));
        assertNoWarning();
    }

    @Test
    void nestedClassWithOwnConfigurationIsReported() {
        assertSucceeded(2, execute(OuterTest.class));
        assertWarning(OuterTest.OwnConfigurationTest.class);
    }

    @Test
    void nestedClassSharingTheContextOfTheEnclosingClassIsNotReported() {
        assertSucceeded(2, execute(OuterSharedContextTest.class));
        assertNoWarning();
        // the enclosing class completes last and closes the context
        assertSingleContextClosed(1);
    }

    @Test
    void failPolicyFailsTheRunBeforeAnyTest() {
        System.setProperty(POLICY_PROPERTY, "FAIL");
        TestExecutionSummary summary = execute(FirstDefaultListenersTest.class, ReplacedListenersTest.class);
        assertAll(
            () -> assertEquals(0, summary.getTestsStartedCount()),
            () -> assertEquals(1, summary.getTotalFailureCount()),
            () -> assertTrue(summary.getFailures().get(0).getException().getMessage()
                .contains(ReplacedListenersTest.class.getName()))
        );
    }

    @Test
    void failPolicyPassesWhenAllClassesHaveTheListener() {
        System.setProperty(POLICY_PROPERTY, "FAIL");
        assertSucceeded(2, execute(FirstDefaultListenersTest.class, SecondDefaultListenersTest.class));
    }

    @Test
    void nullIsRejectedWithAClearMessage() {
        assertAll(
            () -> assertEquals("itClasses must not be null", assertThrows(NullPointerException.class,
                () -> SmartDirtiesMissingListenerCheck.check(null)).getMessage()),
            () -> assertEquals("value must not be null", assertThrows(NullPointerException.class,
                () -> Policy.parse(null)).getMessage())
        );
    }

    @Test
    void policyIsWarnUnlessFailIsRequested() {
        assertAll(
            () -> assertEquals(Policy.WARN, Policy.parse("")),
            () -> assertEquals(Policy.WARN, Policy.parse(" ")),
            () -> assertEquals(Policy.WARN, Policy.parse("unknown")),
            () -> assertEquals(Policy.WARN, Policy.parse("warn")),
            () -> assertEquals(Policy.FAIL, Policy.parse(" fail "))
        );
    }

    private void assertWarning(Class<?>... testClasses) {
        assertTrue(log.contains(WARNING + testClasses.length + " integration test class(es)"), log);
        for (Class<?> testClass : testClasses) {
            String line = "(?m)^" + Pattern.quote(testClass.getName()) + "$";
            assertEquals(2, log.split(line, -1).length, "Must be listed exactly once: " + testClass + " in " + log);
        }
    }

    private void assertNoWarning() {
        assertFalse(log.contains(WARNING), log);
    }

    private static void assertSingleContextClosed(int expectedCloseCount) {
        assertEquals(1, createdMarkers.size(), "The classes must share a single context");
        assertEquals(expectedCloseCount, createdMarkers.get(0).closeCount, "Closed before Launcher returns");
    }

    private static void assertSucceeded(long expectedCount, TestExecutionSummary summary) {
        assertAll(
            () -> assertEquals(0, summary.getTotalFailureCount(), summary.getFailures().toString()),
            () -> assertEquals(expectedCount, summary.getTestsSucceededCount())
        );
    }

    private TestExecutionSummary execute(Class<?>... testClasses) {
        LauncherDiscoveryRequestBuilder request = LauncherDiscoveryRequestBuilder.request()
            .filters(EngineFilter.includeEngines("junit-jupiter"));
        for (Class<?> testClass : testClasses) {
            request.selectors(DiscoverySelectors.selectClass(testClass));
        }
        SummaryGeneratingListener summary = new SummaryGeneratingListener();
        // slf4j-simple logs to System.err
        PrintStream prevErr = System.err;
        ByteArrayOutputStream err = new ByteArrayOutputStream();
        System.setErr(new PrintStream(err, true));
        try {
            LauncherFactory.create().execute(request.build(), summary);
        } finally {
            System.setErr(prevErr);
            log = err.toString().replace("\r\n", "\n");
        }
        return summary.getSummary();
    }

    @Configuration
    static class Config {

        @Bean
        Marker marker() {
            Marker marker = new Marker();
            createdMarkers.add(marker);
            return marker;
        }
    }

    @Configuration
    static class NestedConfig {
    }

    static class Marker implements DisposableBean {

        private int closeCount;

        @Override
        public void destroy() {
            closeCount++;
        }
    }

    @SpringJUnitConfig(Config.class)
    abstract static class Shared {

        @Test
        void contextIsUsable(ApplicationContext context) {
            assertEquals(0, context.getBean(Marker.class).closeCount);
        }
    }

    @Disabled
    @TestExecutionListeners(DependencyInjectionTestExecutionListener.class)
    static class DisabledClassTest extends Shared {
    }

    @TestExecutionListeners({
        DependencyInjectionTestExecutionListener.class,
        SmartDirtiesContextTestExecutionListener.class
    })
    static class ExplicitListenerTest extends Shared {
    }

    static class FirstDefaultListenersTest extends Shared {
    }

    // adds to the listeners of the base class
    @TestExecutionListeners(DependencyInjectionTestExecutionListener.class)
    static class InheritedExplicitListenerTest extends ExplicitListenerTest {
    }

    @TestExecutionListeners(DependencyInjectionTestExecutionListener.class)
    static class InheritedMergedListenersTest extends MergedListenersTest {
    }

    @TestExecutionListeners(listeners = DependencyInjectionTestExecutionListener.class,
        mergeMode = TestExecutionListeners.MergeMode.MERGE_WITH_DEFAULTS)
    static class MergedListenersTest extends Shared {
    }

    @TestExecutionListeners(listeners = DependencyInjectionTestExecutionListener.class, inheritListeners = false)
    static class NotInheritedListenersTest extends ExplicitListenerTest {
    }

    static class OuterTest extends Shared {

        @Nested
        @NestedTestConfiguration(NestedTestConfiguration.EnclosingConfiguration.OVERRIDE)
        @SpringJUnitConfig(NestedConfig.class)
        @TestExecutionListeners(DependencyInjectionTestExecutionListener.class)
        class OwnConfigurationTest {

            @Test
            void hasItsOwnContext(ApplicationContext context) {
                assertEquals(0, context.getBeansOfType(Marker.class).size());
            }
        }
    }

    static class OuterSharedContextTest extends Shared {

        @Nested
        @TestExecutionListeners(DependencyInjectionTestExecutionListener.class)
        class SharedConfigurationTest {

            @Test
            void sharesTheContext(ApplicationContext context) {
                assertEquals(1, context.getBeansOfType(Marker.class).size());
            }
        }
    }

    static class PlainUnitTest {

        @Test
        void unitTest() {
            assertEquals(0, createdMarkers.size(), "Unit tests run before any context is created");
        }
    }

    @TestExecutionListeners(DependencyInjectionTestExecutionListener.class)
    static class ReplacedListenersTest extends Shared {
    }

    @TestExecutionListeners(DependencyInjectionTestExecutionListener.class)
    static class ReplacedListenersTooTest extends Shared {
    }

    static class SecondDefaultListenersTest extends Shared {
    }
}
