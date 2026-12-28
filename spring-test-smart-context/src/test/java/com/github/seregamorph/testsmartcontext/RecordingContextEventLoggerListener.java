package com.github.seregamorph.testsmartcontext;

import java.util.ArrayList;
import java.util.List;
import org.springframework.context.event.ContextRefreshedEvent;

/**
 * Registered via META-INF/services, records current test class names on context creation.
 */
public class RecordingContextEventLoggerListener extends SpringContextEventLoggerListener {

    static final List<String> events = new ArrayList<>();

    @Override
    protected void onCreated() {
        super.onCreated();
        events.add("Creating " + CurrentTestContext.getCurrentTestClassName());
    }

    @Override
    protected void onContextRefreshedEvent(ContextRefreshedEvent event) {
        super.onContextRefreshedEvent(event);
        events.add("Created " + CurrentTestContext.getCurrentTestClassName());
    }
}
