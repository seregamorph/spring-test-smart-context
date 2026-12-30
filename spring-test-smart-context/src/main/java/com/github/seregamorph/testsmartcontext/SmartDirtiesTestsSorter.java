package com.github.seregamorph.testsmartcontext;

import static java.util.Comparator.comparing;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.ServiceLoader;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.lang.Nullable;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.BootstrapUtilsHelper;
import org.springframework.test.context.MergedContextConfiguration;
import org.springframework.test.context.TestContextAnnotationUtils;
import org.springframework.test.context.TestContextBootstrapper;

/**
 * The logic of this class can be customized via
 * <pre>
 * META-INF/services/com.github.seregamorph.testsmartcontext.SmartDirtiesTestsSorter
 * </pre>
 * defining subtype of this class overriding methods.
 *
 * @author Sergey Chernov
 */
public class SmartDirtiesTestsSorter {

    private final Logger logger = LoggerFactory.getLogger(getClass());

    private static final SmartDirtiesTestsSorter instance = initInstance();

    private static SmartDirtiesTestsSorter initInstance() {
        // subtypes can override methods for customization
        ServiceLoader<SmartDirtiesTestsSorter> loader = ServiceLoader.load(SmartDirtiesTestsSorter.class,
            SmartDirtiesTestsSorter.class.getClassLoader());

        Iterator<SmartDirtiesTestsSorter> iterator = loader.iterator();
        if (iterator.hasNext()) {
            return iterator.next();
        } else {
            return new SmartDirtiesTestsSorter();
        }
    }

    public static SmartDirtiesTestsSorter getInstance() {
        return instance;
    }

    protected SmartDirtiesTestsSorter() {
    }

    /**
     * Sorts passed testItems (contains both integration and unit tests) in-place, all tests are sequentially grouped by
     * {@link MergedContextConfiguration} calculated per each test class.
     *
     * @param testItems
     * @param testClassExtractor
     * @param integrationTestFilter
     * @return integration test classes lists grouped by config (non-integration tests classes not included)
     */
    public <T> TestSortResult sort(
        List<T> testItems,
        TestClassExtractor<? super T> testClassExtractor,
        IntegrationTestFilter integrationTestFilter
    ) {
        initialSort(testItems, testClassExtractor);
        return group(testItems, testClassExtractor, integrationTestFilter, false);
    }

    // The launcher has already fixed the order. Only the completion groups can change now.
    TestSortResult regroup(List<Class<?>> testClasses, IntegrationTestFilter filter) {
        return group(testClasses, TestClassExtractor.ofClass(testClass -> testClass), filter, true);
    }

