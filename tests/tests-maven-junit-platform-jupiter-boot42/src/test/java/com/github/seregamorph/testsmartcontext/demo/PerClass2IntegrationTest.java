package com.github.seregamorph.testsmartcontext.demo;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.github.seregamorph.testsmartcontext.testkit.TestEventTracker;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;

/**
 * Reuses the context of {@link PerClass1IntegrationTest} and closes it.
 */
@SpringJUnitConfig(PerClass1IntegrationTest.Configuration.class)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class PerClass2IntegrationTest {

    @Autowired
    private SampleService sampleService;

    @BeforeAll
    public void beforeAll() {
        TestEventTracker.trackEvent("BeforeAll PerClass2IntegrationTest " + sampleService.getValue());
    }

    @Test
    public void test() {
        assertEquals("default", sampleService.getValue());
        TestEventTracker.trackEvent("Running PerClass2IntegrationTest.test");
    }

    @AfterAll
    public void afterAll() {
        TestEventTracker.trackEvent("AfterAll PerClass2IntegrationTest " + sampleService.getValue());
    }
}
