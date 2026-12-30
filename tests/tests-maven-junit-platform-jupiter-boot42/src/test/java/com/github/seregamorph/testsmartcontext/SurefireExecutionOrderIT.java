package com.github.seregamorph.testsmartcontext;

import static org.junit.jupiter.api.Assertions.assertEquals;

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
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.List;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

/**
 * Verifies the real execution order of the Maven Surefire run (which in 3.6+ discovers the suite twice, see
 * <a href="https://github.com/seregamorph/spring-test-smart-context/issues/89">#89</a>). Runs in the
 * {@code integration-test} phase, after Surefire has recorded the order via {@link ExecutionOrderRecorder}.
 */
class SurefireExecutionOrderIT {

    @Test
    void shouldExecuteIntegrationTestsGroupedByConfiguration() throws IOException {
        String file = System.getProperty("execution.order.verify.file");
        List<String> expected = List.of(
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
            SampleIntegrationTest.class,
            WebIntegrationTest.class
        ).stream().map(Class::getName).collect(Collectors.toList());

        List<String> actual = Files.readAllLines(Paths.get(file)).stream()
            .filter(expected::contains)
            .collect(Collectors.toList());

        assertEquals(expected, actual, "Surefire executed integration tests not in the smart-dirties order");
    }
}
