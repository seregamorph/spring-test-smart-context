package com.github.seregamorph.testsmartcontext;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.platform.engine.discovery.DiscoverySelectors.selectClass;

import com.github.seregamorph.testsmartcontext.jupiter.JupiterIntegrationTestFilter;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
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
import org.junit.platform.launcher.TestIdentifier;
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
    private static final List<ConfigurableApplicationContext> contexts = new ArrayList<>();
    private static int configurationCount;
    private static int conditionCalls;
    private static int conditionConstructions;
    private Map<String, Map<Class<?>, SmartDirtiesTestsSupport.ClassGroupState>> prevEngineClassOrderStateMap;

    @BeforeEach
    public void reset() {
        prevEngineClassOrderStateMap = SmartDirtiesTestsSupport.setEngineClassOrderStateMap(null);
        bootstrapped.clear();
        contexts.clear();
        configurationCount = 0;
        conditionCalls = 0;
        conditionConstructions = 0;
    }

    @AfterEach
    public void restore() {
        new TestContextManager(ActiveA.class).getTestContext().markApplicationContextDirty(null);
        new TestContextManager(DisabledOwn.class).getTestContext().markApplicationContextDirty(null);
        SmartDirtiesTestsSupport.setEngineClassOrderStateMap(prevEngineClassOrderStateMap);
    }

    @Test
    public void skipsConfigurationButRetainsDescriptorsAndClosesSharedContext() {
        Launcher launcher = LauncherFactory.create();
        TestPlan plan = launcher.discover(request(ActiveA.class, ActiveB.class, DisabledClass.class,
            MetaDisabledClass.class, DisabledWithNested.class).build());

        assertEquals(setOf(ActiveA.class, ActiveB.class), bootstrapped);
        assertEquals(6, plan.countTestIdentifiers(TestIdentifier::isTest));

        TestExecutionSummary summary = execute(launcher, plan);
        assertEquals(0, summary.getTotalFailureCount());
        assertEquals(4, summary.getContainersSkippedCount()); // includes the nested container
        assertEquals(2, summary.getTestsSucceededCount());
        assertEquals(2, contexts.size());
        assertSame(contexts.get(0), contexts.get(1));
        assertFalse(contexts.get(0).isActive());
    }

    @Test
    public void doesNotInheritDisabledFromSuperclassOrInspectDisabledMethods() {
        LauncherFactory.create().discover(request(ActiveA.class, ChildOfDisabled.class,
            MethodDisabled.class).build());
        assertEquals(setOf(ActiveA.class, ChildOfDisabled.class, MethodDisabled.class), bootstrapped);
    }

    @Test
    public void allDisabledClassesNeedNoSpringConfiguration() {
        SummaryGeneratingListener listener = new SummaryGeneratingListener();
        LauncherFactory.create().execute(request(DisabledClass.class, MetaDisabledClass.class).build(), listener);
        TestExecutionSummary summary = listener.getSummary();
        assertEquals(0, summary.getTotalFailureCount());
        assertEquals(2, summary.getTestsSkippedCount());
        assertTrue(bootstrapped.isEmpty());
        SmartDirtiesTestsSupport.getTestClasses("junit-jupiter").values()
            .forEach(state -> assertTrue(state.discoveredItClasses.isEmpty()));
    }

    @Test
    public void disabledSingletonNeedsNoConfigurationEvenDuringSkipCleanup() {
        Launcher launcher = LauncherFactory.create();
        TestPlan plan = launcher.discover(request(DisabledClass.class).build());
        assertTrue(bootstrapped.isEmpty());
        TestExecutionSummary summary = execute(launcher, plan);
        assertEquals(0, summary.getTotalFailureCount());
        assertEquals(1, summary.getContainersSkippedCount());
        assertTrue(bootstrapped.isEmpty());
    }

    @Test
    public void activeSingletonKeepsTheExistingNoBootstrapDiscoveryPath() {
        Launcher launcher = LauncherFactory.create();
        TestPlan plan = launcher.discover(request(ActiveA.class).build());
        assertTrue(bootstrapped.isEmpty());
        TestExecutionSummary summary = execute(launcher, plan);
        assertEquals(0, summary.getTotalFailureCount());
        assertEquals(1, summary.getTestsSucceededCount());
        assertFalse(contexts.get(0).isActive());
    }

    @Test
    public void laterSingletonDiscoveryDoesNotOverwriteTheSuite() {
        Launcher launcher = LauncherFactory.create();
        launcher.discover(request(ActiveA.class, ActiveB.class, DisabledClass.class).build());
        Map<Class<?>, SmartDirtiesTestsSupport.ClassGroupState> suite =
            SmartDirtiesTestsSupport.getTestClasses("junit-jupiter");
        bootstrapped.clear();
        launcher.discover(request(DisabledClass.class).build());
        assertSame(suite, SmartDirtiesTestsSupport.getTestClasses("junit-jupiter"));
        assertTrue(bootstrapped.isEmpty());
    }

    @Test
    public void selectiveDeactivationKeepsDisabledClassesExecutable() {
        for (String pattern : new String[] {"org.junit.jupiter.engine.extension.DisabledCondition",
            "org.junit.*DisabledCondition"}) {
            SmartDirtiesTestsSupport.setEngineClassOrderStateMap(null);
            bootstrapped.clear();
            contexts.clear();
            Launcher launcher = LauncherFactory.create();
            TestPlan plan = launcher.discover(request(ActiveA.class, DisabledClass.class, MetaDisabledClass.class)
                .configurationParameter(DEACTIVATE, pattern).build());
            assertEquals(setOf(ActiveA.class, DisabledClass.class, MetaDisabledClass.class), bootstrapped, pattern);
            TestExecutionSummary summary = execute(launcher, plan);
            assertEquals(0, summary.getTotalFailureCount(), pattern);
            assertEquals(3, summary.getTestsSucceededCount(), pattern);
            assertEquals(0, summary.getContainersSkippedCount(), pattern);
            assertFalse(contexts.get(0).isActive(), pattern);
        }
    }

    @Test
    public void deactivationAtPlanStartRestoresSharedAndIndependentGroups() {
        String previous = System.clearProperty(DEACTIVATE);
        try {
            Launcher launcher = LauncherFactory.create();
            TestPlan plan = launcher.discover(request(ActiveA.class, DisabledClass.class, DisabledOwn.class).build());
            assertEquals(setOf(ActiveA.class), bootstrapped);
            SummaryGeneratingListener summary = new SummaryGeneratingListener();
            launcher.execute(plan, new TestExecutionListener() {
                @Override
                public void testPlanExecutionStarted(TestPlan testPlan) {
                    System.setProperty(DEACTIVATE, "*");
                }
            }, summary);
            assertEquals(0, summary.getSummary().getTotalFailureCount());
            assertEquals(3, summary.getSummary().getTestsSucceededCount());
            // Discovery builds one configuration. Regrouping and Spring each build three more.
            assertEquals(7, configurationCount);
            assertEquals(2, contexts.stream().distinct().count());
            assertTrue(contexts.stream().noneMatch(ConfigurableApplicationContext::isActive));
        } finally {
            restoreProperty(DEACTIVATE, previous);
        }
    }

    @Test
    public void partialDeactivationClosesContextsDespiteAnInvalidSkippedConfiguration() {
        String previous = System.clearProperty(DEACTIVATE);
        try {
            Launcher launcher = LauncherFactory.create();
            TestPlan plan = launcher.discover(request(ActiveA.class, DisabledOwn.class, InvalidSkipped.class).build());
            assertEquals(setOf(ActiveA.class), bootstrapped);
            System.setProperty(DEACTIVATE, "org.junit.jupiter.engine.extension.DisabledCondition");
            TestExecutionSummary summary = execute(launcher, plan);
            assertEquals(0, summary.getTotalFailureCount(), summary.getFailures().toString());
            assertEquals(2, summary.getTestsSucceededCount());
            assertEquals(1, summary.getTestsSkippedCount());
            assertTrue(contexts.stream().noneMatch(ConfigurableApplicationContext::isActive));
        } finally {
            restoreProperty(DEACTIVATE, previous);
        }
    }

    @Test
    public void regroupingPreservesEarlierPerClassCompletionsAndSkips() {
        String previous = System.clearProperty(DEACTIVATE);
        try {
            Launcher launcher = LauncherFactory.create();
            launcher.discover(request(ActiveA.class, ActiveB.class, DisabledContainer.class,
                DisabledClass.class, MetaDisabledClass.class).build());
            for (Class<?> skipped : new Class<?>[] {DisabledClass.class, DisabledContainer.class}) {
                assertEquals(1, execute(launcher, launcher.discover(request(skipped).build())).getTestsSkippedCount());
            }
            assertEquals(1, execute(launcher, launcher.discover(request(ActiveA.class).build()))
                .getTestsSucceededCount());
            assertTrue(contexts.get(0).isActive());
            System.setProperty(DEACTIVATE, "*");
            for (Class<?> testClass : new Class<?>[] {MetaDisabledClass.class, ActiveB.class}) {
                TestExecutionSummary summary = execute(launcher, launcher.discover(request(testClass).build()));
                assertEquals(0, summary.getTotalFailureCount());
                assertEquals(1, summary.getTestsSucceededCount());
            }
            assertEquals(1, contexts.stream().distinct().count());
            assertFalse(contexts.get(0).isActive());
        } finally {
            restoreProperty(DEACTIVATE, previous);
        }
    }

    @Test
    public void anyExplicitDeactivationConfigurationConservativelyUsesOriginalGrouping() {
        for (String pattern : new String[] {"example.UnrelatedCondition", "", " "}) {
            bootstrapped.clear();
            LauncherFactory.create().discover(request(ActiveA.class, DisabledClass.class)
                .configurationParameter(DEACTIVATE, pattern).build());
            assertEquals(setOf(ActiveA.class, DisabledClass.class), bootstrapped, pattern);
        }
    }

    @Test
    public void evaluatesCustomConditionsOnlyDuringExecution() {
        Launcher launcher = LauncherFactory.create();
        TestPlan plan = launcher.discover(request(ActiveA.class, RuntimeConditionClass.class).build());
        assertEquals(setOf(ActiveA.class, RuntimeConditionClass.class), bootstrapped);
        assertEquals(0, conditionCalls);
        assertEquals(0, conditionConstructions);
        TestExecutionSummary summary = execute(launcher, plan);
        assertEquals(0, summary.getTotalFailureCount());
        assertEquals(2, summary.getTestsSucceededCount());
        assertEquals(1, conditionConstructions);
        assertEquals(2, conditionCalls); // class and method, once each
        assertFalse(contexts.get(0).isActive());
    }

    @Test
    public void mutableSystemPropertyConditionsStayOnTheExecutionPath() {
        String previous = System.setProperty(DISABLED_PROPERTY, "true");
        String marker = System.clearProperty(NATIVE_IMAGE);
        try {
            Launcher launcher = LauncherFactory.create();
            TestPlan plan = launcher.discover(request(ActiveA.class, PropertyConditionClass.class,
                NativeAndMutableProperty.class).build());
            assertEquals(setOf(ActiveA.class, PropertyConditionClass.class, NativeAndMutableProperty.class),
                bootstrapped);
            System.clearProperty(DISABLED_PROPERTY);
            TestExecutionSummary summary = execute(launcher, plan);
            assertEquals(0, summary.getTotalFailureCount());
            assertEquals(3, summary.getTestsSucceededCount());
            assertFalse(contexts.get(0).isActive());
        } finally {
            restoreProperty(DISABLED_PROPERTY, previous);
            restoreProperty(NATIVE_IMAGE, marker);
        }
    }

    @Test
    public void keepsTheServiceLoadedIntegrationFilter() {
        assertTrue(JupiterIntegrationTestFilter.getInstance() instanceof CustomFilter);
        LauncherFactory.create().discover(request(ActiveA.class, SpiExcluded.class, DisabledClass.class).build());
        assertEquals(setOf(ActiveA.class), bootstrapped);
    }

    @Test
    public void osConditionsMatchJupiterIncludingArchitectureAndComposedAnnotations() {
        assertPlatformCondition(WindowsDisabled.class, OS.WINDOWS.isCurrentOs());
        assertPlatformCondition(LinuxDisabled.class, OS.LINUX.isCurrentOs());
        assertPlatformCondition(WindowsEnabled.class, !OS.WINDOWS.isCurrentOs());
        assertPlatformCondition(LinuxEnabled.class, !OS.LINUX.isCurrentOs());
        assertPlatformCondition(ArchitectureDisabled.class,
            "amd64".equalsIgnoreCase(System.getProperty("os.arch")), false);
        assertPlatformCondition(OsAndDifferentArchitecture.class, false, false);
        assertPlatformCondition(ComposedWindowsDisabled.class, OS.WINDOWS.isCurrentOs());
        assertPlatformCondition(ChildOfWindowsDisabled.class, false, false);
    }

    @Test
    public void jreAndRangeConditionsMatchJupiter() {
        assertPlatformCondition(Java17Disabled.class, JRE.JAVA_17.isCurrentVersion());
        assertPlatformCondition(Java21Disabled.class, JRE.JAVA_21.isCurrentVersion());
        assertPlatformCondition(Java17Enabled.class, !JRE.JAVA_17.isCurrentVersion());
        int version = Integer.parseInt(System.getProperty("java.specification.version"));
        assertPlatformCondition(RangeDisabled.class, version >= 17 && version <= 21);
        assertPlatformCondition(RangeEnabled.class, version < 17 || version > 21);
        assertPlatformCondition(OutsideRangeEnabled.class, version < 8 || version > 11);
    }

    @Test
    public void deactivatingAllConditionsKeepsPlatformClassesExecutable() {
        Class<?>[] fixtures = {ActiveA.class, DisabledClass.class, MetaDisabledClass.class, WindowsDisabled.class,
            Java17Disabled.class, RangeDisabled.class, NativeEnabled.class};
        Launcher launcher = LauncherFactory.create();
        TestPlan plan = launcher.discover(request(fixtures).configurationParameter(DEACTIVATE, "*").build());
        assertEquals(setOf(fixtures), bootstrapped);
        TestExecutionSummary summary = execute(launcher, plan);
        assertEquals(0, summary.getTotalFailureCount());
        assertEquals(fixtures.length, summary.getTestsSucceededCount());
        assertEquals(0, summary.getContainersSkippedCount());
        assertFalse(contexts.get(0).isActive());
    }

    @Test
    public void invalidPlatformConditionIsLeftForJupiterToReport() {
        Launcher launcher = LauncherFactory.create();
        TestPlan plan = launcher.discover(request(ActiveA.class, InvalidRange.class).build());
        assertEquals(setOf(ActiveA.class, InvalidRange.class), bootstrapped);
        TestExecutionSummary summary = execute(launcher, plan);
        assertEquals(1, summary.getTotalFailureCount());
        assertEquals(1, summary.getTestsSucceededCount());
        assertEquals(0, summary.getContainersSkippedCount());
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
                Launcher launcher = LauncherFactory.create();
                Class<?>[] fixtures = {ActiveA.class, NativeDisabledOwn.class, NativeEnabled.class};
                TestPlan plan = launcher.discover(request(fixtures).build());
                assertEquals(setOf(fixtures), bootstrapped);

                restoreProperty(NATIVE_IMAGE, nativeAtDiscovery ? null : "runtime");
                TestExecutionSummary summary = execute(launcher, plan);
                assertEquals(0, summary.getTotalFailureCount(), summary.getFailures().toString());
                assertEquals(2, summary.getTestsSucceededCount());
                assertEquals(1, summary.getTestsSkippedCount());
                assertEquals(nativeAtDiscovery ? 2 : 1, contexts.stream().distinct().count());
                assertTrue(contexts.stream().noneMatch(ConfigurableApplicationContext::isActive));
            }
        } finally {
            restoreProperty(NATIVE_IMAGE, previous);
        }
    }

    private void assertPlatformCondition(Class<?> fixture, boolean disabled) {
        assertPlatformCondition(fixture, disabled, disabled);
    }

    private void assertPlatformCondition(Class<?> fixture, boolean disabled, boolean eagerlyDisabled) {
        SmartDirtiesTestsSupport.setEngineClassOrderStateMap(null);
        bootstrapped.clear();
        contexts.clear();
        Launcher launcher = LauncherFactory.create();
        TestPlan plan = launcher.discover(request(ActiveA.class, fixture).build());
        assertEquals(eagerlyDisabled ? setOf(ActiveA.class) : setOf(ActiveA.class, fixture),
            bootstrapped, fixture.getName());
        TestExecutionSummary summary = execute(launcher, plan);
        assertEquals(0, summary.getTotalFailureCount(), summary.getFailures().toString());
        assertEquals(disabled ? 1 : 2, summary.getTestsSucceededCount(), fixture.getName());
        assertEquals(disabled ? 1 : 0, summary.getTestsSkippedCount(), fixture.getName());
        assertFalse(contexts.get(0).isActive(), fixture.getName());
    }

    private static TestExecutionSummary execute(Launcher launcher, TestPlan plan) {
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
                throw new IllegalStateException("Invalid configuration of a skipped test");
            }
            configurationCount++;
            bootstrapped.add(config.getTestClass());
            return super.processMergedContextConfiguration(config);
        }
    }

    public static class CountingCondition implements ExecutionCondition {
        public CountingCondition() {
            conditionConstructions++;
        }

        @Override
        public ConditionEvaluationResult evaluateExecutionCondition(ExtensionContext context) {
            conditionCalls++;
            return ConditionEvaluationResult.enabled("leave evaluation to Jupiter");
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
            contexts.add(context);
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

    @ExtendWith(CountingCondition.class)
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