    private <T> TestSortResult group(
        List<T> testItems,
        TestClassExtractor<? super T> testClassExtractor,
        IntegrationTestFilter integrationTestFilter,
        boolean regroup
    ) {
        Set<Class<?>> itClasses = new LinkedHashSet<>();
        Set<Class<?>> nonItClasses = new LinkedHashSet<>();
        for (T t : testItems) {
            Class<?> testClass = testClassExtractor.getTestClass(t);
            if (!itClasses.contains(testClass) && !nonItClasses.contains(testClass)) {
                if (integrationTestFilter.isIntegrationTest(testClass)) {
                    itClasses.add(testClass);
                } else {
                    nonItClasses.add(testClass);
                }
            }
        }

        if (!regroup && !itClasses.isEmpty()) {
            logSuiteTests(testItems.size(), itClasses, nonItClasses, testClassExtractor.getItemType());
        }

        Map<MergedContextConfiguration, TestClasses> configToTests = new LinkedHashMap<>();
        Map<Class<?>, Integer> classToOrder = new LinkedHashMap<>();
        Map<Class<?>, List<Class<?>>> itClassToNestedClasses = new LinkedHashMap<>();
        // enclosing classes without own Spring context, which declare nested Spring integration test classes
        Set<Class<?>> containerClasses = new LinkedHashSet<>();
        AtomicInteger orderCounter = new AtomicInteger();
        List<Class<?>> itClassesMissingListener = new ArrayList<>();
        for (Class<?> itClass : itClasses) {
            boolean isContainer = !integrationTestFilter.isSpringTestClass(itClass);
            MergedContextConfiguration mergedContextConfiguration = null;
            if (isContainer) {
                containerClasses.add(itClass);
            } else {
                try {
                    TestContextBootstrapper testContextBootstrapper =
                        BootstrapUtilsHelper.resolveTestContextBootstrapper(itClass);
                    mergedContextConfiguration = testContextBootstrapper.buildMergedContextConfiguration();
                    if (!regroup && isMissingListener(testContextBootstrapper)) {
                        itClassesMissingListener.add(itClass);
                    }
                } catch (RuntimeException e) {
                    // Don't fail the discovery of the whole suite. The class may be disabled by a condition
                    // evaluated only at execution (e.g. @Testcontainers(disabledWithoutDocker = true) while
                    // @ServiceConnection requires Docker to build the configuration). Otherwise, Spring fails
                    // the same way when executing the class, and the failure is reported for this class only.
                    logger.warn("Failed to {}build MergedContextConfiguration for {}, "
                        + "it will not be grouped by Spring context", regroup ? "re" : "", itClass, e);
                    nonItClasses.add(itClass);
                    continue;
                }
                // Sequentially each unique mergedContextConfiguration will have own order
                // via orderCounter. initial order values all have a gap to allow for moving
                // @DirtiesContext annotated classes to the back later.
                TestClasses testClasses = configToTests.computeIfAbsent(mergedContextConfiguration,
                    $ -> new TestClasses(orderCounter.addAndGet(3), new LinkedHashSet<>()));
                testClasses.classes.add(itClass);
                classToOrder.put(itClass, testClasses.order);
            }

            List<Class<?>> nestedClasses = new ArrayList<>();
            for (Class<?> nestedClass : NestedTestClasses.getNestedTestClasses(itClass)) {
                if (isContainer && !isSpringTestClassOrEnclosed(integrationTestFilter, nestedClass, itClass)) {
                    continue;
                }
                MergedContextConfiguration nestedMergedContextConfiguration;
                try {
                    TestContextBootstrapper nestedTestContextBootstrapper =
                        BootstrapUtilsHelper.resolveTestContextBootstrapper(nestedClass);
                    nestedMergedContextConfiguration = nestedTestContextBootstrapper.buildMergedContextConfiguration();
                    // a nested class sharing the context of the enclosing class doesn't have to report its completion
                    if (!regroup && !nestedMergedContextConfiguration.equals(mergedContextConfiguration)
                        && isMissingListener(nestedTestContextBootstrapper)) {
                        itClassesMissingListener.add(nestedClass);
                    }
                } catch (RuntimeException e) {
                    logger.warn("Failed to build MergedContextConfiguration for {}", nestedClass, e);
                    continue;
                }
                if (!nestedMergedContextConfiguration.equals(mergedContextConfiguration)) {
                    TestClasses nestedTestClasses = configToTests.computeIfAbsent(nestedMergedContextConfiguration,
                        $ -> new TestClasses(orderCounter.addAndGet(3), new LinkedHashSet<>()));
                    nestedTestClasses.classes.add(nestedClass);
                    nestedClasses.add(nestedClass);
                    if (isContainer) {
                        // the container is ordered next to the group of its first nested class
                        classToOrder.putIfAbsent(itClass, nestedTestClasses.order);
                    }
                }
            }
            itClassToNestedClasses.put(itClass, nestedClasses);
        }
        // classes with failed MergedContextConfiguration are moved to nonItClasses
        itClasses.removeAll(nonItClasses);

        // Container classes never receive Spring callbacks themselves, so they are registered as non-IT classes
        // (without own context group)
        Set<Class<?>> registeredNonItClasses = new LinkedHashSet<>(nonItClasses);
        registeredNonItClasses.addAll(containerClasses);

        if (regroup) {
            List<List<Class<?>>> groups = configToTests.values().stream()
                .map(group -> new ArrayList<>(group.classes))
                .collect(Collectors.toList());
            return new TestSortResult(integrationTestFilter, groups, registeredNonItClasses);
        }

        // exactly the classes (including @Nested with own configuration) which must report their completion
        SmartDirtiesMissingListenerCheck.ensureEmpty(itClassesMissingListener);

        testItems.sort(comparing(testItem -> {
            Class<?> testClass = testClassExtractor.getTestClass(testItem);
            Integer order = classToOrder.get(testClass);
            if (order == null) {
                // all non-IT tests go first (other returned values are non-zero)
                // this logic can be changed via override
                return getNonItOrder();
            } else {
                // this sorting is stable - most of the tests will preserve alphabetical ordering where possible
                // we only sort classes that shut down the context to the end.
                return order + getDirtiesContextBeforeAfterOrder(testClass);
            }
        }));

        Map<Class<?>, Integer> completionOrder = new HashMap<>();
        for (T testItem : testItems) {
            Class<?> testClass = testClassExtractor.getTestClass(testItem);
            List<Class<?>> nestedClasses = itClassToNestedClasses.get(testClass);
            if (nestedClasses != null && !completionOrder.containsKey(testClass)) {
                for (Class<?> nestedClass : nestedClasses) {
                    completionOrder.putIfAbsent(nestedClass, completionOrder.size());
                }
                completionOrder.put(testClass, completionOrder.size());
            }
        }

        List<List<Class<?>>> sortedConfigToTests = configToTests.values().stream()
            .map(testClasses -> testClasses.classes.stream()
                .sorted(comparing(completionOrder::get))
                .collect(Collectors.toList()))
            .collect(Collectors.toList());

        if (!sortedConfigToTests.isEmpty()) {
            logSuiteTestsPerConfig(itClasses.size(), nonItClasses.size(), sortedConfigToTests,
                itClassToNestedClasses, containerClasses);
        }

        return new TestSortResult(integrationTestFilter, sortedConfigToTests, registeredNonItClasses);
    }

