package com.github.seregamorph.testsmartcontext;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.platform.engine.discovery.DiscoverySelectors.selectClass;
import static org.junit.platform.engine.discovery.DiscoverySelectors.selectMethod;

import com.github.seregamorph.testsmartcontext.jupiter.JupiterIntegrationTestFilter;
import com.github.seregamorph.testsmartcontext.jupiter.SmartDirtiesClassOrderer;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.ClassOrderer;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledForJreRange;
import org.junit.jupiter.api.condition.DisabledIfSystemProperty;
import org.junit.jupiter.api.condition.DisabledInNativeImage;
import org.junit.jupiter.api.condition.DisabledOnJre;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.EnabledForJreRange;
import org.junit.jupiter.api.condition.EnabledInNativeImage;
import org.junit.jupiter.api.condition.EnabledOnJre;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.JRE;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.extension.ConditionEvaluationResult;
import org.junit.jupiter.api.extension.ExecutionCondition;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.junit.platform.engine.support.descriptor.ClassSource;
import org.junit.platform.launcher.EngineFilter;
import org.junit.platform.launcher.Launcher;
import org.junit.platform.launcher.TestExecutionListener;
import org.junit.platform.launcher.TestPlan;
import org.junit.platform.launcher.core.LauncherDiscoveryRequestBuilder;
import org.junit.platform.launcher.core.LauncherFactory;
import org.junit.platform.launcher.listeners.SummaryGeneratingListener;
import org.junit.platform.launcher.listeners.TestExecutionSummary;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.NativeDetector;
import org.springframework.test.context.BootstrapWith;
import org.springframework.test.context.MergedContextConfiguration;
import org.springframework.test.context.TestContextManager;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.test.context.support.DefaultTestContextBootstrapper;

class SmartDirtiesEagerExclusionTest {

    private static final String DEACTIVATE = "junit.jupiter.conditions.deactivate";
    private static final String NATIVE_IMAGE = "org.graalvm.nativeimage.imagecode";
    private static final String DISABLED_PROPERTY = "testsmartcontext.issue34.disabled";
    private static final Set<Class<?>> bootstrapped = new HashSet<>();
    private static final Map<Class<?>, ConfigurableApplicationContext> contexts = new HashMap<>();
    private static int invalidConfigurationAttempts;
    private static boolean conditionConstructed;

    private final Launcher launcher = LauncherFactory.create();
    private Map<String, Map<Class<?>, SmartDirtiesTestsSupport.ClassGroupState>> prevEngineClassOrderStateMap;

    @BeforeEach
    public void reset() {
        prevEngineClassOrderStateMap = SmartDirtiesTestsSupport.setEngineClassOrderStateMap(null);
        bootstrapped.clear();
        contexts.clear();
        invalidConfigurationAttempts = 0;
        conditionConstructed = false;
    }

    @AfterEach
    public void restore() {
        new TestContextManager(ActiveA.class).getTestContext().markApplicationContextDirty(null);
        new TestContextManager(DisabledOwn.class).getTestContext().markApplicationContextDirty(null);
        SmartDirtiesTestsSupport.setEngineClassOrderStateMap(prevEngineClassOrderStateMap);
    }

    @Test
    public void skipsConfigurationButRetainsDisabledTestsAndClosesSharedContext() {
        TestPlan plan = discover(ActiveA.class, ActiveB.class, DisabledClass.class,
            MetaDisabledClass.class, DisabledWithNested.class);

        assertEquals(setOf(ActiveA.class, ActiveB.class), bootstrapped);
        run(plan, 2, 4);
        assertClosedContexts(1);
    }

    @Test
    public void doesNotInheritDisabledFromSuperclassOrInspectDisabledMethods() {
        discover(ChildOfDisabled.class, MethodDisabled.class);
        assertEquals(setOf(ChildOfDisabled.class, MethodDisabled.class), bootstrapped);
    }

    @Test
    public void allDisabledClassesNeedNoSpringConfiguration() {
        run(discover(DisabledClass.class, MetaDisabledClass.class), 0, 2);
        assertTrue(bootstrapped.isEmpty());
    }

    @Test
    public void disabledSingletonNeedsNoConfigurationEvenDuringSkipCleanup() {
        run(discover(DisabledClass.class), 0, 1);
        assertTrue(bootstrapped.isEmpty());
    }

    @Test
    public void activeSingletonKeepsTheExistingNoBootstrapDiscoveryPath() {
        TestPlan plan = discover(ActiveA.class);
        assertTrue(bootstrapped.isEmpty());
        run(plan, 1, 0);
        assertClosedContexts(1);
    }

