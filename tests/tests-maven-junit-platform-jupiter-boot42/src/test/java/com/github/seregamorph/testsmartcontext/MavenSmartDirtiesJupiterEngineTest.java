package com.github.seregamorph.testsmartcontext;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.platform.engine.discovery.DiscoverySelectors.selectPackage;
import static org.junit.platform.launcher.core.LauncherDiscoveryRequestBuilder.request;

import com.github.seregamorph.testsmartcontext.demo.ExtendWithTest;
import com.github.seregamorph.testsmartcontext.demo.Integration1MockBeanTest;
import com.github.seregamorph.testsmartcontext.demo.Integration1Test;
import com.github.seregamorph.testsmartcontext.demo.Integration2SpringJUnitConfigTest;
import com.github.seregamorph.testsmartcontext.demo.Integration2Test;
import com.github.seregamorph.testsmartcontext.demo.NoBaseClass1IntegrationTest;
import com.github.seregamorph.testsmartcontext.demo.NoBaseClass2IntegrationTest;
import com.github.seregamorph.testsmartcontext.demo.PerClass1IntegrationTest;
import com.github.seregamorph.testsmartcontext.demo.PerClass2IntegrationTest;
import com.github.seregamorph.testsmartcontext.demo.SampleDirtiesContextAfterClassTest;
import com.github.seregamorph.testsmartcontext.demo.SampleDirtiesContextBeforeClassTest;
import com.github.seregamorph.testsmartcontext.demo.SampleIntegrationTest;
import com.github.seregamorph.testsmartcontext.demo.WebIntegrationTest;
import com.github.seregamorph.testsmartcontext.testkit.TestEventTracker;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.platform.testkit.engine.EngineTestKit;

public class MavenSmartDirtiesJupiterEngineTest {

    private static final String ENGINE = "junit-jupiter";

    private static Map<String, Map<Class<?>, SmartDirtiesTestsSupport.ClassGroupState>> prevEngineClassOrderStateMap;

    @BeforeAll
    public static void beforeClass() {
        prevEngineClassOrderStateMap = SmartDirtiesTestsSupport.setEngineClassOrderStateMap(null);
        TestEventTracker.startTracking();
    }

    @AfterAll
    public static void afterClass() {
        TestEventTracker.stopTracking();
        SmartDirtiesTestsSupport.setEngineClassOrderStateMap(prevEngineClassOrderStateMap);
    }

