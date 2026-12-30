package com.github.seregamorph.testsmartcontext.demo;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.github.seregamorph.testsmartcontext.testkit.TestEventTracker;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;

/**
 * With {@link TestInstance.Lifecycle#PER_CLASS} the context is created together with the test instance, before the
 * {@code beforeTestClass} callback of the Spring listeners.
 */
@SpringJUnitConfig(PerClass1IntegrationTest.Configuration.class)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class PerClass1IntegrationTest {

    @Autowired
    private SampleService sampleService;

    @BeforeAll
    public void beforeAll() {
        TestEventTracker.trackEvent("BeforeAll PerClass1IntegrationTest " + sampleService.getValue());
    }

    @Test
    public void test() {
        assertEquals("default", sampleService.getValue());
        TestEventTracker.trackEvent("Running PerClass1IntegrationTest.test");
    }

    @AfterAll
    public void afterAll() {
        TestEventTracker.trackEvent("AfterAll PerClass1IntegrationTest " + sampleService.getValue());
    }

    /**
     * Extends the configuration of the enclosing class, hence has own context, which is created while the enclosing
     * class is the current one.
     */
    @Nested
    @SpringJUnitConfig(NestedConfiguration.class)
    @TestInstance(TestInstance.Lifecycle.PER_CLASS)
    public class NestedPerClassTest {

        @Autowired
        private NestedBean nestedBean;

        @BeforeAll
        public void beforeAll() {
            TestEventTracker.trackEvent("BeforeAll NestedPerClassTest " + nestedBean.getValue());
        }

        @Test
        public void nested() {
            assertEquals("nested", nestedBean.getValue());
            TestEventTracker.trackEvent("Running NestedPerClassTest.nested");
        }

        @AfterAll
        public void afterAll() {
            TestEventTracker.trackEvent("AfterAll NestedPerClassTest " + nestedBean.getValue());
        }
    }

    @Import({
        SampleBean.class,
        SampleService.class
    })
    public static class Configuration {

    }

    @Import(NestedBean.class)
    public static class NestedConfiguration {

    }

    public static class NestedBean {

        public String getValue() {
            return "nested";
        }
    }
}