    @Test
    public void selectiveDeactivationKeepsDisabledClassesExecutable() {
        Class<?>[] fixtures = {ActiveA.class, DisabledClass.class, MetaDisabledClass.class, RangeDisabled.class};
        TestPlan plan = launcher.discover(request(fixtures)
            .configurationParameter(DEACTIVATE, "org.junit.*DisabledCondition").build());
        assertEquals(setOf(fixtures), bootstrapped);
        run(plan, 3, 1);
        assertClosedContexts(1);
    }

    @Test
    public void customOrdererKeepsDisabledClassesInDiscovery() {
        launcher.discover(request(ActiveA.class, DisabledOwn.class)
            .configurationParameter(ClassOrderer.DEFAULT_ORDER_PROPERTY_NAME, CustomOrderer.class.getName()).build());
        assertTrue(bootstrapped.contains(DisabledOwn.class));
    }

    @Test
    public void deactivationAtPlanStartRestoresSharedAndIndependentGroups() {
        String previous = System.clearProperty(DEACTIVATE);
        try {
            // Only the outer method is selected. Regrouping must not wait for the absent nested class.
            TestPlan plan = launcher.discover(request(ActiveA.class, DisabledClass.class, DisabledOwn.class)
                .selectors(selectMethod(DisabledContainer.class, "outer")).build());
            assertEquals(setOf(ActiveA.class), bootstrapped);
            launcher.registerTestExecutionListeners(new TestExecutionListener() {
                @Override
                public void testPlanExecutionStarted(TestPlan testPlan) {
                    System.setProperty(DEACTIVATE, "*");
                }
            });
            run(plan, 4, 0);
            assertClosedContexts(2);
        } finally {
            restoreProperty(DEACTIVATE, previous);
        }
    }

    @Test
    public void partialDeactivationClosesContextsDespiteAnInvalidSkippedConfiguration() {
        String previous = System.clearProperty(DEACTIVATE);
        try {
            TestPlan plan = discover(ActiveA.class, DisabledOwn.class, InvalidSkipped.class);
            System.setProperty(DEACTIVATE, "org.junit.jupiter.engine.extension.DisabledCondition");
            run(plan, 2, 1);
            assertEquals(1, invalidConfigurationAttempts, "Do not retry regrouping for each class");
            assertClosedContexts(2);
        } finally {
            restoreProperty(DEACTIVATE, previous);
        }
    }

    @Test
    public void regroupingPreservesEarlierPerClassCompletionsAndSkips() {
        String previous = System.clearProperty(DEACTIVATE);
        try {
            discover(ActiveA.class, ActiveB.class, DisabledContainer.class, DisabledClass.class,
                MetaDisabledClass.class);
            bootstrapped.clear();
            run(discover(DisabledClass.class), 0, 1);
            run(discover(DisabledContainer.class), 0, 2);
            assertTrue(bootstrapped.isEmpty());
            run(discover(ActiveA.class), 1, 0);
            assertTrue(contexts.get(ActiveA.class).isActive());

            System.setProperty(DEACTIVATE, "*");
            run(discover(MetaDisabledClass.class), 1, 0);
            run(discover(ActiveB.class), 1, 0);
            assertClosedContexts(1);
        } finally {
            restoreProperty(DEACTIVATE, previous);
        }
    }

    @Test
    public void anyExplicitDeactivationConfigurationConservativelyUsesOriginalGrouping() {
        for (String pattern : new String[] {"example.UnrelatedCondition", "", " "}) {
            // don't reuse the sort result of the previous iteration
            SmartDirtiesTestsSupport.setEngineClassOrderStateMap(null);
            bootstrapped.clear();
            launcher.discover(request(ActiveA.class, DisabledClass.class)
                .configurationParameter(DEACTIVATE, pattern).build());
            assertEquals(setOf(ActiveA.class, DisabledClass.class), bootstrapped, pattern);
        }
    }

    @Test
    public void repeatedDiscoveryOfTheSameSuiteReusesTheSortResult() {
        // Maven Surefire/Failsafe 3.6+ discovers the suite to scan the test classes, then again to execute them
        discover(ActiveA.class, ActiveB.class, DisabledClass.class);
        assertEquals(setOf(ActiveA.class, ActiveB.class), bootstrapped);
        bootstrapped.clear();

        TestPlan plan = discover(ActiveA.class, ActiveB.class, DisabledClass.class);
        assertTrue(bootstrapped.isEmpty());
        run(plan, 2, 1);
        assertClosedContexts(1);
    }