    @Test
    public void testSuite() {
        // to avoid confusion of duplicated test execution output
        System.out.println(">>>>>>>>>>>>>>>>>>>>>>>>>>>>>>>>>>>>>>>>>");
        System.out.println(">>>EngineTestKit duplicating the suite>>>");

        var events = EngineTestKit.execute(ENGINE, request()
                .selectors(selectPackage("com.github.seregamorph.testsmartcontext.demo"))
                .build())
            .containerEvents();

        // 20 = 13 ITs + 4 Nested + 2 UTs + 1 suite
        events.assertStatistics(stats -> stats
            .started(20)
            .succeeded(20)
            .finished(20)
            .aborted(0)
            .failed(0));

        assertEquals(List.of(
            SampleDirtiesContextBeforeClassTest.class,
            ExtendWithTest.class,
            NoBaseClass1IntegrationTest.class,
            NoBaseClass2IntegrationTest.class,
            SampleDirtiesContextAfterClassTest.class,
            Integration1MockBeanTest.class,
            Integration1Test.class,
            Integration2SpringJUnitConfigTest.class,
            Integration2Test.class,
            PerClass1IntegrationTest.class,
            PerClass2IntegrationTest.class,
            PerClass1IntegrationTest.NestedPerClassTest.class,
            SampleIntegrationTest.class,
            WebIntegrationTest.class
        ), new ArrayList<>(TestSmartDirtiesTestsHolder.getIntegrationTestClasses(ENGINE)));

        assertTrue(SmartDirtiesTestKitSupport.isFirstClassPerConfig(SampleDirtiesContextBeforeClassTest.class));
        assertFalse(SmartDirtiesTestKitSupport.isFirstClassPerConfig(ExtendWithTest.class));
        assertFalse(SmartDirtiesTestKitSupport.isFirstClassPerConfig(NoBaseClass1IntegrationTest.class));
        assertFalse(SmartDirtiesTestKitSupport.isFirstClassPerConfig(NoBaseClass2IntegrationTest.class));
        assertFalse(SmartDirtiesTestKitSupport.isFirstClassPerConfig(SampleDirtiesContextAfterClassTest.class));
        assertTrue(SmartDirtiesTestKitSupport.isFirstClassPerConfig(Integration1MockBeanTest.class));
        assertTrue(SmartDirtiesTestKitSupport.isFirstClassPerConfig(Integration1Test.class));
        assertFalse(SmartDirtiesTestKitSupport.isFirstClassPerConfig(Integration1Test.NestedTest.class));
        assertFalse(SmartDirtiesTestKitSupport.isFirstClassPerConfig(Integration1Test.NestedTest.DeeplyNestedTest.class));
        assertTrue(SmartDirtiesTestKitSupport.isFirstClassPerConfig(Integration2SpringJUnitConfigTest.class));
        assertFalse(SmartDirtiesTestKitSupport.isFirstClassPerConfig(Integration2Test.class));
        assertFalse(SmartDirtiesTestKitSupport.isFirstClassPerConfig(Integration2Test.NestedTest.class));
        assertTrue(SmartDirtiesTestKitSupport.isFirstClassPerConfig(PerClass1IntegrationTest.class));
        assertTrue(SmartDirtiesTestKitSupport.isFirstClassPerConfig(PerClass1IntegrationTest.NestedPerClassTest.class));
        assertFalse(SmartDirtiesTestKitSupport.isFirstClassPerConfig(PerClass2IntegrationTest.class));
        assertTrue(SmartDirtiesTestKitSupport.isFirstClassPerConfig(SampleIntegrationTest.class));
        assertTrue(SmartDirtiesTestKitSupport.isFirstClassPerConfig(WebIntegrationTest.class));

        assertFalse(SmartDirtiesTestKitSupport.isLastClassPerConfig(SampleDirtiesContextBeforeClassTest.class));
        assertFalse(SmartDirtiesTestKitSupport.isLastClassPerConfig(ExtendWithTest.class));
        assertFalse(SmartDirtiesTestKitSupport.isLastClassPerConfig(NoBaseClass1IntegrationTest.class));
        assertFalse(SmartDirtiesTestKitSupport.isLastClassPerConfig(NoBaseClass2IntegrationTest.class));
        assertTrue(SmartDirtiesTestKitSupport.isLastClassPerConfig(SampleDirtiesContextAfterClassTest.class));
        assertTrue(SmartDirtiesTestKitSupport.isFirstClassPerConfig(Integration1MockBeanTest.class));
        assertFalse(SmartDirtiesTestKitSupport.isLastClassPerConfig(Integration1Test.NestedTest.DeeplyNestedTest.class));
        assertFalse(SmartDirtiesTestKitSupport.isLastClassPerConfig(Integration1Test.NestedTest.class));
        assertTrue(SmartDirtiesTestKitSupport.isLastClassPerConfig(Integration1Test.class));
        assertFalse(SmartDirtiesTestKitSupport.isLastClassPerConfig(Integration2SpringJUnitConfigTest.class));
        assertFalse(SmartDirtiesTestKitSupport.isFirstClassPerConfig(Integration2Test.NestedTest.class));
        assertTrue(SmartDirtiesTestKitSupport.isLastClassPerConfig(Integration2Test.class));
        assertFalse(SmartDirtiesTestKitSupport.isLastClassPerConfig(PerClass1IntegrationTest.class));
        assertTrue(SmartDirtiesTestKitSupport.isLastClassPerConfig(PerClass1IntegrationTest.NestedPerClassTest.class));
        assertTrue(SmartDirtiesTestKitSupport.isLastClassPerConfig(PerClass2IntegrationTest.class));
        assertTrue(SmartDirtiesTestKitSupport.isLastClassPerConfig(SampleIntegrationTest.class));
        assertTrue(SmartDirtiesTestKitSupport.isLastClassPerConfig(WebIntegrationTest.class));

        TestEventTracker.assertConsumedEvent("Started SmartDirtiesJupiterTestsSorterTest.shouldSortMostlyAlphabeticallyAndGroupSameConfigurations");
        TestEventTracker.assertConsumedEvent("Finished SmartDirtiesJupiterTestsSorterTest.shouldSortMostlyAlphabeticallyAndGroupSameConfigurations");
        TestEventTracker.assertConsumedEvent("Running com.github.seregamorph.testsmartcontext.demo.Unit1Test.test");
        TestEventTracker.assertConsumedEvent("Creating context for com.github.seregamorph.testsmartcontext.demo.SampleDirtiesContextBeforeClassTest");
        TestEventTracker.assertConsumedEvent("Created context for com.github.seregamorph.testsmartcontext.demo.SampleDirtiesContextBeforeClassTest");
        TestEventTracker.assertConsumedEvent("Running SampleDirtiesContextBeforeClassTest.test");
        TestEventTracker.assertConsumedEvent("AfterAll SampleDirtiesContextBeforeClassTest");
        TestEventTracker.assertConsumedEvent("Running ExtendWithTest.test");
        TestEventTracker.assertConsumedEvent("AfterAll ExtendWithTest");
        TestEventTracker.assertConsumedEvent("Running NoBaseClass1IntegrationTest.test");
        TestEventTracker.assertConsumedEvent("AfterAll NoBaseClass1IntegrationTest");
        TestEventTracker.assertConsumedEvent("Running NoBaseClass2IntegrationTest.test");
        TestEventTracker.assertConsumedEvent("AfterAll NoBaseClass2IntegrationTest");
        TestEventTracker.assertConsumedEvent("Running SampleDirtiesContextAfterClassTest.test");
        TestEventTracker.assertConsumedEvent("AfterAll SampleDirtiesContextAfterClassTest");
        TestEventTracker.assertConsumedEvent("Destroying context for com.github.seregamorph.testsmartcontext.demo.SampleDirtiesContextAfterClassTest");
        TestEventTracker.assertConsumedEvent("Creating context for com.github.seregamorph.testsmartcontext.demo.Integration1MockBeanTest");
        TestEventTracker.assertConsumedEvent("Created context for com.github.seregamorph.testsmartcontext.demo.Integration1MockBeanTest");
        TestEventTracker.assertConsumedEvent("Running Integration1MockBeanTest.test");
        TestEventTracker.assertConsumedEvent("Auto-destroying context for com.github.seregamorph.testsmartcontext.demo.Integration1MockBeanTest");
        TestEventTracker.assertConsumedEvent("Creating context for com.github.seregamorph.testsmartcontext.demo.Integration1Test");
        TestEventTracker.assertConsumedEvent("Created context for com.github.seregamorph.testsmartcontext.demo.Integration1Test");
        TestEventTracker.assertConsumedEvent("Running Integration1Test.test");
        TestEventTracker.assertConsumedEvent("Auto-destroying context for com.github.seregamorph.testsmartcontext.demo.Integration1Test");
        TestEventTracker.assertConsumedEvent("Creating context for com.github.seregamorph.testsmartcontext.demo.Integration2SpringJUnitConfigTest");
        TestEventTracker.assertConsumedEvent("Created context for com.github.seregamorph.testsmartcontext.demo.Integration2SpringJUnitConfigTest");
        TestEventTracker.assertConsumedEvent("Running Integration2SpringJUnitConfigTest.test");
        TestEventTracker.assertConsumedEvent("Running Integration2Test.test");
        TestEventTracker.assertConsumedEvent("Running NestedTest.test");
        TestEventTracker.assertConsumedEvent("Auto-destroying context for com.github.seregamorph.testsmartcontext.demo.Integration2Test");
        TestEventTracker.assertConsumedEvent("Creating context for com.github.seregamorph.testsmartcontext.demo.PerClass1IntegrationTest");
        TestEventTracker.assertConsumedEvent("Created context for com.github.seregamorph.testsmartcontext.demo.PerClass1IntegrationTest");
        TestEventTracker.assertConsumedEvent("BeforeAll PerClass1IntegrationTest default");
        TestEventTracker.assertConsumedEvent("Running PerClass1IntegrationTest.test");
        TestEventTracker.assertConsumedEvent("Creating context for com.github.seregamorph.testsmartcontext.demo.PerClass1IntegrationTest$NestedPerClassTest");
        TestEventTracker.assertConsumedEvent("Created context for com.github.seregamorph.testsmartcontext.demo.PerClass1IntegrationTest$NestedPerClassTest");
        TestEventTracker.assertConsumedEvent("BeforeAll NestedPerClassTest nested");
        TestEventTracker.assertConsumedEvent("Running NestedPerClassTest.nested");
        TestEventTracker.assertConsumedEvent("AfterAll NestedPerClassTest nested");
        TestEventTracker.assertConsumedEvent("Auto-destroying context for com.github.seregamorph.testsmartcontext.demo.PerClass1IntegrationTest$NestedPerClassTest");
        TestEventTracker.assertConsumedEvent("AfterAll PerClass1IntegrationTest default");
        TestEventTracker.assertConsumedEvent("BeforeAll PerClass2IntegrationTest default");
        TestEventTracker.assertConsumedEvent("Running PerClass2IntegrationTest.test");
        TestEventTracker.assertConsumedEvent("AfterAll PerClass2IntegrationTest default");
        TestEventTracker.assertConsumedEvent("Auto-destroying context for com.github.seregamorph.testsmartcontext.demo.PerClass2IntegrationTest");
        TestEventTracker.assertConsumedEvent("Creating context for com.github.seregamorph.testsmartcontext.demo.SampleIntegrationTest");
        TestEventTracker.assertConsumedEvent("Created context for com.github.seregamorph.testsmartcontext.demo.SampleIntegrationTest");
        TestEventTracker.assertConsumedEvent("Auto-destroying context for com.github.seregamorph.testsmartcontext.demo.SampleIntegrationTest");
        TestEventTracker.assertConsumedEvent("Creating context for com.github.seregamorph.testsmartcontext.demo.WebIntegrationTest");
        TestEventTracker.assertConsumedEvent("Created context for com.github.seregamorph.testsmartcontext.demo.WebIntegrationTest");
        TestEventTracker.assertConsumedEvent("Auto-destroying context for com.github.seregamorph.testsmartcontext.demo.WebIntegrationTest");
        TestEventTracker.assertEmpty();

        System.out.println("<<<EngineTestKit duplicating the suite<<<");
        System.out.println("<<<<<<<<<<<<<<<<<<<<<<<<<<<<<<<<<<<<<<<<<<");
    }
}