    private static boolean isMissingListener(TestContextBootstrapper testContextBootstrapper) {
        return testContextBootstrapper.getTestExecutionListeners().stream()
            .noneMatch(SmartDirtiesContextTestExecutionListener.class::isInstance);
    }

    /**
     * Jupiter extensions (including SpringExtension) of enclosing classes are inherited by @Nested classes
     */
    private static boolean isSpringTestClassOrEnclosed(
        IntegrationTestFilter integrationTestFilter,
        Class<?> nestedClass,
        Class<?> containerClass
    ) {
        for (Class<?> clazz = nestedClass; clazz != null && clazz != containerClass;
             clazz = clazz.getEnclosingClass()) {
            if (integrationTestFilter.isSpringTestClass(clazz)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Get the order of non-integration test execution (bigger is later). Can be either first or last. 0 (first) by
     * default.
     */
    protected int getNonItOrder() {
        return 0;
    }

    protected <T> void initialSort(List<T> testItems, TestClassExtractor<? super T> testClassExtractor) {
        testItems.sort(comparing(testItem -> testClassExtractor.getTestClass(testItem).getName()));
        if (Boolean.getBoolean("testsmartcontext.reverse")) {
            Collections.reverse(testItems);
        }
    }

    private static int getDirtiesContextBeforeAfterOrder(Class<?> testClass) {
        DirtiesContext dirtiesContext = TestContextAnnotationUtils.findMergedAnnotation(testClass,
            DirtiesContext.class);
        if (dirtiesContext != null) {
            if (dirtiesContext.classMode() == DirtiesContext.ClassMode.BEFORE_CLASS) {
                return -1;
            } else if (dirtiesContext.classMode() == DirtiesContext.ClassMode.AFTER_CLASS) {
                return 1;
            }
        }
        return 0;
    }

    private void logSuiteTests(
        int totalTests,
        Collection<Class<?>> itClasses,
        Collection<Class<?>> nonItClasses,
        TestClassExtractor.ItemType itemType
    ) {
        StringWriter sw = new StringWriter();
        PrintWriter pw = new PrintWriter(sw, true);
        pw.println("Running suite of " + totalTests + " "
            + (itemType == TestClassExtractor.ItemType.TEST_CLASS ? "test classes" : "test methods")
            + ". Integration test classes (" + itClasses.size() + " classes):");
        itClasses.forEach(pw::println);
        if (!nonItClasses.isEmpty()) {
            pw.println("Non-integration test classes (" + nonItClasses.size() + " classes):");
            nonItClasses.forEach(pw::println);
        }
        logger.debug(sw.toString());
    }

    private void logSuiteTestsPerConfig(
        int itClassesSize,
        int nonItClassesSize,
        List<List<Class<?>>> sortedConfigToTests,
        Map<Class<?>, List<Class<?>>> itClassToNestedClasses,
        Set<Class<?>> containerClasses
    ) {
        // Groups consisting only of @Nested classes of a single enclosing class (which has own context) are
        // printed indented under this enclosing class: they are executed and closed within its execution,
        // while the context of the enclosing class remains open.
        Map<Class<?>, List<List<Class<?>>>> enclosingClassToNestedGroups = new HashMap<>();
        List<List<Class<?>>> topLevelGroups = new ArrayList<>();
        for (List<Class<?>> itClasses : sortedConfigToTests) {
            Class<?> enclosingClass = findEnclosingClass(itClasses, itClassToNestedClasses, containerClasses);
            if (enclosingClass == null) {
                topLevelGroups.add(itClasses);
            } else {
                enclosingClassToNestedGroups.computeIfAbsent(enclosingClass, $ -> new ArrayList<>())
                    .add(itClasses);
            }
        }

        StringWriter sw = new StringWriter();
        PrintWriter pw = new PrintWriter(sw, true);
        pw.println("Running suite of " + (nonItClassesSize > 0 ? nonItClassesSize + " unit and " : "")
            + itClassesSize + " integration test classes grouped and reordered by their MergedContextConfiguration "
            + "(" + sortedConfigToTests.size() + " groups):");
        topLevelGroups.forEach(itClasses -> printGroup(pw, "", itClasses, itClassToNestedClasses,
            enclosingClassToNestedGroups));
        // logger may be not yet initialized at this moment
        System.out.println(sw);
    }

    private static void printGroup(
        PrintWriter pw,
        String indent,
        List<Class<?>> itClasses,
        Map<Class<?>, List<Class<?>>> itClassToNestedClasses,
        Map<Class<?>, List<List<Class<?>>>> enclosingClassToNestedGroups
    ) {
        pw.println(indent + "---");
        boolean isFirst = true;
        for (Iterator<Class<?>> it = itClasses.iterator(); it.hasNext(); ) {
            Class<?> itClass = it.next();
            boolean isLast = !it.hasNext();
            List<Class<?>> nestedClasses = itClassToNestedClasses.get(itClass);
            // the enclosing class is completed (and its context is closed) only after all its nested classes
            String closesSuffix = nestedClasses == null || nestedClasses.isEmpty() ? "closes context"
                : "closes context after its nested classes";
            String suffix1 = isFirst && isLast ? "creates and " + closesSuffix
                : isFirst ? "creates context" : isLast ? closesSuffix : null;
            DirtiesContext dirtiesContext = AnnotatedElementUtils.findMergedAnnotation(itClass,
                DirtiesContext.class);
            String suffix2 = dirtiesContext == null ? null :
                "marked @DirtiesContext(" + dirtiesContext.classMode().name() + ")";
            pw.print(indent + itClass.getName());
            if (suffix1 != null || suffix2 != null) {
                pw.print(" (" + (suffix1 == null ? "" : suffix1 + (suffix2 == null ? "" : "; "))
                    + (suffix2 == null ? "" : suffix2) + ")");
            }
            pw.println();
            List<List<Class<?>>> nestedGroups = enclosingClassToNestedGroups.get(itClass);
            if (nestedGroups != null) {
                nestedGroups.forEach(nestedGroup -> printGroup(pw, indent + "    ", nestedGroup,
                    itClassToNestedClasses, enclosingClassToNestedGroups));
            }
            isFirst = false;
        }
    }

    /**
     * Returns the enclosing class (with own context) if all classes of the group are its nested classes, otherwise
     * null.
     */
    @Nullable
    private static Class<?> findEnclosingClass(
        List<Class<?>> itClasses,
        Map<Class<?>, List<Class<?>>> itClassToNestedClasses,
        Set<Class<?>> containerClasses
    ) {
        for (Map.Entry<Class<?>, List<Class<?>>> entry : itClassToNestedClasses.entrySet()) {
            Class<?> enclosingClass = entry.getKey();
            if (!containerClasses.contains(enclosingClass) && !itClasses.contains(enclosingClass)
                && entry.getValue().containsAll(itClasses)) {
                return enclosingClass;
            }
        }
        return null;
    }

    private static final class TestClasses {

        private final int order;
        private final Set<Class<?>> classes;

        private TestClasses(int order, Set<Class<?>> classes) {
            this.order = order;
            this.classes = classes;
        }
    }
}