    @Test
    public void discoveryOfAnotherSuiteSortsAgain() {
        discover(ActiveA.class, ActiveB.class);
        bootstrapped.clear();

        discover(ActiveA.class, ActiveB.class, DisabledOwn.class);
        assertEquals(setOf(ActiveA.class, ActiveB.class), bootstrapped);
        bootstrapped.clear();

        // excluded classes are a part of the discovery key
        TestPlan plan = launcher.discover(request(ActiveA.class, ActiveB.class, DisabledOwn.class)
            .configurationParameter(DEACTIVATE, "*").build());
        assertEquals(setOf(ActiveA.class, ActiveB.class, DisabledOwn.class), bootstrapped);
        run(plan, 3, 0);
        assertClosedContexts(2);
    }

    @Test
    public void replacedStateIsNotReusedOnRepeatedDiscovery() {
        discover(ActiveA.class, ActiveB.class);
        SmartDirtiesTestsSupport.setEngineClassOrderStateMap(null);
        bootstrapped.clear();

        run(discover(ActiveA.class, ActiveB.class), 2, 0);
        assertEquals(setOf(ActiveA.class, ActiveB.class), bootstrapped);
        assertClosedContexts(1);
    }

    @Test
    public void evaluatesCustomConditionsOnlyDuringExecution() {
        TestPlan plan = discover(ActiveA.class, RuntimeConditionClass.class);
        assertFalse(conditionConstructed);
        assertTrue(bootstrapped.contains(RuntimeConditionClass.class));
        run(plan, 1, 1);
        assertClosedContexts(1);
    }

    @Test
    public void mutableSystemPropertyConditionsStayOnTheExecutionPath() {
        String previous = System.setProperty(DISABLED_PROPERTY, "true");
        String marker = System.clearProperty(NATIVE_IMAGE);
        try {
            Class<?>[] fixtures = {ActiveA.class, PropertyConditionClass.class, NativeAndMutableProperty.class};
            TestPlan plan = discover(fixtures);
            assertEquals(setOf(fixtures), bootstrapped);
            System.clearProperty(DISABLED_PROPERTY);
            run(plan, fixtures.length, 0);
            assertClosedContexts(1);
        } finally {
            restoreProperty(DISABLED_PROPERTY, previous);
            restoreProperty(NATIVE_IMAGE, marker);
        }
    }

    @Test
    public void keepsTheServiceLoadedIntegrationFilter() {
        discover(ActiveA.class, SpiExcluded.class, DisabledClass.class);
        assertEquals(setOf(ActiveA.class), bootstrapped);
    }

    @Test
    public void osConditionsMatchJupiter() {
        assertMatchesJupiter(WindowsDisabled.class, LinuxDisabled.class, WindowsEnabled.class, LinuxEnabled.class,
            ComposedWindowsDisabled.class, ChildOfWindowsDisabled.class);
    }

    @Test
    public void architectureConditionsAreLeftForExecution() {
        Class<?>[] fixtures = {ActiveA.class, ArchitectureDisabled.class, OsAndDifferentArchitecture.class};
        TestPlan plan = discover(fixtures);
        assertEquals(setOf(fixtures), bootstrapped);
        boolean amd64 = "amd64".equalsIgnoreCase(System.getProperty("os.arch"));
        run(plan, amd64 ? 2 : 3, amd64 ? 1 : 0);
        assertClosedContexts(1);
    }

    @Test
    public void jreAndRangeConditionsMatchJupiter() {
        assertMatchesJupiter(Java17Disabled.class, Java21Disabled.class, Java17Enabled.class,
            RangeDisabled.class, RangeEnabled.class, OutsideRangeEnabled.class);
    }

    @Test
    public void deactivatingAllConditionsKeepsPlatformClassesExecutable() {
        Class<?>[] fixtures = {DisabledClass.class, WindowsDisabled.class, Java17Disabled.class,
            RangeDisabled.class, NativeEnabled.class};
        TestPlan plan = launcher.discover(request(fixtures).configurationParameter(DEACTIVATE, "*").build());
        assertEquals(setOf(fixtures), bootstrapped);
        run(plan, fixtures.length, 0);
        assertClosedContexts(1);
    }

    @Test
    public void invalidPlatformConditionIsLeftForJupiterToReport() {
        TestPlan plan = discover(ActiveA.class, InvalidRange.class);
        assertTrue(bootstrapped.contains(InvalidRange.class));
        TestExecutionSummary summary = execute(plan);
        assertEquals(1, summary.getTotalFailureCount());
        assertEquals(InvalidRange.class, ((ClassSource) summary.getFailures().get(0)
            .getTestIdentifier().getSource().get()).getJavaClass());
    }

