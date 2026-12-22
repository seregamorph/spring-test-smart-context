package com.github.seregamorph.testsmartcontext.jupiter;

import static java.util.Comparator.comparing;

import com.github.seregamorph.testsmartcontext.SmartDirtiesTestsSorter;
import com.github.seregamorph.testsmartcontext.SmartDirtiesTestsSupport;
import com.github.seregamorph.testsmartcontext.TestClassExtractor;
import com.github.seregamorph.testsmartcontext.TestSortResult;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.ClassDescriptor;
import org.junit.jupiter.api.ClassOrderer;
import org.junit.jupiter.api.ClassOrdererContext;
import org.junit.jupiter.api.Nested;
import org.springframework.core.annotation.AnnotationUtils;

/**
 * Auto-discovered Jupiter {@link ClassOrderer} which reorders and groups the integration test classes per their
 * configuration. Also stores information about last integration class per configuration, which is used by
 * {@link com.github.seregamorph.testsmartcontext.SmartDirtiesContextTestExecutionListener}.
 * <p>
 * For TestNG test classes - see {@link com.github.seregamorph.testsmartcontext.testng.SmartDirtiesSuiteListener}, for
 * Kotest test classes - see com.github.seregamorph.testsmartcontext.kotest.KotestSpecSorter.
 *
 * @author Sergey Chernov
 */
public class SmartDirtiesClassOrderer extends SmartDirtiesTestsSupport implements ClassOrderer {

    @Override
    public void orderClasses(ClassOrdererContext context) {
        List<? extends ClassDescriptor> classDescriptors = context.getClassDescriptors();
        if (classDescriptors.isEmpty()) {
            return;
        }

        // Special notes: Maven has different behavior in comparison with IDEA and Gradle, it calls orderClasses method
        // for each test class with a single element of classDescriptors list. That's why we need to handle single-size
        // list separately.

        // If Jupiter Test class has @Nested inner classes, for each of them (if there is only one inner class)
        // orderClasses will be called

        Set<Class<?>> uniqueClasses = new LinkedHashSet<>();
        for (ClassDescriptor classDescriptor : classDescriptors) {
            Class<?> testClass = classDescriptor.getTestClass();
            if (isInnerClass(testClass)) {
                if (!uniqueClasses.isEmpty()) {
                    // this should not happen, they should be never mixed in one call
                    throw new IllegalStateException("Unexpected mix of inner " + testClass + " and " + uniqueClasses);
                }
                Nested nested = AnnotationUtils.getAnnotation(testClass, Nested.class);
                if (nested == null) {
                    // this should not happen
                    throw new IllegalStateException("Missing @Nested annotation for inner " + testClass);
                }
            } else {
                // regular test class
                uniqueClasses.add(testClass);
            }
        }

        if (uniqueClasses.isEmpty()) {
            // All are internal (@Nested), they are sorted by name (same order as registered by
            // SmartDirtiesTestsSorter). The enclosing classes are already in the SmartDirtiesTestsHolder from
            // previous call
            if (SmartDirtiesTestsSupport.classOrderStateMapSize(ENGINE_JUNIT_JUPITER) == 0) {
                throw new IllegalStateException("orderClasses is called with inner classes list " + classDescriptors
                    + " before being called with enclosing class list");
            }
            classDescriptors.sort(comparing((ClassDescriptor descriptor) -> descriptor.getTestClass().getName()));
            return;
        }

        // Repeated per-class discovery must not overwrite a previously discovered multi-class suite.
        if (uniqueClasses.size() == 1 && SmartDirtiesTestsSupport.classOrderStateMapSize(ENGINE_JUNIT_JUPITER) > 1) {
            return;
        }

        TestSortResult testClassesLists;
        List<Object> discoveryKey = null;
        try {
            // Only our bundled orderer participates in the listener's recovery protocol.
            boolean canExclude = getClass() == SmartDirtiesClassOrderer.class
                && !context.getConfigurationParameter(CONDITIONS_DEACTIVATE).isPresent();
            Set<Class<?>> excludedClasses = canExclude
                ? uniqueClasses.stream().filter(EagerPlatformConditions::isDisabled).collect(Collectors.toSet())
                : Collections.emptySet();
            Class<?> firstClass = uniqueClasses.iterator().next();
            if (uniqueClasses.size() == 1 && excludedClasses.isEmpty() && !hasNestedTestClasses(firstClass)) {
                testClassesLists = TestSortResult.singletonList(firstClass);
            } else {
                // Maven Surefire/Failsafe 3.6+ discovers the same suite twice (to scan and to execute), don't
                // resolve the Spring configurations and print the suite again.
                discoveryKey = Arrays.asList(getClass(), new ArrayList<>(uniqueClasses), excludedClasses);
                TestSortResult repeatedSortResult = getRepeatedSortResult(ENGINE_JUNIT_JUPITER, discoveryKey);
                List<Class<?>> repeatedSortOrder = getRepeatedSortOrder(ENGINE_JUNIT_JUPITER, discoveryKey);
                if (repeatedSortResult != null && repeatedSortOrder != null) {
                    // The launcher passes a new unsorted list, it must be ordered as in the first discovery.
                    Map<Class<?>, Integer> classToIndex = new HashMap<>();
                    for (Class<?> testClass : repeatedSortOrder) {
                        classToIndex.put(testClass, classToIndex.size());
                    }
                    classDescriptors.sort(comparing((ClassDescriptor descriptor) ->
                        classToIndex.getOrDefault(descriptor.getTestClass(), Integer.MAX_VALUE)));
                    testClassesLists = repeatedSortResult;
                } else {
                    // Disabled singletons also need non-IT state to avoid Spring metadata during skip cleanup.
                    testClassesLists = SmartDirtiesTestsSorter.getInstance().sort(classDescriptors,
                        TestClassExtractor.ofClass(ClassDescriptor::getTestClass),
                        excluding(JupiterIntegrationTestFilter.getInstance(), excludedClasses));
                }
            }
        } catch (Throwable e) {
            SmartDirtiesTestsSupport.setFailureCause(e);
            throw e;
        }
        if (discoveryKey == null) {
            SmartDirtiesTestsSupport.setTestClassesLists(ENGINE_JUNIT_JUPITER, testClassesLists);
        } else {
            List<Class<?>> sortedClasses = classDescriptors.stream().map(ClassDescriptor::getTestClass)
                .collect(Collectors.toList());
            SmartDirtiesTestsSupport.setTestClassesLists(ENGINE_JUNIT_JUPITER, testClassesLists, discoveryKey,
                sortedClasses);
        }
    }
}
