package com.github.seregamorph.testsmartcontext;

import static com.github.seregamorph.testsmartcontext.SmartDirtiesTestsSupport.ENGINE_JUNIT_JUPITER;

import com.github.seregamorph.testsmartcontext.jupiter.JupiterIntegrationTestFilter;
import com.github.seregamorph.testsmartcontext.jupiter.SmartDirtiesClassOrderer;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.ClassOrderer;
import org.junit.platform.engine.TestSource;
import org.junit.platform.engine.UniqueId;
import org.junit.platform.engine.support.descriptor.ClassSource;
import org.junit.platform.launcher.TestExecutionListener;
import org.junit.platform.launcher.TestIdentifier;
import org.junit.platform.launcher.TestPlan;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.lang.Nullable;
import org.springframework.test.context.BootstrapUtilsHelper;

/**
 * Completes skipped Jupiter classes which never receive Spring's afterTestClass callback.
 */
public class SmartDirtiesSkippedClassListener implements TestExecutionListener {

    private static final Logger logger = LoggerFactory.getLogger(SmartDirtiesSkippedClassListener.class);

    @Nullable
    private volatile TestPlan pendingPlan;

    @Override
    public void testPlanExecutionStarted(TestPlan testPlan) {
        Set<Class<?>> testPlanClasses = getTestPlanClasses(testPlan);
        Map<Class<?>, SmartDirtiesTestsSupport.ClassGroupState> states =
            SmartDirtiesTestsSupport.getTestClasses(ENGINE_JUNIT_JUPITER);
        String classOrderer = testPlan.getConfigurationParameters()
            .get(ClassOrderer.DEFAULT_ORDER_PROPERTY_NAME).orElse(null);
        boolean ordered = states != null && classOrderer != null
            && SmartDirtiesClassOrderer.class.getName().equals(classOrderer.trim());
        boolean hasIntegrationTests = false;
        boolean hasExclusions = false;
        for (Class<?> testClass : testPlanClasses) {
            SmartDirtiesTestsSupport.ClassGroupState state = ordered ? states.get(testClass) : null;
            if (state != null && state.hasExclusions()) {
                hasExclusions = true;
                hasIntegrationTests |= state.discoveredItClasses.contains(testClass);
            } else if (!hasIntegrationTests) {
                hasIntegrationTests = JupiterIntegrationTestFilter.getInstance().isIntegrationTest(testClass);
            }
        }
        pendingPlan = hasExclusions ? testPlan : null;
        checkClassOrderer(classOrderer, hasIntegrationTests);
        SmartDirtiesTestsSupport.completeNestedClassesMissingInTestPlan(ENGINE_JUNIT_JUPITER, testPlanClasses);
    }

    private static Set<Class<?>> getTestPlanClasses(TestPlan testPlan) {
        Set<Class<?>> testPlanClasses = new HashSet<>();
        for (TestIdentifier root : testPlan.getRoots()) {
            if (isJupiter(root)) {
                for (TestIdentifier testIdentifier : testPlan.getDescendants(root)) {
                    TestSource testSource = testIdentifier.getSource().orElse(null);
                    if (testSource instanceof ClassSource) {
                        testPlanClasses.add(((ClassSource) testSource).getJavaClass());
                    }
                }
            }
        }
        return testPlanClasses;
    }

    private static void checkClassOrderer(@Nullable String classOrderer, boolean hasIntegrationTests) {
        if (!hasIntegrationTests) {
            SmartDirtiesTestsSupport.resetClassOrdererMisconfiguration();
            return;
        }
        String misconfiguration = SmartDirtiesTestsSupport.checkJupiterClassOrderer(classOrderer);
        if (misconfiguration != null) {
            logger.warn(misconfiguration);
        }
    }

    @Override
    public void testPlanExecutionFinished(TestPlan testPlan) {
        pendingPlan = null;
    }

    @Override
    public void executionStarted(TestIdentifier testIdentifier) {
        if (pendingPlan != null && testIdentifier.isContainer()
            && testIdentifier.getSource().orElse(null) instanceof ClassSource && isJupiter(testIdentifier)) {
            checkConditionDeactivation();
        }
    }

    // Other listeners can still deactivate conditions at plan or engine start. Check once before the first
    // Jupiter class callback. Rebuild completion groups only, as the descriptor order is already fixed.
    private synchronized void checkConditionDeactivation() {
        TestPlan plan = pendingPlan;
        if (plan == null) {
            return;
        }
        try {
            if (plan.getConfigurationParameters().get(SmartDirtiesTestsSupport.CONDITIONS_DEACTIVATE).isPresent()) {
                SmartDirtiesTestsSupport.regroupJupiterClasses(JupiterIntegrationTestFilter.getInstance());
                SmartDirtiesTestsSupport.completeNestedClassesMissingInTestPlan(ENGINE_JUNIT_JUPITER,
                    getTestPlanClasses(plan));
            }
        } finally {
            pendingPlan = null;
        }
    }

    @Override
    public void executionSkipped(TestIdentifier testIdentifier, String reason) {
        if (!isJupiter(testIdentifier)) {
            return;
        }
        TestSource testSource = testIdentifier.getSource().orElse(null);
        if (!testIdentifier.isContainer() || !(testSource instanceof ClassSource)) {
            return;
        }
        if (pendingPlan != null) {
            checkConditionDeactivation();
        }
        Class<?> testClass = ((ClassSource) testSource).getJavaClass();
        Map<Class<?>, SmartDirtiesTestsSupport.ClassGroupState> testClasses =
            SmartDirtiesTestsSupport.getTestClasses(ENGINE_JUNIT_JUPITER);
        if (testClasses == null) {
            return;
        }

        if (SmartDirtiesTestsSupport.recordExcludedSkip(testClasses.get(testClass), testClass)) {
            return;
        }
        List<Class<?>> classesToComplete = new ArrayList<>();
        for (Class<?> nestedClass : NestedTestClasses.getNestedTestClasses(testClass)) {
            if (isDiscovered(testClasses, nestedClass)) {
                classesToComplete.add(nestedClass);
            }
        }
        if (isDiscovered(testClasses, testClass) && (SmartDirtiesTestsSupport.isInnerClass(testClass)
            || JupiterIntegrationTestFilter.getInstance().isIntegrationTest(testClass))) {
            classesToComplete.add(testClass);
        }

        for (Class<?> classToComplete : classesToComplete) {
            CurrentTestContext.pushCurrentTestClass(classToComplete);
            try {
                logger.debug("Completing skipped test class {}", classToComplete.getName());
                // Build metadata only when this completes the group. hasApplicationContext()
                // in the shared close path avoids loading a context for an entirely skipped group.
                SmartDirtiesContextTestExecutionListener.completeTestClass(classToComplete,
                    () -> BootstrapUtilsHelper.resolveTestContextBootstrapper(classToComplete).buildTestContext());
            } finally {
                CurrentTestContext.popCurrentTestClass();
            }
        }
    }

    private static boolean isJupiter(TestIdentifier testIdentifier) {
        return ENGINE_JUNIT_JUPITER.equals(
            UniqueId.parse(testIdentifier.getUniqueId()).getEngineId().orElse(null));
    }

    private static boolean isDiscovered(
        Map<Class<?>, SmartDirtiesTestsSupport.ClassGroupState> testClasses,
        Class<?> testClass
    ) {
        SmartDirtiesTestsSupport.ClassGroupState classGroupState = testClasses.get(testClass);
        return classGroupState != null && classGroupState.discoveredItClasses.contains(testClass);
    }
}