    @Test
    public void nativeImageConditionsAreEvaluatedAtExecution() {
        // Initialize Spring's detector on the host JVM before simulating the native-image marker.
        NativeDetector.inNativeImage();
        String previous = System.getProperty(NATIVE_IMAGE);
        try {
            for (boolean nativeAtDiscovery : new boolean[] {true, false}) {
                SmartDirtiesTestsSupport.setEngineClassOrderStateMap(null);
                contexts.clear();
                bootstrapped.clear();
                restoreProperty(NATIVE_IMAGE, nativeAtDiscovery ? "runtime" : null);
                Class<?>[] fixtures = {ActiveA.class, NativeDisabledOwn.class, NativeEnabled.class};
                TestPlan plan = discover(fixtures);
                assertEquals(setOf(fixtures), bootstrapped);

                restoreProperty(NATIVE_IMAGE, nativeAtDiscovery ? null : "runtime");
                run(plan, 2, 1);
                assertClosedContexts(nativeAtDiscovery ? 2 : 1);
            }
        } finally {
            restoreProperty(NATIVE_IMAGE, previous);
        }
    }

    private void assertMatchesJupiter(Class<?>... fixtures) {
        TestPlan plan = discover(fixtures);
        // Spring builds metadata again during execution. Compare the discovery snapshot with the classes that ran.
        Set<Class<?>> discovered = new HashSet<>(bootstrapped);
        TestExecutionSummary summary = execute(plan);
        assertEquals(0, summary.getTotalFailureCount(), summary.getFailures().toString());
        assertEquals(fixtures.length, summary.getTestsSucceededCount() + summary.getTestsSkippedCount());
        assertEquals(contexts.keySet(), discovered, "Only classes executed by Jupiter need Spring metadata");
        assertClosedContexts(1);
    }

    private void assertClosedContexts(int expected) {
        assertEquals(expected, contexts.values().stream().distinct().count());
        assertTrue(contexts.values().stream().noneMatch(ConfigurableApplicationContext::isActive));
    }

    private TestPlan discover(Class<?>... classes) {
        return launcher.discover(request(classes).build());
    }

    private void run(TestPlan plan, int succeeded, int skipped) {
        TestExecutionSummary summary = execute(plan);
        assertEquals(0, summary.getTotalFailureCount(), summary.getFailures().toString());
        assertEquals(succeeded, summary.getTestsSucceededCount());
        assertEquals(skipped, summary.getTestsSkippedCount());
    }

    private TestExecutionSummary execute(TestPlan plan) {
        SummaryGeneratingListener listener = new SummaryGeneratingListener();
        launcher.execute(plan, listener);
        return listener.getSummary();
    }

    private static void restoreProperty(String property, String value) {
        if (value == null) {
            System.clearProperty(property);
        } else {
            System.setProperty(property, value);
        }
    }

    private static LauncherDiscoveryRequestBuilder request(Class<?>... classes) {
        LauncherDiscoveryRequestBuilder builder = LauncherDiscoveryRequestBuilder.request()
            .filters(EngineFilter.includeEngines("junit-jupiter"));
        for (Class<?> clazz : classes) {
            builder.selectors(selectClass(clazz));
        }
        return builder;
    }

    private static Set<Class<?>> setOf(Class<?>... classes) {
        return new HashSet<>(Arrays.asList(classes));
    }

    static class CustomOrderer extends SmartDirtiesClassOrderer {
    }

    public static class CustomFilter extends JupiterIntegrationTestFilter {
        @Override
        protected boolean isIntegrationTest(Class<?> testClass) {
            return testClass != SpiExcluded.class && super.isIntegrationTest(testClass);
        }
    }

    public static class CountingBootstrapper extends DefaultTestContextBootstrapper {
        @Override
        protected MergedContextConfiguration processMergedContextConfiguration(MergedContextConfiguration config) {
            if (config.getTestClass() == InvalidSkipped.class) {
                invalidConfigurationAttempts++;
                throw new IllegalStateException("Invalid configuration of a skipped test");
            }
            bootstrapped.add(config.getTestClass());
            return super.processMergedContextConfiguration(config);
        }
    }

    public static class CustomCondition implements ExecutionCondition {
        public CustomCondition() {
            conditionConstructed = true;
        }

        @Override
        public ConditionEvaluationResult evaluateExecutionCondition(ExtensionContext context) {
            return ConditionEvaluationResult.disabled("leave evaluation to Jupiter");
        }
    }

