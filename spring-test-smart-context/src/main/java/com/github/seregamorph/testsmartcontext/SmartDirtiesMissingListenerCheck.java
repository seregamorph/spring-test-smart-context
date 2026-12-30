package com.github.seregamorph.testsmartcontext;

import static java.util.Objects.requireNonNull;

import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Reports integration test classes without {@link SmartDirtiesContextTestExecutionListener}. Such a class never reports
 * its completion, so the context is not closed after the last class of its group.
 * <p>
 * It's a warning by default. The system property {@value #POLICY_PROPERTY} with value {@code FAIL} makes it an error.
 */
final class SmartDirtiesMissingListenerCheck {

    static final String POLICY_PROPERTY = "testsmartcontext.missingSmartDirtiesContextListenerPolicy";

    private static final Logger logger = LoggerFactory.getLogger(SmartDirtiesMissingListenerCheck.class);

    enum Policy {
        WARN,
        FAIL;

        /**
         * A typo in the setting must not break the test run, so an unknown value is reported and handled as WARN.
         */
        static Policy parse(String value) {
            String name = requireNonNull(value, "value must not be null").trim().toUpperCase(Locale.ROOT);
            if (name.isEmpty()) {
                return WARN;
            }
            for (Policy policy : values()) {
                if (policy.name().equals(name)) {
                    return policy;
                }
            }
            logger.warn("Unknown value '{}' of {}, using {}. Supported values: {}, {}",
                value, POLICY_PROPERTY, WARN, WARN, FAIL);
            return WARN;
        }
    }

    static void ensureEmpty(List<Class<?>> itClassesMissingListener) {
        Policy policy = Policy.parse(System.getProperty(POLICY_PROPERTY, ""));
        if (itClassesMissingListener.isEmpty()) {
            return;
        }
        String message = createMessage(itClassesMissingListener);
        if (policy == Policy.FAIL) {
            throw new IllegalStateException(message);
        }
        logger.warn(message);
    }

    private static String createMessage(List<Class<?>> missingListenerClasses) {
        return "SmartDirtiesContextTestExecutionListener is missing in " + missingListenerClasses.size()
            + " integration test class(es), so the Spring contexts they use are not closed early:\n"
            + missingListenerClasses.stream().map(Class::getName).collect(Collectors.joining("\n"))
            + "\nTo fix it, add SmartDirtiesContextTestExecutionListener.class to the listeners of the existing "
            + "@TestExecutionListeners, or declare on the class or its base class:\n"
            + "@TestExecutionListeners(listeners = SmartDirtiesContextTestExecutionListener.class, "
            + "mergeMode = TestExecutionListeners.MergeMode.MERGE_WITH_DEFAULTS)";
    }

    private SmartDirtiesMissingListenerCheck() {
    }
}
