package com.github.seregamorph.testsmartcontext;

import static com.github.seregamorph.testsmartcontext.SmartDirtiesMissingListenerCheck.POLICY_PROPERTY;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.github.seregamorph.testsmartcontext.testng.AbstractTestNGSpringIntegrationTest;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.util.Map;
import java.util.regex.Pattern;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.TestContextManager;
import org.springframework.test.context.TestExecutionListeners;
import org.springframework.test.context.support.DependencyInjectionTestExecutionListener;
import org.springframework.test.context.testng.AbstractTestNGSpringContextTests;
import org.testng.TestNG;

class SmartDirtiesMissingListenerCheckTestngTest {

    private Map<String, Map<Class<?>, SmartDirtiesTestsSupport.ClassGroupState>> prevEngineClassOrderStateMap;

    @BeforeEach
    void reset() {
        prevEngineClassOrderStateMap = SmartDirtiesTestsSupport.setEngineClassOrderStateMap(null);
    }

    @AfterEach
    void restore() {
        System.clearProperty(POLICY_PROPERTY);
        new TestContextManager(SmartDirtiesNg.class).getTestContext().markApplicationContextDirty(null);
        SmartDirtiesTestsSupport.setEngineClassOrderStateMap(prevEngineClassOrderStateMap);
    }

    @Test
    void classWithSeveralMethodsIsReportedOnce() {
        String log = run(SmartDirtiesNg.class, ReplacedListenersNg.class);
        assertTrue(log.contains("SmartDirtiesContextTestExecutionListener is missing in 1 integration"), log);
        String line = "(?m)^" + Pattern.quote(ReplacedListenersNg.class.getName()) + "$";
        assertEquals(2, log.split(line, -1).length, "Must be listed exactly once in " + log);
    }

    @Test
    void classesWithTheListenerAreNotReported() {
        String log = run(SmartDirtiesNg.class, SmartDirtiesTooNg.class);
        assertFalse(log.contains("SmartDirtiesContextTestExecutionListener is missing"), log);
    }

    @Test
    void failPolicyFailsTheSuite() {
        System.setProperty(POLICY_PROPERTY, "FAIL");
        IllegalStateException e = assertThrows(IllegalStateException.class,
            () -> run(SmartDirtiesNg.class, ReplacedListenersNg.class));
        assertTrue(e.getMessage().contains(ReplacedListenersNg.class.getName()), e.getMessage());
    }

    private static String run(Class<?>... testClasses) {
        TestNG testNG = new TestNG(false);
        testNG.setVerbose(0);
        testNG.setTestClasses(testClasses);
        // slf4j-simple logs to System.err
        PrintStream prevErr = System.err;
        ByteArrayOutputStream err = new ByteArrayOutputStream();
        System.setErr(new PrintStream(err, true));
        try {
            testNG.run();
        } finally {
            System.setErr(prevErr);
        }
        String log = err.toString().replace("\r\n", "\n");
        assertFalse(testNG.hasFailure(), log);
        return log;
    }

    @Configuration
    static class Config {
    }

    // inheritListeners = false, as the listeners of the base class depend on the version of Spring
    @ContextConfiguration(classes = Config.class)
    @TestExecutionListeners(listeners = DependencyInjectionTestExecutionListener.class, inheritListeners = false)
    public static class ReplacedListenersNg extends AbstractTestNGSpringContextTests {

        @org.testng.annotations.Test
        public void first() {
            assertEquals(1, applicationContext.getBeansOfType(Config.class).size());
        }

        @org.testng.annotations.Test
        public void second() {
            assertEquals(1, applicationContext.getBeansOfType(Config.class).size());
        }
    }

    @ContextConfiguration(classes = Config.class)
    public static class SmartDirtiesNg extends AbstractTestNGSpringIntegrationTest {

        @org.testng.annotations.Test
        public void test() {
            assertEquals(1, applicationContext.getBeansOfType(Config.class).size());
        }
    }

    @ContextConfiguration(classes = Config.class)
    public static class SmartDirtiesTooNg extends AbstractTestNGSpringIntegrationTest {

        @org.testng.annotations.Test
        public void test() {
            assertEquals(1, applicationContext.getBeansOfType(Config.class).size());
        }
    }
}