    @Configuration
    static class Config {
    }

    @SpringJUnitConfig(Config.class)
    @BootstrapWith(CountingBootstrapper.class)
    static class ActiveA {
        @Autowired
        ConfigurableApplicationContext context;

        @Test
        void test() {
            assertTrue(context.isActive());
            contexts.put(getClass(), context);
        }
    }

    static class ActiveB extends ActiveA {
    }

    @Disabled
    static class DisabledClass extends ActiveA {
    }

    @Target(ElementType.TYPE)
    @Retention(RetentionPolicy.RUNTIME)
    @Disabled
    @interface DisabledComposed {
    }

    @DisabledComposed
    static class MetaDisabledClass extends ActiveA {
    }

    @Disabled
    static class DisabledContainer {
        @Test
        void outer() {
        }

        @Nested
        class NestedActive extends ActiveA {
        }
    }

    @Disabled
    static class DisabledWithNested extends ActiveA {
        @Nested
        class Inner {
            @Test
            void test() {
            }
        }
    }

    static class ChildOfDisabled extends DisabledClass {
    }

    static class MethodDisabled extends ActiveA {
        @Override
        @Test
        @Disabled
        void test() {
        }
    }

    @ExtendWith(CustomCondition.class)
    static class RuntimeConditionClass extends ActiveA {
    }

    @DisabledIfSystemProperty(named = DISABLED_PROPERTY, matches = "true")
    static class PropertyConditionClass extends ActiveA {
    }

    static class SpiExcluded extends ActiveA {
    }

    @DisabledOnOs(OS.WINDOWS)
    static class WindowsDisabled extends ActiveA {
    }

    @DisabledOnOs(OS.LINUX)
    static class LinuxDisabled extends ActiveA {
    }

    @EnabledOnOs(OS.WINDOWS)
    static class WindowsEnabled extends ActiveA {
    }

    @EnabledOnOs(OS.LINUX)
    static class LinuxEnabled extends ActiveA {
    }

    @DisabledOnOs(architectures = "AMD64")
    static class ArchitectureDisabled extends ActiveA {
    }

    @DisabledOnOs(value = OS.WINDOWS, architectures = "not-a-real-architecture")
    static class OsAndDifferentArchitecture extends ActiveA {
    }

    @Target(ElementType.TYPE)
    @Retention(RetentionPolicy.RUNTIME)
    @DisabledOnOs(OS.WINDOWS)
    @interface WindowsComposed {
    }

    @WindowsComposed
    static class ComposedWindowsDisabled extends ActiveA {
    }

    static class ChildOfWindowsDisabled extends WindowsDisabled {
    }

    @DisabledOnJre(JRE.JAVA_17)
    static class Java17Disabled extends ActiveA {
    }

    @DisabledOnJre(JRE.JAVA_21)
    static class Java21Disabled extends ActiveA {
    }

    @EnabledOnJre(JRE.JAVA_17)
    static class Java17Enabled extends ActiveA {
    }

    @DisabledForJreRange(min = JRE.JAVA_17, max = JRE.JAVA_21)
    static class RangeDisabled extends ActiveA {
    }

    @EnabledForJreRange(min = JRE.JAVA_17, max = JRE.JAVA_21)
    static class RangeEnabled extends ActiveA {
    }

    @EnabledForJreRange(min = JRE.JAVA_8, max = JRE.JAVA_11)
    static class OutsideRangeEnabled extends ActiveA {
    }

    @DisabledForJreRange(min = JRE.JAVA_17, max = JRE.JAVA_21)
    static class InvalidSkipped extends ActiveA {
    }

    @DisabledForJreRange(min = JRE.JAVA_21, max = JRE.JAVA_17)
    static class InvalidRange extends ActiveA {
    }

    @EnabledInNativeImage
    static class NativeEnabled extends ActiveA {
    }

    @Configuration
    static class OtherConfig {
    }

    @Target(ElementType.TYPE)
    @Retention(RetentionPolicy.RUNTIME)
    @DisabledInNativeImage
    @interface NativeDisabledComposed {
    }

    @Disabled
    @SpringJUnitConfig(OtherConfig.class)
    static class DisabledOwn extends ActiveA {
    }

    @NativeDisabledComposed
    @SpringJUnitConfig(OtherConfig.class)
    static class NativeDisabledOwn extends ActiveA {
    }

    @DisabledInNativeImage
    @DisabledIfSystemProperty(named = DISABLED_PROPERTY, matches = "true")
    static class NativeAndMutableProperty extends ActiveA {
    }
}
