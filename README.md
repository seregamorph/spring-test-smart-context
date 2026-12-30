[![Maven Central Version](https://img.shields.io/maven-central/v/com.github.seregamorph/spring-test-smart-context?style=flat-square)](https://central.sonatype.com/artifact/com.github.seregamorph/spring-test-smart-context/overview)
[![License](https://img.shields.io/badge/License-Apache%202.0-blue.svg)](LICENSE)

## Improving Spring Boot Test efficiency

### Problem statement
Spring test framework creates an application context according to test class configuration.
The context is cached and reused for all subsequent tests. If there is an existing context
with the same configuration, it will be reused. Otherwise, the new context will be created.
This is a very efficient and flexible approach, but it has a drawback: eventually this may
lead to out of memory errors if the number of unique configurations is too high and context
has a lot of heavyweight beans like TestContainers. In many cases simple static bean 
definition can help, but this project suggests another approach: reordering test classes
and eager context cleanup.

Consider a sample test suite of 8 classes that use 4 different configurations, classes that have the same configuration
are marked with the same colour:

<img src="doc/sample-test-suite.png" alt="Sample test suite" width="700"/>

In a large test suites as well as in shared CI/CD environments with lots of test pipelines
working simultaneously this may eventually lead to out of memory errors
in Java process or Docker host.

### Proposed solution
It's recommended to use statically-defined TestContainers beans, optimize reusing same configuration between tests 
e.g. via common test super-classes.
But additionally this library makes two optimizations:
* test class execution is reordered to group tests with the same context configuration so they
can be executed sequentially
* the order of tests is known, so if current test class is last per current configuration, the spring context
will be automatically closed (it's called `Smart DirtiesContext`) and the beans will be disposed releasing resources

As a result, in a suite of a single module there will always be not more than 1 active spring contexts:

<img src="doc/reorder-and-smart-dirties-context.png" alt="Reordered suite with smart DirtiesContext" width="700"/>

This chart is done via calculating the number of active docker containers while executing a suite of 120 integration
test classes that actively uses TestContainers for databases (several datasources simultaneously) and other services
(as spring-managed `Bean`s):

<img src="doc/active-docker-containers.png" alt="Number of active docker containers" width="700"/>

As shown on the chart, the suite just fails with OOM without the optimization.
As an advantage, the total test execution time will also become less, because resource consumption (especially memory)
will be reduced, hence tests are executed faster.

### References
* This idea was submitted to the Spring Framework team as a feature request: [spring-framework#32289](https://github.com/spring-projects/spring-framework/issues/32289)
* Public presentation at Spring I/O: [recording](https://www.youtube.com/watch?v=7jMIipe2AJI) [slides](https://miro.com/app/board/uXjVN3KJeCI=/?share_link_id=309027962805)
* Public presentation with AtomicJar (TestContainers creators): [recording](https://www.youtube.com/watch?v=_Vci_5nr8R0)

### Limitations
Multi-threaded (per module) test execution is now supported since version `1.0`, but in this case the number of 
active spring contexts is not more than number of threads.
Also there can be more than 1 active contexts in case when JUnit
[Nested](https://docs.junit.org/6.1.3/writing-tests/nested-tests.html) test classes declare
their own context configurations.

### Supported versions
`Java` 8+ (`Java` 17+ for spring-boot 3.x projects)

`Spring Boot` 2.4+, 3.x, 4.x as well as bare Spring framework

Supported test frameworks:
* `JUnit 4` (via JUnit [junit-vintage-engine](https://junit.org/junit5/docs/current/user-guide/#migrating-from-junit4-running)) removed; for JUnit 4 support use old `0.15` version
* `JUnit 5/6 Jupiter`
* `TestNG` (both bare TestNG and via JUnit platform [testng-engine](https://github.com/junit-team/testng-engine))
* `Kotest`

Known test execution caching solutions correctly support changed behaviour.

### How to use
Add maven dependency (available in maven central):
```xml
<dependency>
    <groupId>com.github.seregamorph</groupId>
    <artifactId>spring-test-smart-context</artifactId>
    <version>1.6</version>
    <scope>test</scope>
</dependency>
```
Or Gradle dependency:
```groovy
testImplementation("com.github.seregamorph:spring-test-smart-context:1.6")
```
Then remove usages of standard `@DirtiesContext` annotation in your project on root test classes
to use smart auto-close context implemented by this library instead. Keep the annotations for tests that really 
"dirty" context changing the shared context state in a way that may lead to conflicts with other tests.

Also it's recommended to configure `"INFO"` level for `com.github.seregamorph.testsmartcontext` logger.

Integration test classes without `SmartDirtiesContextTestExecutionListener` are logged as a warning, because their
contexts are not closed early. It usually happens when `@TestExecutionListeners` replaces the default listeners. To fail
the test run instead, set the system property
`-Dtestsmartcontext.missingSmartDirtiesContextListenerPolicy=FAIL` (default is `WARN`).

Limitations of this check:
* A run with a single test class is usually not checked, because there is nothing to reorder. With Maven Surefire
  `reuseForks=false` this applies to each fork.
* `FAIL` is not reliable with JUnit Jupiter before 5.13, which only logs exceptions of the class orderer. There the run
  fails only if at least one executed class has the listener.

### How it works

<details>
  <summary>JUnit 5/6 Jupiter</summary>

Add the library dependency in test scope, it will automatically setup
[SmartDirtiesClassOrderer](spring-test-smart-context/src/main/java/com/github/seregamorph/testsmartcontext/jupiter/SmartDirtiesClassOrderer.java)
which will reorder test classes before execution and prepare the list of last test class per context configuration.
Then this test execution listener
[SmartDirtiesContextTestExecutionListener](spring-test-smart-context/src/main/java/com/github/seregamorph/testsmartcontext/SmartDirtiesContextTestExecutionListener.java)
will be auto-discovered via [spring.factories](spring-test-smart-context/src/main/resources/META-INF/spring.factories).
Alternatively it can be defined explicitly
```java
@TestExecutionListeners(listeners = {
        SmartDirtiesContextTestExecutionListener.class
}, mergeMode = TestExecutionListeners.MergeMode.MERGE_WITH_DEFAULTS)
```
or even inherited from
[AbstractJUnitSpringIntegrationTest](spring-test-smart-context/src/main/java/com/github/seregamorph/testsmartcontext/jupiter/AbstractJUnitSpringIntegrationTest.java)
</details>

<details>
  <summary>TestNG</summary>

Add the library dependency in test scope, it will automatically setup
[SmartDirtiesSuiteListener](spring-test-smart-context/src/main/java/com/github/seregamorph/testsmartcontext/testng/SmartDirtiesSuiteListener.java)
which will reorder test classes before execution and prepare the list of last test class per context configuration.
The integration test classes should add
[SmartDirtiesContextTestExecutionListener](spring-test-smart-context/src/main/java/com/github/seregamorph/testsmartcontext/SmartDirtiesContextTestExecutionListener.java)
```java
@TestExecutionListeners(listeners = {
        SmartDirtiesContextTestExecutionListener.class
}, mergeMode = TestExecutionListeners.MergeMode.MERGE_WITH_DEFAULTS)
```
Note: the annotation is inherited, so it makes sense to annotate the base test class or use
[AbstractTestNGSpringIntegrationTest](spring-test-smart-context/src/main/java/com/github/seregamorph/testsmartcontext/testng/AbstractTestNGSpringIntegrationTest.java)
parent.
</details>

<details>
  <summary>Kotest</summary>

Add the library dependency in test scope, it will automatically setup
[SmartDirtiesSpecExecutionOrderExtension](spring-test-smart-context/src/main/kotlin/com/github/seregamorph/testsmartcontext/kotest/SmartDirtiesSpecExecutionOrderExtension.kt)
which relies on enabled Kotest autoscan. It reorders Spec classes before execution and prepares the list of test class per context configuration.
</details>

<details>
  <summary>JUnit 4</summary>

Note: support of JUnit 4 is removed in version 1.0.
In case you need it, check the 0.15 [README](https://github.com/seregamorph/spring-test-smart-context/blob/v0.15/README.md).
</details>

### Known projects using library
<img src="doc/miro-logo.png" alt="Miro" width="120"/>

[Miro](https://miro.com/) is using this approach to optimize huge integration test suites and it saved a lot of resource
for CI/CD pipelines.

### Related projects
The [Spring Test Timeline](https://github.com/seregamorph/spring-test-timeline) generates a timeline report
which gives insights on how many separate spring contexts are created, which of them are closed early or at the
JVM EoL, CPU/heap consumption, number of threads and Docker containers.

The [Spring Test Profiler](https://github.com/PragmaTech-GmbH/spring-test-profiler) is a Spring Test utility that
provides visualization and insights for Spring Test execution, with a focus on Spring context caching. 
It helps you identify optimization opportunities in your Spring Test suite to speed up your builds.
This project is not alternative, but can be complementary to spring-test-smart-context library.
