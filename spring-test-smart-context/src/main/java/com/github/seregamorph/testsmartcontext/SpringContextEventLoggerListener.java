package com.github.seregamorph.testsmartcontext;

import java.util.Locale;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationContext;
import org.springframework.context.ApplicationListener;
import org.springframework.context.event.ApplicationContextEvent;
import org.springframework.context.event.ContextClosedEvent;
import org.springframework.context.event.ContextRefreshedEvent;
import org.springframework.lang.Nullable;

/**
 * Helper bean that logs spring bootstrap and shutdown events.
 *
 * @author Sergey Chernov
 * @see SmartDirtiesContextTestExecutionListener
 */
public class SpringContextEventLoggerListener implements ApplicationListener<ApplicationContextEvent> {

    private static final Logger logger = LoggerFactory.getLogger(SpringContextEventLoggerListener.class);

    private final long createdNanos = System.nanoTime();

    // the test class which triggered the context creation, reset after the context is refreshed
    @Nullable
    private Class<?> creationTestClass = CurrentTestContext.getCurrentTestClass();

    // child contexts publish their events to the listeners of the parent as well
    @Nullable
    private ApplicationContext ownContext;

    public SpringContextEventLoggerListener() {
        onCreated();
    }

    protected void onCreated() {
        String currentTestClassName = CurrentTestContext.getCurrentTestClassName();
        // See SpringContextEventLoggerListenerCustomizerFactory, the currentTestClassName should not be null
        logger.info("Creating context for {}", currentTestClassName);
    }

    void setOwnContext(ApplicationContext ownContext) {
        this.ownContext = ownContext;
    }

    @Override
    public void onApplicationEvent(ApplicationContextEvent event) {
        if (event instanceof ContextRefreshedEvent) {
            onCreationRefreshedEvent((ContextRefreshedEvent) event);
        } else if (event instanceof ContextClosedEvent) {
            onContextClosedEvent((ContextClosedEvent) event);
        }
    }

    private void onCreationRefreshedEvent(ContextRefreshedEvent event) {
        // a child context started by a lifecycle bean is refreshed earlier than the context of this listener
        Class<?> testClass = creationTestClass;
        if (event.getApplicationContext() == ownContext) {
            creationTestClass = null;
        }
        if (testClass == null) {
            onContextRefreshedEvent(event);
            return;
        }
        CurrentTestContext.pushCurrentTestClass(testClass);
        try {
            onContextRefreshedEvent(event);
        } finally {
            CurrentTestContext.popCurrentTestClass();
        }
    }

    protected void onContextRefreshedEvent(ContextRefreshedEvent event) {
        long nowNanos = System.nanoTime();
        String contextInitFormatted = formatNanos(nowNanos - createdNanos);
        boolean isChild = event.getApplicationContext().getParent() != null;
        logger.info("Created {} in {} for {}",
            isChild ? "child context" : "context", contextInitFormatted, CurrentTestContext.getCurrentTestClassName());
    }

    protected void onContextClosedEvent(ContextClosedEvent event) {
        String testClassIdentifier = CurrentTestContext.getCurrentTestClassName();
        boolean isChild = event.getApplicationContext().getParent() != null;
        if (testClassIdentifier == null) {
            // system shutdown hook
            logger.info("Destroying {}", isChild ? "child context" : "context");
        } else {
            // triggered via SmartDirtiesContextTestExecutionListener or spring DirtiesContextTestExecutionListener
            logger.info("Destroying {} for {}", isChild ? "child context" : "context", testClassIdentifier);
        }
    }

    protected boolean isCurrentAutoClosingContext() {
        return SmartDirtiesContextTestExecutionListener.isCurrentAutoClosingContext();
    }

    static String formatNanos(long timeNanos) {
        long millis = TimeUnit.NANOSECONDS.toMillis(timeNanos);
        return String.format(Locale.ROOT, "%.3f", millis / 1000.0d) + "s";
    }
}
