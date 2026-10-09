# The TCK drives the plan: two issues, the official TCK on every commit, and a new M3.5

*Part 5 of the [Erasmus making-of series](../../MAKING-OF.md). Continues from
[part 4](04-cascading-and-groups.md), where M3 finished: `@Valid` cascading with cycle
detection, groups, group inheritance and `@GroupSequence`, composing with M2's composed
constraints — 88 tests, all green. That post's "What's next" said M4. This one explains why
it isn't.*

M3 was merged, and before starting M4 I asked Claude for three other things: the two issues
Yann had opened on Erasmus, and a change of plan for the TCK. In my words:

> next step will not be m4 but 3 things:
> - tackling the 2 issues
> - talking about changing the plan: I would like the tck to be run milestone by milestone,
>   commit by commit … almost in the tdd way. if it is possible, start doing the tck on the
>   existing.

The first issue, [#15](https://codefloe.com/Vidocq/erasmus/issues/15), asked to move Erasmus
onto 0.4.0-SNAPSHOT, the dev line the rest of the stack had been on since September. I did it
first, in one commit. While this branch was in review, Yann merged the very same change on
`main` (`579891c`, the same thirteen files, line for line), so rebasing the branch dropped
mine, and this post has no section for it.

The second, [#16](https://codefloe.com/Vidocq/erasmus/issues/16), looked like housekeeping
too. It was not: it turned out to be the reason the TCK could not have run at all.

How to read this post: like part 4, **each section below is one commit** of the branch,
titled the same way, so `git log --oneline` reads as this post's table of contents. Every
section opens with the files worth having open, and on the run that failed before the
commit; it closes on the same run, passing.

## Erasmus was invisible on a class path

*Commit `fix: register ErasmusValidationProvider on the class path`. Files to open:
[`ClassPathBootstrapTest.java`](../../erasmus-core/src/test/java/io/vidocq/erasmus/core/internal/ClassPathBootstrapTest.java),
[`erasmus-core/pom.xml`](../../erasmus-core/pom.xml) (the new `<build>` section),
[`module-info.java`](../../erasmus-core/src/main/java/module-info.java), and the new
one-line file
[`META-INF/services/jakarta.validation.spi.ValidationProvider`](../../erasmus-core/src/main/resources/META-INF/services/jakarta.validation.spi.ValidationProvider).*

**Goal.** Issue #16 is one of a batch. Yann first opened an issue on the *workspace*
repository, not on Erasmus —
[vidocq-workspace#15](https://codefloe.com/Vidocq/vidocq-workspace/issues/15), *"Portability
without Vauban: prove every brick on Weld and OpenLiberty"*. It audits every Vidocq brick
against one design principle: each must also work without Vauban, inside Weld or an
application server such as OpenLiberty. It decides how to prove it (an `*-it-openliberty` and
an `*-it-weld` module per brick, behind a Maven profile), and opens one ticket per brick.
Erasmus's ticket is #16:

> `ErasmusValidationProvider` is registered only through `provides ValidationProvider` in
> `erasmus-core/src/main/java/module-info.java:32`. There is no
> `META-INF/services/jakarta.validation.spi.ValidationProvider` file. On a class path,
> `Validation.buildDefaultValidatorFactory()` does not find Erasmus and fails with
> `NoProviderFoundException`, or picks another provider.

That is more than a portability nicety: the spec requires the file, in so many words —
[Jakarta Bean Validation 3.1, §6.5.4.2 *ValidationProvider*](https://jakarta.ee/specifications/bean-validation/3.1/jakarta-validation-spec-3.1#validationapi-bootstrapping-validationprovider-provider):

> Every Jakarta Validation provider must provide a `ValidationProvider` implementation
> containing a public no-arg constructor and add the corresponding
> `META-INF/services/jakarta.validation.spi.ValidationProvider` file descriptor in one of its
> jars.

Put plainly: until this commit, **Erasmus only worked for applications built with Java
modules**. An application that puts `erasmus-core` on its *module path*, as a named module,
finds it through the `provides` clause. Every other application puts it on the *class path* —
a plain Java application, a WAR in an application server, a Weld SE application, the
official TCK — and found nothing. Vauban has nothing to do with it: Erasmus does not depend
on Vauban at all. The workspace issue audits whether every brick works without Vauban; for Erasmus,
what that audit found is this narrower gap — it worked on the module path only.

Our 88 tests never saw the problem, and the reason is where they run. Here is the same call,
`Validation.buildDefaultValidatorFactory()`, followed down to the `ServiceLoader` that looks
for providers, in the two places Erasmus can live:

```
on the module path — erasmus-core's own 88 tests
  Validation.buildDefaultValidatorFactory()
    ServiceLoader.load(ValidationProvider.class)
      module io.vidocq.erasmus.core
        provides ValidationProvider with ErasmusValidationProvider   -> found
  -> ErasmusValidatorFactory

on a class path — the TCK, Weld, OpenLiberty
  Validation.buildDefaultValidatorFactory()
    ServiceLoader.load(ValidationProvider.class)
      erasmus-core.jar is a plain jar: module-info.class is ignored
      META-INF/services/jakarta.validation.spi.ValidationProvider     -> absent
  -> NoProviderFoundException
```

So the new test has to reproduce the second case, and that takes two things.

First, it must run on the class path, while every other test of `erasmus-core` runs on the
module path — that is the first walk above, and it would find Erasmus through `provides` even
with no services file, proving nothing. So the test gets a surefire execution of its own,
with the module path switched off, and the default execution excludes it:

```xml
<execution>
    <id>class-path-bootstrap</id>
    <goals>
        <goal>test</goal>
    </goals>
    <configuration>
        <useModulePath>false</useModulePath>
        <includes>
            <include>**/ClassPathBootstrapTest.java</include>
        </includes>
    </configuration>
</execution>
```

Since then, `main` has also given that surefire plugin an `argLine` that starts every test JVM
in English (Yann's fix for `E-003`, tests failing on a French machine); set at plugin level,
it applies to this execution too.

Second, it must *check* that it is on the class path, so that it can never pass by accident
the day someone drops `useModulePath=false`. That is its first line. Code loaded from the
class path belongs to the *unnamed* module, so `getModule().isNamed()` is `false` there and
`true` on the module path:

```java
@Test
void buildDefaultValidatorFactory_findsErasmusOnTheClassPath() {
    assertFalse(getClass().getModule().isNamed(),
            "this test must run on the class path, or it proves nothing about META-INF/services");

    try (ValidatorFactory factory = Validation.buildDefaultValidatorFactory()) {
        assertInstanceOf(ErasmusValidatorFactory.class, factory.unwrap(ErasmusValidatorFactory.class),
                "the default provider on the class path must be Erasmus");
    }
}
```

Only then comes what the test is about: `Validation.buildDefaultValidatorFactory()`, called
the way a class-path application calls it, must hand back Erasmus.

Before the services file existed, it failed with exactly the issue's symptom:

```
$ cd erasmus-core && ../mvnw -ntp test
[INFO] --- surefire:3.5.5:test (class-path-bootstrap) @ erasmus-core ---
[INFO] Running io.vidocq.erasmus.core.internal.ClassPathBootstrapTest
[ERROR] Tests run: 1, Failures: 0, Errors: 1, Skipped: 0, Time elapsed: 0.059 s <<< FAILURE! -- in io.vidocq.erasmus.core.internal.ClassPathBootstrapTest
[ERROR] io.vidocq.erasmus.core.internal.ClassPathBootstrapTest.buildDefaultValidatorFactory_findsErasmusOnTheClassPath -- Time elapsed: 0.038 s <<< ERROR!
jakarta.validation.NoProviderFoundException: Unable to create a Configuration, because no Jakarta Validation provider could be found. Add a provider like Hibernate Validator (RI) to your classpath.
```

**What I did to get there.** One file, one line. Look at what it names — the same class as
the `provides` clause, so the class path and the module path now lead to the same provider:

```
io.vidocq.erasmus.core.internal.ErasmusValidationProvider
```

in `erasmus-core/src/main/resources/META-INF/services/jakarta.validation.spi.ValidationProvider`.
On the class path, the walk above now ends differently:

```
on a class path
  Validation.buildDefaultValidatorFactory()
    ServiceLoader.load(ValidationProvider.class)
      META-INF/services/jakarta.validation.spi.ValidationProvider
        io.vidocq.erasmus.core.internal.ErasmusValidationProvider   -> found
  -> ErasmusValidatorFactory
```

On the module path nothing changes: for a named module, `ServiceLoader` reads `provides` and
ignores `META-INF/services`. The two now have to name the same class, which the comment above
the `provides` clause in `module-info.java` says, and which this test checks every build.

**Proof.** The same command; watch the `class-path-bootstrap` execution, the one that was red:

```
[INFO] Running io.vidocq.erasmus.core.internal.ClassPathBootstrapTest
[INFO] Tests run: 1, Failures: 0, Errors: 0, Skipped: 0
[INFO] BUILD SUCCESS
```

## Proving it inside OpenLiberty, without its Bean Validation

*Commit `test: erasmus-it-openliberty, Erasmus on OpenLiberty without beanValidation`.
Files to open:
[`ErasmusOnOpenLibertyIT.java`](../../erasmus-it-openliberty/src/test/java/io/vidocq/erasmus/it/openliberty/ErasmusOnOpenLibertyIT.java),
[`ValidateResource.java`](../../erasmus-it-openliberty/src/main/java/io/vidocq/erasmus/it/openliberty/ValidateResource.java),
[`server.xml`](../../erasmus-it-openliberty/src/main/liberty/config/server.xml), and
[`erasmus-it-openliberty/pom.xml`](../../erasmus-it-openliberty/pom.xml).*

**Goal.** The second half of #16:

> `erasmus-it-openliberty`: a WAR bundling erasmus on Liberty without `beanValidation`,
> validating a bean through `Validation.buildDefaultValidatorFactory()`.

The test of the previous section proves that a plain JVM finds Erasmus on its class path.
The issue asks for the real case behind it: an application packaged as a WAR and deployed in
an application server, with Erasmus inside the WAR, in `WEB-INF/lib`, loaded by the class
loader the server creates for that application.

The workspace issue, vidocq-workspace#15, adds two constraints:

- the server is OpenLiberty 26.0.0.10, from its MicroProfile distribution;
- it must **not** enable `beanValidation`, Liberty's own Bean Validation. With that feature
  on, the server would answer with its own implementation, and the test would pass whether
  Erasmus is found or not. Without it, Erasmus is the only Bean Validation in the server.

**What I built to get there.** Erasmus had no integration test before this commit, so there was nothing
to change: everything here is new, in a new module, `erasmus-it-openliberty`. I built it in
four pieces, in this order.

*The module.* A Maven module packaged as a WAR, enabled only by a new `it-containers` profile
— like `tck`, a plain build neither downloads nor runs anything. Its one real dependency is
`erasmus-core`, at the default `compile` scope, so that the WAR carries it in `WEB-INF/lib`,
with `erasmus-api` and `jakarta.validation-api` coming along:

```xml
<dependency>
    <groupId>io.vidocq.erasmus</groupId>
    <artifactId>erasmus-core</artifactId>
</dependency>
```

`liberty-maven-plugin` then does the server's whole life around the tests: it creates the
server from the pinned distribution and deploys the WAR, starts it before failsafe runs, and
stops it afterwards.

*The server.* Its configuration is one feature. My first version said `servlet-6.0`, the
obvious choice for one HTTP endpoint, and Liberty refused it:

```
E CWWKF0001E: A feature definition could not be found for servlet-6.0.
```

The MicroProfile 7 distribution is at the Jakarta EE 10 level and ships no public servlet
feature; `restfulWS-3.1` brings the web container with it. So the server became:

```xml
<featureManager>
    <feature>restfulWS-3.1</feature>
</featureManager>
```

with a comment in `server.xml` saying why, and a `jvm.options` that pins the locale to
English, so that the expected `must not be blank` does not depend on the build machine's
language.

*The application in the WAR.* Since the endpoint had to be JAX-RS, a resource that does
nothing but the plain bootstrap on the running example — a `Person` whose `@Valid Address`
has a `@NotBlank city` — and answers in plain text:

```java
@GET
@Produces(MediaType.TEXT_PLAIN)
public String validate(@QueryParam("city") String city) {
    StringBuilder out = new StringBuilder();
    try (ValidatorFactory factory = Validation.buildDefaultValidatorFactory()) {
        Set<ConstraintViolation<Person>> violations =
                factory.getValidator().validate(new Person(new Address(city)));
        out.append("factory: ").append(factory.getClass().getName()).append('\n');
        out.append("violations: ").append(violations.size()).append('\n');
        // ... one line per violation: path, then message
    }
    return out.toString();
}
```

*The test.* A failsafe integration test that calls that resource over HTTP, twice:

```java
@Test
void blankCity_isReportedByErasmus_atTheCascadedPath() throws Exception {
    HttpResponse<String> response = get(BASE + "?city=");

    assertEquals(200, response.statusCode(), response.body());
    assertEquals("""
            factory: io.vidocq.erasmus.core.internal.ErasmusValidatorFactory
            violations: 1
            address.city: must not be blank
            """, response.body());
}
```

and the same with `?city=Rotterdam`, expecting `violations: 0`.

**First run.** Green straight away — the services file of the previous section was already
there. (The `-Dtest=NoSuch` only skips `erasmus-core`'s unit tests on the way; failsafe does
not read it.)

```
$ ./mvnw -ntp -Pit-containers -pl erasmus-it-openliberty -am verify -Dtest=NoSuch -Dsurefire.failIfNoSpecifiedTests=false
[INFO] Tests run: 2, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 1.416 s -- in io.vidocq.erasmus.it.openliberty.ErasmusOnOpenLibertyIT
[INFO] BUILD SUCCESS
```

and the server's own log confirms what it was running — no Bean Validation feature among
them:

```
CWWKF0012I: The server installed the following features: [cdi-4.0, jndi-1.0, jsonp-2.1, restfulWS-3.1, restfulWSClient-3.1].
```

**Would it have caught the bug?** A test that has only ever been green has not proved
anything yet. So I rebuilt `erasmus-core` *without* the services file of the previous section
— Erasmus as it was before this branch — and ran the same test against it:

```
$ ./mvnw -ntp -Pit-containers -pl erasmus-it-openliberty clean verify     # erasmus-core without META-INF/services
[ERROR] Tests run: 2, Failures: 2, Errors: 0, Skipped: 0, Time elapsed: 0.786 s <<< FAILURE! -- in io.vidocq.erasmus.it.openliberty.ErasmusOnOpenLibertyIT
[ERROR]   ErasmusOnOpenLibertyIT.blankCity_isReportedByErasmus_atTheCascadedPath:49 Unable to create a Configuration, because no Jakarta Validation provider could be found. Add a provider like Hibernate Validator (RI) to your classpath. ==> expected: <200> but was: <500>
[ERROR]   ErasmusOnOpenLibertyIT.validCity_hasNoViolation:61 Unable to create a Configuration, because no Jakarta Validation provider could be found. Add a provider like Hibernate Validator (RI) to your classpath. ==> expected: <200> but was: <500>
```

HTTP 500, `NoProviderFoundException`: the issue's symptom, this time inside the server. It
would have caught it.

**Proof.** With the services file back, and everything rebuilt from scratch:

```
$ ./mvnw -ntp -Pit-containers -pl erasmus-it-openliberty -am clean verify
[INFO] Tests run: 2, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 0.918 s -- in io.vidocq.erasmus.it.openliberty.ErasmusOnOpenLibertyIT
[INFO] BUILD SUCCESS
```

The third item of #16, a Weld test of Erasmus's CDI integration, waits for that integration
to exist: it is M7, and ROADMAP's M7 now says so.

## Running the official TCK

*Commit `test(tck): run the official Jakarta Validation 3.1 TCK`. Files to open:
[`erasmus-tck/pom.xml`](../../erasmus-tck/pom.xml) and
[`run-official-tck-bean-validation-3.1.sh`](../../run-official-tck-bean-validation-3.1.sh).*

**Goal.** "If it is possible, start doing the TCK on the existing." Until this commit,
`erasmus-tck` was a placeholder: a `pom.xml` with no test in it, and ROADMAP M8 opening on a
spike nobody had done —

> Confirm exact Maven coordinates (candidate: `jakarta.validation:jakarta.validation-tck` —
> **to verify**, TCKs are not uniformly published to Maven Central) or clone-and-build […].
> Confirm whether the suite needs Arquillian at all […].

So the red, here, is that there was nothing to run.

**What I did to get there.** The spike took one search on Maven Central. The TCK is published there,
as `jakarta.validation:validation-tck-tests:3.1.1`, next to a
`validation-standalone-container-adapter`: an Arquillian "container" that is just the
current JVM. No application server, no build from source — TestNG and Arquillian in plain
Java SE.

Reading the TCK's own `TestUtil` told me how it finds the implementation under test: a
system property naming the provider class, `validation.provider`, handed to
`Validation.byProvider(...)`. Followed down:

```
-Dvalidation.provider=io.vidocq.erasmus.core.internal.ErasmusValidationProvider
  TestUtil.getValidatorUnderTest()
    Validation.byProvider(ErasmusValidationProvider.class)
      the default ValidationProviderResolver
        ServiceLoader.load(ValidationProvider.class)    on the CLASS PATH
          META-INF/services/jakarta.validation.spi.ValidationProvider   -> Erasmus
```

That last line is the previous two sections: the TCK runs on a class path, and without #16's
services file it would have found nothing, for every one of its tests. The issue that looked
like housekeeping was the TCK's first prerequisite.

The module itself is a handful of test-scope dependencies — the TCK, its standalone adapter,
TestNG, Arquillian's TestNG integration — and a surefire configuration:

```xml
<configuration>
    <useModulePath>false</useModulePath>
    <suiteXmlFiles>
        <suiteXmlFile>${tck.suite.dir}/tck-tests.xml</suiteXmlFile>
    </suiteXmlFiles>
    <systemPropertyVariables>
        <validation.provider>io.vidocq.erasmus.core.internal.ErasmusValidationProvider</validation.provider>
        <excludeIntegrationTests>true</excludeIntegrationTests>
        <includeJavaFXTests>false</includeJavaFXTests>
    </systemPropertyVariables>
</configuration>
```

Three choices in there are worth a word. The suite file is the TCK's own `tck-tests.xml`,
unpacked from its jar by `maven-dependency-plugin` rather than copied — so we run the
official suite, not our edit of it. The two other properties feed the TCK's own method
selectors: `excludeIntegrationTests` leaves out the tests that need a full Jakarta EE
container (CDI, EJB), `includeJavaFXTests` the JavaFX ones. And the four other Jakarta API
jars the TCK's pom marks `provided` (CDI, EL, EJB, annotations): I tried the run with and
without them, got the same results, and left them out.

The script follows the UX of every other brick's TCK script: the whole suite by default,
`-Dtest=SomeTckTest` for one TCK class (surefire's `dependenciesToScan` lets it find a class
inside the TCK jar), and a report in `erasmus-tck/target/`.

**Proof.** The first run of the official TCK against Erasmus. Only the last line matters
today — how many of the 981 pass:

```
$ ./run-official-tck-bean-validation-3.1.sh
[ERROR] Tests run: 981, Failures: 846, Errors: 0, Skipped: 0
```

135 passing out of 981, in about ten seconds. I grouped the 846 failures by exception and
first line of message, from TestNG's `testng-results.xml`; they are less alarming than they
look:

```
  233  UnsupportedOperationException: Constraint metadata API lands in ROADMAP M6
  202  UnsupportedOperationException: Executable validation lands in ROADMAP M5
  133  AssertionError: Expecting: ...
   45  TestException: Expected exception of type class jakarta.validation.ConstraintDeclarationException but got java.lang.UnsupportedOperationException ...
  ...
    8  UnexpectedTypeException: No ConstraintValidator found for type java.time.LocalTime ...
    8  UnexpectedTypeException: No ConstraintValidator found for type java.time.ZonedDateTime ...
    6  UnexpectedTypeException: No ConstraintValidator found for type java.util.GregorianCalendar ...
    4  ValidationException: No ConstraintValidator registered for jakarta.validation.constraints.Null
    3  UnexpectedTypeException: @Min does not support floating-point types — got class java.lang.Double
```

The first two lines are the `UnsupportedOperationException`s we put in on purpose, with a
ROADMAP pointer, rather than fake implementations: 435 failures that mean "not done yet",
exactly as designed. The bottom lines are real gaps in what M1 and M2 claim: `@Null` has no
validator at all, and M2's narrowed set of time types shows.

One failure in the middle group I recognised. `NotBlankConstraintTest#testNotBlankConstraint`
fails with `Expecting: <[]> to contain exactly in any order: …`, and the TCK's source (its
`-sources.jar` is on Maven Central too) shows why — the very first assertion:

```java
NotBlankDummyEntity foo = new NotBlankDummyEntity();       // name is null

Set<ConstraintViolation<NotBlankDummyEntity>> constraintViolations = validator.validate( foo );
assertThat( constraintViolations ).containsOnlyViolations(
        violationOf( NotBlank.class ).withProperty( "name" )
);
```

A `null` name must be a `@NotBlank` violation, and Erasmus returns none. That is `E-001`,
which part 4 found by quoting §8.21 — now confirmed by an independent oracle. I added the
test's name to the `BUG.md` entry.

For now, the run only *reports*: it never fails the build. `testFailureIgnore` tells surefire
to print the 846 failures and still let Maven finish with `BUILD SUCCESS`, exit status 0 —
which is why the summary line above reads `[ERROR] … Failures: 846` while nothing stops. Had
it failed the build instead, no commit could pass while Erasmus fails a single TCK test.
Deciding what the run should fail on is the next commit.

## A ratchet, run on every commit

*Commit `test(tck): a ratchet, run on every commit`. Files to open:
[`KnownFailuresRatchet.java`](../../erasmus-tck/src/test/java/io/vidocq/erasmus/tck/KnownFailuresRatchet.java),
[`tck-known-failures.txt`](../../erasmus-tck/tck-known-failures.txt), and
[`.forgejo/workflows/tck.yml`](../../.forgejo/workflows/tck.yml).*

**Goal.** "Commit by commit, almost in the TDD way." The build cannot simply fail on every red
TCK test — with 846 of them, no commit would ever go through — and a report that never fails
anything, nobody has to read, so it cannot drive anything either.
What I wanted, and chose among three options Claude laid out, is a ratchet that moves one
way and fails *both* ways:

- a TCK test that passed before and fails now is a regression: the build fails;
- a TCK test that failed before and passes now must be *recorded*: the build fails until it
  is, so the commit that made it pass shows it in its own diff.

The second rule is what makes it TDD-like. Working on a milestone becomes: run its TCK
tests, watch them fail, make them pass, delete their lines.

**What I did to get there.** A list and a listener. The list,
`erasmus-tck/tck-known-failures.txt`, holds the 846 failing tests of the first run, one
`fully.qualified.TestClass#method` per line (each of the 981 TCK methods runs exactly once,
so that name is enough). Here are four consecutive lines of it; the third is the `@Null` gap
the first run showed, and the second fails because `@NotEmpty` has no validator for a primitive array (`No
ConstraintValidator found for type [Z`, a `boolean[]`):

```
org.hibernate.beanvalidation.tck.tests.constraints.builtinconstraints.NotBlankConstraintTest#testNotBlankConstraintOnStringBuilder
org.hibernate.beanvalidation.tck.tests.constraints.builtinconstraints.NotEmptyConstraintTest#testNotEmptyConstraint
org.hibernate.beanvalidation.tck.tests.constraints.builtinconstraints.NullNotNullConstraintsTest#testNullConstraint
org.hibernate.beanvalidation.tck.tests.constraints.builtinconstraints.SizeConstraintTest#testSizeConstraint
```

The listener, `KnownFailuresRatchet`, is a TestNG `IInvokedMethodListener`. TestNG calls its
`afterInvocation` after each test method and *before* the result reaches surefire, which is
the one place a result can still be rewritten:

```java
@Override
public void afterInvocation(IInvokedMethod method, ITestResult result) {
    if (!method.isTestMethod()) {
        return;
    }
    String key = result.getTestClass().getName() + "#" + result.getMethod().getMethodName();
    boolean known = knownFailures.contains(key);
    switch (result.getStatus()) {
        case ITestResult.SUCCESS -> {
            outcomes.put(key, true);
            if (known) {
                result.setStatus(ITestResult.FAILURE);
                result.setThrowable(new AssertionError(key
                        + " now passes: remove it from tck-known-failures.txt in this commit"));
            }
        }
        case ITestResult.FAILURE -> {
            outcomes.put(key, false);
            if (known) {
                Throwable original = result.getThrowable();
                result.setStatus(ITestResult.SKIP);
                result.setThrowable(new KnownFailure(key, original));
            }
        }
        default -> {
            // skipped by TestNG itself (a failed dependency, a selector): nothing to judge
        }
    }
}
```

Step by step, for the three cases that matter, with real TCK tests:

```
NullNotNullConstraintsTest#testNullConstraint            listed, and Erasmus has no @Null validator
  result.getStatus()   = FAILURE
  known                = true
  -> setStatus(SKIP), the original failure attached     surefire counts it as skipped

EmailConstraintTest#testEmailConstraint                  not listed, Erasmus passes it
  result.getStatus()   = SUCCESS
  known                = false
  -> untouched                                          surefire counts it as passed

the same EmailConstraintTest#testEmailConstraint         if someone listed it by mistake
  result.getStatus()   = SUCCESS
  known                = true
  -> setStatus(FAILURE): "now passes: remove it ..."    the build fails
```

The fourth case — not listed, and failing — needs no code: the listener leaves it alone, and
a failure is a failure. At the end of the suite, the listener also writes
`target/tck-summary.txt`, passing and failing per TCK package, which the script prints; the
next section builds the plan on it.

Last, `.forgejo/workflows/tck.yml` runs the ratchet in CI on **every commit** of a pull
request, oldest first, skipping commits from before the ratchet existed:

```bash
commits=$(git rev-list --reverse "origin/${BASE_REF}..HEAD")
for commit in ${commits}; do
  git checkout -q "${commit}"
  if [[ ! -f erasmus-tck/tck-known-failures.txt ]]; then
    echo "skip $(git log --oneline -1) (before the TCK ratchet)"
    continue
  fi
  ./run-official-tck-bean-validation-3.1.sh
done
```

It is a separate workflow on purpose: `pr.yml` is a shared template, copied verbatim into
every producer repo from `GestionProjet`, and a change there is everybody's change. Vauban
already runs its CDI TCK in CI, after each merge on `main`; Erasmus is the first brick to run
its TCK on every commit of a pull request.

**Proof.** A ratchet that can only go green proves nothing, so I made it fail both ways on
purpose, editing the list by hand and restoring it after each run. First, a regression —
`testNullConstraint` taken off the list while Erasmus still fails it:

```
$ cd erasmus-tck && ../mvnw -ntp -Ptck test       # testNullConstraint removed from the list
[ERROR] Tests run: 981, Failures: 1, Errors: 0, Skipped: 845
[ERROR]   NullNotNullConstraintsTest>Arquillian.run:138->testNullConstraint:52 » Validation No ConstraintValidator registered for jakarta.validation.constraints.Null
```

Then an unrecorded pass — `testEmailConstraint`, which Erasmus passes, added to the list:

```
$ cd erasmus-tck && ../mvnw -ntp -Ptck test       # testEmailConstraint added to the list
[ERROR] Tests run: 981, Failures: 1, Errors: 0, Skipped: 846
[ERROR]   EmailConstraintTest.testEmailConstraint org.hibernate.beanvalidation.tck.tests.constraints.builtinconstraints.EmailConstraintTest#testEmailConstraint now passes: remove it from tck-known-failures.txt in this commit
[INFO] BUILD FAILURE
```

Note that the build fails here although Erasmus did nothing wrong: the test passes. That is
the point. The list says `testEmailConstraint` fails, the run says it passes, and the ratchet
will not let the two disagree — the build stays red until someone deletes the line, in the
commit that made the test pass. It is the developer's move, and it is the step that makes it
TDD: the deleted line is the record of what that commit turned green.

And with the list as committed, the official TCK goes green for the first time — not
because Erasmus passes it, but because every failure is accounted for:

```
$ ./run-official-tck-bean-validation-3.1.sh
[INFO] Tests run: 981, Failures: 0, Errors: 0, Skipped: 846
Maven exit status: 0
...
      135      846  TOTAL (981 run)
```

## The TCK drives every milestone

*Commit `docs(roadmap): the TCK drives every milestone`. One file:
[`ROADMAP.md`](../../ROADMAP.md) — the new section "The TCK drives every milestone", the new
M3.5, and the TCK slice under M4, M5, M6, M7 and M10.*

**Goal.** "Talking about changing the plan." The old plan put the TCK in M8, after CDI
integration, with a sequencing note asking for it to run "even partially, even red — from
M1 onward". Nobody had, and the first run showed what that cost: milestones closed against
our own tests only.

No test can be red about a plan. What this section rests on instead is the summary the
ratchet writes, which can be checked: every number below comes from it.

**What I did to get there.** The 79 TCK packages, mapped onto the milestones that own them — each
milestone's *TCK slice*. For each slice, I split the failures by cause: failing for a reason
of their own, or failing only because M5 (executable validation) or M6 (the metadata API) is
still an `UnsupportedOperationException`:

| Milestone | Tests | Passing | Other failures | Blocked by M5 | Blocked by M6 |
|---|---:|---:|---:|---:|---:|
| M1–M2 | 192 | 68 | 86 | 18 | 20 |
| M3 | 153 | 46 | 55 | 46 | 6 |
| M4 | 136 | 5 | 96 | 34 | 1 |
| M5 | 176 | 2 | 11 | 163 | 0 |
| M6 | 164 | 0 | 2 | 0 | 162 |
| M10 | 146 | 2 | 74 | 15 | 55 |
| `util` (the TCK's helpers) | 14 | 12 | 0 | 2 | 0 |
| **Total** | **981** | **135** | **324** | **278** | **244** |

Read the first two rows. M1, M2 and M3 are marked ✅ in `ROADMAP.md`, and the TCK passes 114
of their 345 tests. Of the 231 failures, 141 are theirs to fix right now — not blocked by
anything later. Building M4 on top would carry them forward, and M4 is the milestone that
builds most directly on M3's graph walk. So the plan gains a milestone before M4:

> ### M3.5 — TCK catch-up on what M1–M3 already claim (next)
>
> **Scope:** the TCK tests of M1–M3's slices that fail for a reason of their own — 141 on the
> first run (86 in M1–M2's packages, 55 in M3's) — as opposed to failing on the metadata API
> (M6) or executable validation (M5), which do not exist yet.

The rule for every milestone from now on: its work starts by running its slice and watching
it fail, and it is done when none of its slice is left in `tck-known-failures.txt` — except
tests blocked by a later milestone, and anything filed in `TCK.md`. M8 keeps only what no
milestone owns: the signature test, the `@IntegrationTest` subset (which needs a container,
so after M7), and the last gaps.

**Proof.** No test can be red about a plan; what can be checked is where every number in the
table comes from. They all come from the script of the TCK section,
`./run-official-tck-bean-validation-3.1.sh`, which runs the whole official TCK and ends by
printing the summary the ratchet writes, `erasmus-tck/target/tck-summary.txt`: one line per
TCK package, the first column counting the tests of that package Erasmus passes, the second
the tests it fails.

Here is how one row of the table is built — M3's. These are the summary's lines for the nine
packages M3 owns:

```
$ ./run-official-tck-bean-validation-3.1.sh
...
        5        8  constraints.groups
        0       14  constraints.groups.groupconversion
        2        1  constraints.groups.groupsequence
        0        5  constraints.groups.groupsequenceisolation
        1        1  constraints.groups.inheritance
        2        6  traversableresolver
       32       55  validation
        3        6  validation.graphnavigation
        1       11  validation.groupconversion
...
      135      846  TOTAL (981 run)
```

Add up the first column: 5 + 0 + 2 + 0 + 1 + 2 + 32 + 3 + 1 = 46, M3's "Passing". Add up the
second: 107 failing, which the table splits by cause into 55 (their own), 46 (blocked by M5)
and 6 (blocked by M6) — the split comes from each failure's exception, the
`UnsupportedOperationException` messages of the TCK section. 46 + 107 = 153, M3's "Tests".
Every row is built the same way from its own packages.

Two sums then check that the table neither loses a test nor counts one twice. Down the
"Tests" column, the rows add up to the size of the TCK — 192 + 153 + 136 + 176 + 164 + 146 +
14 = 981 — so each of the 981 tests belongs to exactly one milestone. Across the bottom row,
the four outcomes add up to 981 too — 135 passing + 324 failing for their own reason + 278
blocked by M5 + 244 blocked by M6 — so each test is in exactly one outcome. And the 135 is the
`TOTAL` line's first column above.

## What Claude proposed, and what I decided

I had asked to "talk about changing the plan", and Claude did not open that conversation with
a plan. It ran the spike first, in a throwaway Maven project outside the repository, and came
back with the TCK's coordinates and the first run's numbers — 981, 135, the 435 deliberate
`UnsupportedOperationException`s — before proposing anything. The discussion started from a
measurement rather than from a guess about how far Erasmus was.

Then it asked me three questions, each with a recommendation:

- **How strict should the ratchet be?** Both ways (a regression fails, an unrecorded pass
  fails), regressions only, or a gate at the end of each milestone with no per-test list.
- **The OpenLiberty test of #16: now or later?** Now, the whole issue; or later, in its own
  PR, with only the class-path part done here.
- **How should it land?** One PR with a commit per section, or one PR per issue.

I took the three recommendations. The first is the one that makes the plan work: with
"regressions only", the list of known failures would lag behind reality, and no commit's
diff would show what it turned green.

Claude got some things wrong on the way, and in each case the machine said so before I had
to. The first Liberty server asked for `servlet-6.0`, which that distribution does not have
(`CWWKF0001E`). The first spike added four Jakarta API jars the TCK's pom marks `provided`;
running without them gave the same results, so they went. The first version of the TCK script
printed `RESULT: PASS` under 846 failures, because Maven had exited cleanly; it prints the
exit status now, and the ratchet is what gives that status a meaning. And the OpenLiberty
commit first landed after the TCK ones; Claude moved it next to the class-path fix, so that
#16 reads in one piece, resolved the conflicts that caused in `CLAUDE.md`, checked that
the final tree was identical, and rebuilt every commit on its own.

When `main` moved under the branch — Yann's #15, and his locale fix in the same surefire
configuration as the class-path execution — Claude rebased it locally rather than through the
web interface, so that every commit stays signed: it dropped the commit #15 made redundant,
kept both surefire configurations, and rebuilt every commit on its own again.

One thing it flagged rather than decided: M3.5. It is written in `ROADMAP.md` as the next
milestone, but as a proposal I still have to confirm — which is the right place for it, since
it changes what comes after M3 for everyone reading the roadmap.

## Where it stands now

- Erasmus is on 0.4.0-SNAPSHOT, like the rest of the stack (#15, merged by Yann on `main`).
- Erasmus is found on a class path, as §6.5.4.2 requires, and proved in two places: a
  class-path unit test, and an OpenLiberty server with no Bean Validation of its own (#16).
  The Weld test of #16 waits for M7.
- The official Jakarta Validation 3.1 TCK runs in about ten seconds, in plain Java SE:
  `./run-official-tck-bean-validation-3.1.sh`. 135 of 981 pass.
- The TCK confirms `E-001` independently (`NotBlankConstraintTest#testNotBlankConstraint`).
- The other 846 are listed in `erasmus-tck/tck-known-failures.txt`, and the ratchet holds
  them there: a regression fails the build, and so does an unrecorded pass. CI runs it on
  every commit of a pull request.
- 89 unit tests in `erasmus-core` (88 + the class-path bootstrap test), all green, plus the
  two Liberty tests behind `-Pit-containers`.
- `ROADMAP.md` maps every TCK package onto a milestone. M1–M3 are ✅ against our own tests and
  114/345 against the TCK — which is why the next milestone is not M4.

## What's next

M3.5: the 141 TCK tests of M1–M3 that fail for reasons of their own. The first run already
named some — no `@Null` validator, `@Min` on `Double`, the time types M2 left out,
constraint-definition checks, `E-001` already confirmed — and `E-002` may surface among
them too. Each commit will make some of them pass and delete their lines, and
`git log -p erasmus-tck/tck-known-failures.txt` will be the milestone's progress, test by
test.
