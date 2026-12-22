package com.github.seregamorph.testsmartcontext;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import org.junit.platform.engine.support.descriptor.ClassSource;
import org.junit.platform.launcher.TestExecutionListener;
import org.junit.platform.launcher.TestIdentifier;
import org.junit.platform.launcher.TestPlan;

/**
 * Records the order in which Maven Surefire actually starts top-level test classes (as opposed to
 * {@code EngineTestKit}, which does not reproduce Surefire's discovery). Active only when the
 * {@value #FILE_PROPERTY} system property is set (configured for Surefire in the pom), the result is verified by
 * {@link SurefireExecutionOrderIT} after the Surefire run.
 */
public class ExecutionOrderRecorder implements TestExecutionListener {

    static final String FILE_PROPERTY = "execution.order.file";

    private final Path file;

    public ExecutionOrderRecorder() {
        String path = System.getProperty(FILE_PROPERTY);
        this.file = path == null ? null : Paths.get(path);
    }

    @Override
    public void testPlanExecutionStarted(TestPlan testPlan) {
        if (file != null) {
            try {
                Files.createDirectories(file.getParent());
                Files.write(file, new byte[0]);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
    }

    @Override
    public void executionStarted(TestIdentifier testIdentifier) {
        if (file == null || !testIdentifier.isContainer()) {
            return;
        }
        testIdentifier.getSource().filter(ClassSource.class::isInstance).map(ClassSource.class::cast)
            .map(ClassSource::getClassName)
            .filter(name -> name.indexOf('$') < 0)
            .ifPresent(name -> {
                try {
                    Files.write(file, (name + "\n").getBytes(StandardCharsets.UTF_8),
                        StandardOpenOption.CREATE, StandardOpenOption.APPEND);
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
            });
    }
}
