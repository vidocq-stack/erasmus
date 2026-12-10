# M3.5, lot 1: the built-in constraints the TCK found missing

*Part 6 of the [Erasmus making-of series](../../MAKING-OF.md). Continues from
[part 5](05-the-tck-drives-the-plan.md), where the official TCK started running on every
commit as a ratchet: 135 of its 981 tests passing, the 846 others listed in
`erasmus-tck/tck-known-failures.txt`, and a new milestone, M3.5, to make M1–M3 pass the TCK
tests they own before M4 builds on them.*

Part 5 ended on a plan; this is its first lot. In `ROADMAP.md`, M3.5 is split into five lots,
and lot 1 is the most mechanical one — the built-in constraints themselves:

> | 1 — built-ins and temporal types | `@NotBlank`/`@NotEmpty` reject `null` (`E-001`); a
> validator for `@Null`; `@Size`/`@NotEmpty` on primitive arrays; the thirteen missing temporal
> types of §8.15–§8.18; exceptions from a `ConstraintValidator` wrapped in `ValidationException`
> (§10). TCK: 135 → 165 of 981. […] | ✅ |

The way of working is the one part 5 set up, and every section below follows it. Run the
TCK tests of the cluster and watch them fail; write Erasmus's own unit test and watch it fail
too; fix; and let the ratchet say which TCK tests now pass — it fails the build until their
lines are deleted from the list, in the same commit. Each section is one commit, and each
commit's diff of `tck-known-failures.txt` is its record.

## `@NotBlank` and `@NotEmpty` must reject `null`

*Commit `fix(constraints): @NotBlank and @NotEmpty reject null (E-001)`. Files to open:
[`NotBlankValidator.java`](../../erasmus-core/src/main/java/io/vidocq/erasmus/core/internal/constraints/NotBlankValidator.java),
[`NotBlankValidatorTest.java`](../../erasmus-core/src/test/java/io/vidocq/erasmus/core/internal/constraints/NotBlankValidatorTest.java),
and rule 3 of [`CLAUDE.md`](../../CLAUDE.md).*

**Goal.** This one was known before the TCK ran. Part 4 found it by quoting the spec, and
logged it as `E-001`; part 5's first TCK run confirmed it, with
`NotBlankConstraintTest#testNotBlankConstraint` failing on its very first assertion — a
fresh entity, `name` left `null`, expected to give one `@NotBlank` violation. The spec is
unambiguous, [Jakarta Bean Validation 3.1, §8.21 `@NotBlank`](https://jakarta.ee/specifications/bean-validation/3.1/jakarta-validation-spec-3.1#builtinconstraints-notblank):

> The annotated element must not be `null` and must contain at least one non-whitespace
> character.

and [§8.20 `@NotEmpty`](https://jakarta.ee/specifications/bean-validation/3.1/jakarta-validation-spec-3.1#builtinconstraints-notempty):

> The annotated element must not be `null` nor empty.

Erasmus's own tests said the opposite: they had been written, in M1, to pin down a convention
— every built-in but `@NotNull` accepts `null` — that is right for `@Size` or `@Min`, and
wrong for these two. So the first change is to those tests. The `@NotBlank` one used to be
called `nullIsTriviallyValid`:

```java
@Test
void nullIsInvalid() {
    // Bean Validation 3.1 §8.21: "The annotated element must not be null and must contain
    // at least one non-whitespace character." (E-001: this used to return true.)
    assertFalse(validator.isValid(null, null));
}
```

and the four `@NotEmpty` cases (`CharSequence`, `Collection`, `Map`, array) got the same
assertion. Red, all five:

```
$ cd erasmus-core && ../mvnw -ntp test -Dtest='NotBlankValidatorTest,NotEmptyValidatorTest'
[ERROR] Tests run: 3, Failures: 1, Errors: 0, Skipped: 0, Time elapsed: 0.081 s <<< FAILURE! -- in io.vidocq.erasmus.core.internal.constraints.NotBlankValidatorTest
[ERROR] io.vidocq.erasmus.core.internal.constraints.NotBlankValidatorTest.nullIsInvalid -- Time elapsed: 0.044 s <<< FAILURE!
org.opentest4j.AssertionFailedError: expected: <false> but was: <true>
[ERROR] Tests run: 4, Failures: 4, Errors: 0, Skipped: 0, Time elapsed: 0.019 s <<< FAILURE! -- in io.vidocq.erasmus.core.internal.constraints.NotEmptyValidatorTest
[ERROR] io.vidocq.erasmus.core.internal.constraints.NotEmptyValidatorTest.collection -- Time elapsed: 0.002 s <<< FAILURE!
org.opentest4j.AssertionFailedError: @NotEmpty rejects null itself ==> expected: <false> but was: <true>
```

**What I did to get there.** In each of the five validators, one operator. Here is
`NotBlankValidator`, the line as it was, then as it is:

```java
return value == null || !value.toString().strip().isEmpty();   // before: null passes
return value != null && !value.toString().strip().isEmpty();   // now: null fails
```

The rest of the commit is making sure nobody reintroduces the bug from a comment. Rule 3 of
`CLAUDE.md` used to say that every built-in validator but `NotNullValidator` must accept
`null`, and "never 'fix' a validator by adding a null check that rejects". It now names the
three constraints whose own definition rejects `null` — `@NotNull`, `@NotEmpty`,
`@NotBlank` — and keeps the warning for every other one. `NotNullValidator`'s Javadoc, which
called it "the only constraint responsible for rejecting `null`", and the comment in
`ErasmusValidator` that restated the convention, follow.

**Proof.** The unit tests go green, and the ratchet then reports exactly the two `@NotBlank`
TCK tests, nothing else:

```
$ ./run-official-tck-bean-validation-3.1.sh
[ERROR]   NotBlankConstraintTest.testNotBlankConstraint org.hibernate.beanvalidation.tck.tests.constraints.builtinconstraints.NotBlankConstraintTest#testNotBlankConstraint now passes: remove it from tck-known-failures.txt in this commit
[ERROR]   NotBlankConstraintTest.testNotBlankConstraintOnStringBuilder org.hibernate.beanvalidation.tck.tests.constraints.builtinconstraints.NotBlankConstraintTest#testNotBlankConstraintOnStringBuilder now passes: remove it from tck-known-failures.txt in this commit
[ERROR] Tests run: 981, Failures: 2, Errors: 0, Skipped: 844
```

Two lines deleted, and the run is green at **137 of 981**. `NotEmptyConstraintTest` is not
among them: it also checks a `boolean[]`, which Erasmus could not validate at all yet — two
sections down. `E-001` is marked fixed in `BUG.md`.

## A validator for `@Null`

*Commit `feat(constraints): a validator for @Null`. Files to open:
[`NullValidator.java`](../../erasmus-core/src/main/java/io/vidocq/erasmus/core/internal/constraints/NullValidator.java),
[`NullValidatorTest.java`](../../erasmus-core/src/test/java/io/vidocq/erasmus/core/internal/constraints/NullValidatorTest.java),
and [`BuiltinConstraints.java`](../../erasmus-core/src/main/java/io/vidocq/erasmus/core/internal/constraints/BuiltinConstraints.java).*

**Goal.** The simplest constraint of the spec, and Erasmus had no validator for it.
`NullNotNullConstraintsTest#testNullConstraint` sets a property to an object, expects one
`@Null` violation, then sets it to `null` and expects none:

```java
dummy.setProperty( foo );
Set<ConstraintViolation<NullDummyEntity>> constraintViolations = validator.validate( dummy );
assertThat( constraintViolations ).containsOnlyViolations(
        violationOf( Null.class )
                .withProperty( "property" )
                ...
);
```

It never got that far: `validate` threw `ValidationException: No ConstraintValidator registered
for jakarta.validation.constraints.Null`. Part 1 explains why: the spec's built-in annotations
declare an empty `validatedBy`, so each implementation brings its own registry, and
`@Null` was simply missing from Erasmus's —
[Jakarta Bean Validation 3.1, §8.1 `@Null`](https://jakarta.ee/specifications/bean-validation/3.1/jakarta-validation-spec-3.1#builtinconstraints-null):

> The annotated element must be `null`. Accepts any type.

**What I did to get there.** A test that could not even compile — `NullValidator` did not
exist:

```java
@Test
void anyValueIsInvalid() {
    assertFalse(validator.isValid("", null), "an empty string is a value, not null");
    assertFalse(validator.isValid(0, null));
    assertFalse(validator.isValid(new Object(), null));
}
```

then the validator, typed on `Object` because the spec accepts any type:

```java
public final class NullValidator implements ConstraintValidator<Null, Object> {

    @Override
    public boolean isValid(Object value, ConstraintValidatorContext context) {
        return value == null;
    }
}
```

and one line in the registry, `Map.entry(Null.class, List.of(NullValidator.class))`.

**Proof.** The ratchet reported four tests, not one:

```
$ ./run-official-tck-bean-validation-3.1.sh
NullNotNullConstraintsTest#testNullConstraint now passes
ValueExtractionUnwrappingTest#validate_wrapper_if_unwrapping_disabled_per_constraint_for_generic_container now passes
ValueExtractionUnwrappingTest#validate_wrapper_if_unwrapping_disabled_per_constraint_for_non_generic_container now passes
ValueExtractionUnwrappingTest#validate_wrapper_itself_if_there_is_no_unwrapping now passes
Tests run: 981, Failures: 4, Errors: 0, Skipped: 840
```

The three others are M4 tests, about value extraction. Their fixture happens to put `@Null` on
a wrapper, and they were failing on `@Null`, not on what they test. Without the ratchet, I
would not have known they moved; with it, the build refused to go green until the four lines
left the list:

```diff
 org.hibernate.beanvalidation.tck.tests.constraints.builtinconstraints.NotEmptyConstraintTest#testNotEmptyConstraint
-org.hibernate.beanvalidation.tck.tests.constraints.builtinconstraints.NullNotNullConstraintsTest#testNullConstraint
 org.hibernate.beanvalidation.tck.tests.constraints.builtinconstraints.SizeConstraintTest#testSizeConstraint
 ...
-org.hibernate.beanvalidation.tck.tests.valueextraction.unwrapping.ValueExtractionUnwrappingTest#validate_wrapper_if_unwrapping_disabled_per_constraint_for_generic_container
-org.hibernate.beanvalidation.tck.tests.valueextraction.unwrapping.ValueExtractionUnwrappingTest#validate_wrapper_if_unwrapping_disabled_per_constraint_for_non_generic_container
```

**141 of 981.**

## `@Size` and `@NotEmpty` on primitive arrays

*Commit `feat(constraints): @Size and @NotEmpty on primitive arrays`. Files to open:
[`SizeValidatorForIntArray.java`](../../erasmus-core/src/main/java/io/vidocq/erasmus/core/internal/constraints/SizeValidatorForIntArray.java)
(and its seven siblings),
[`SizeValidatorTest.java`](../../erasmus-core/src/test/java/io/vidocq/erasmus/core/internal/constraints/SizeValidatorTest.java)
at `primitiveArrays`, and [`BuiltinConstraints.java`](../../erasmus-core/src/main/java/io/vidocq/erasmus/core/internal/constraints/BuiltinConstraints.java).*

**Goal.** `SizeConstraintTest` puts `@Size` on every kind of array, primitive ones included:

```java
@Size(min = 1, max = 1)
private boolean[] booleanArray;
```

and Erasmus answered `UnexpectedTypeException: No ConstraintValidator found for type [Z among
[class …SizeValidatorForCharSequence, …]` — `[Z` being the JVM's name for `boolean[]`. The spec
lists arrays without distinguishing them —
[Jakarta Bean Validation 3.1, §8.13 `@Size`](https://jakarta.ee/specifications/bean-validation/3.1/jakarta-validation-spec-3.1#builtinconstraints-size):

> Supported types are: […] Array (array length is evaluated)

M1 and M2 had covered `Object[]` and documented primitive arrays as a gap. Here is why one
validator could not cover them. Follow the resolution for that field, as
`ConstraintValidatorResolver` does it (part 1 introduced it): among the candidates, keep those
whose type the field's type is assignable to:

```
field booleanArray, declared type boolean[]
  candidates for @Size: CharSequence, Collection, Map, Object[]
    boolean[] is a CharSequence?   no
    boolean[] is a Collection?     no
    boolean[] is a Map?            no
    boolean[] is an Object[]?      no — a primitive array is not an array of objects
  -> no candidate: UnexpectedTypeException
```

`String[]` is an `Object[]`, by array covariance; `boolean[]` is not, and no common
supertype short of `Object` exists for the eight primitive array types.

**What I did to get there.** One validator per primitive array type, on the project's model
of one class per (constraint, type) pair — eight for `@Size`, eight for `@NotEmpty`. The
test first, in `SizeValidatorTest`, red because none of the classes existed:

```java
assertTrue(booleans.isValid(null, null));
assertFalse(booleans.isValid(new boolean[1], null), "below min");
assertTrue(booleans.isValid(new boolean[2], null), "at min");
assertTrue(booleans.isValid(new boolean[4], null), "at max");
assertFalse(booleans.isValid(new boolean[5], null), "above max");
assertFalse(bytes.isValid(new byte[1], null));
// ... the six other primitive types
```

Then each class is the `Object[]` one with a different parameter type:

```java
public final class SizeValidatorForIntArray implements ConstraintValidator<Size, int[]> {
    // initialize: min, max, SizeValidatorSupport.validateParameters(min, max)

    @Override
    public boolean isValid(int[] value, ConstraintValidatorContext context) {
        return value == null || value.length >= min && value.length <= max;
    }
}
```

The `@NotEmpty` ones say `value != null && value.length > 0` — rejecting `null`, as the first
section made them. Sixteen near-identical files is the price of the model; the alternative,
one validator typed on `Object` that inspects the array at run time, would also have claimed
every *other* type and broken the resolution's `UnexpectedTypeException` for them.

**Proof.** The resolution now ends on a candidate:

```
field booleanArray, declared type boolean[]
  candidates for @Size: CharSequence, Collection, Map, Object[], boolean[], byte[], …
    boolean[] is a boolean[]?      yes
  -> SizeValidatorForBooleanArray
```

and the ratchet reports `SizeConstraintTest#testSizeConstraint` — and
`NotEmptyConstraintTest#testNotEmptyConstraint`, which needed both this and the first
section's `null` fix:

```
$ ./run-official-tck-bean-validation-3.1.sh
NotEmptyConstraintTest#testNotEmptyConstraint now passes
SizeConstraintTest#testSizeConstraint now passes
```

**143 of 981.**

## Every temporal type the spec lists

*Commit `feat(constraints): every temporal type of the spec for @Past and @Future`. Files to
open: [`PastValidatorForLocalTime.java`](../../erasmus-core/src/main/java/io/vidocq/erasmus/core/internal/constraints/PastValidatorForLocalTime.java)
(one of 52), [`TemporalComparisons.java`](../../erasmus-core/src/main/java/io/vidocq/erasmus/core/internal/constraints/TemporalComparisons.java),
and [`PastFutureValidatorTest.java`](../../erasmus-core/src/test/java/io/vidocq/erasmus/core/internal/constraints/PastFutureValidatorTest.java)
at `assertTemporalSemantics`.*

**Goal.** The biggest cluster of the lot: sixteen TCK tests, in `FuturePastConstraintsTest`
and the four `ClockProvider*Test`s. They put `@Past`, `@PastOrPresent`, `@Future` and
`@FutureOrPresent` on every type the spec allows — including the "relative partials", types
that only make sense relative to today:

```java
@Past
private LocalTime localTime;

@Past
private MonthDay monthDay;

@Past
private OffsetTime offsetTime;
```

Erasmus answered `No ConstraintValidator found for type java.util.Calendar`, or `java.time.LocalTime`.
M2 had implemented three types — `Instant`, `LocalDate`, `java.util.Date` — and documented the
other thirteen as a gap. The list is the spec's,
[Jakarta Bean Validation 3.1, §8.15 `@Past`](https://jakarta.ee/specifications/bean-validation/3.1/jakarta-validation-spec-3.1#builtinconstraints-past)
(and the same for §8.16 to §8.18):

> The annotated element must be an instant, date or time in the past.
> *Now* is defined by the `ClockProvider` attached to the `Validator` or `ValidatorFactory`.
> […] Supported types are: `java.util.Date`, `java.util.Calendar`, `java.time.Instant`,
> `java.time.LocalDate`, `java.time.LocalDateTime`, `java.time.LocalTime`,
> `java.time.MonthDay`, `java.time.OffsetDateTime`, `java.time.OffsetTime`,
> `java.time.Year`, `java.time.YearMonth`, `java.time.ZonedDateTime`,
> `java.time.chrono.HijrahDate`, `java.time.chrono.JapaneseDate`,
> `java.time.chrono.MinguoDate`, `java.time.chrono.ThaiBuddhistDate`

**What I did to get there.** The test first, the same eight checks for every type —
strictly before, exactly now, strictly after — against a clock fixed at
2026-06-15T12:00:00Z:

```java
@Test
void localTime() {
    LocalTime now = LocalTime.ofInstant(NOW_INSTANT, ZoneOffset.UTC);
    assertTemporalSemantics(new PastValidatorForLocalTime(), new PastOrPresentValidatorForLocalTime(),
            new FutureValidatorForLocalTime(), new FutureOrPresentValidatorForLocalTime(),
            now.minusSeconds(60), now, now.plusSeconds(60));
}
```

thirteen of them, red because none of the 52 validators existed. M2's model made the rest
mechanical: each validator only knows how to get "now" in its own type, and leaves the
comparison to `TemporalComparisons`. Here is one of the 52:

```java
public final class PastValidatorForLocalTime implements ConstraintValidator<Past, LocalTime> {

    @Override
    public boolean isValid(LocalTime value, ConstraintValidatorContext context) {
        if (value == null) {
            return true;
        }
        Clock clock = context.getClockProvider().getClock();
        return TemporalComparisons.isPast(value, LocalTime.now(clock));
    }
}
```

Step by step, for `localTime = 11:59:00` under the test's fixed clock:

```
PastValidatorForLocalTime.isValid(11:59:00, context)
  value == null?                    no
  clock = context.getClockProvider().getClock()      fixed at 2026-06-15T12:00:00Z, UTC
  LocalTime.now(clock)              = 12:00:00
  TemporalComparisons.isPast(11:59:00, 12:00:00)
    11:59:00.compareTo(12:00:00)    = -1
    -1 < 0                          -> true: valid
```

Two of the types needed more than a `now(clock)`. `Calendar` has no such factory, so
`TemporalComparisons` gained one: the clock's instant, in the clock's time zone. And the
comparison's generic bound had to loosen, from `Comparable<T>` to `Comparable<? super T>`:
`LocalDateTime` does not compare against `LocalDateTime` but against
`ChronoLocalDateTime<?>`, and `HijrahDate` against `ChronoLocalDate` — with the old bound,
neither type could be passed to `isPast`.

**Proof.** The ratchet reported nineteen tests — the sixteen expected, and three more:

```
$ ./run-official-tck-bean-validation-3.1.sh
ClockProviderFutureOrPresentTest#clockProviderIsUsed now passes
ClockProviderFutureOrPresentTest#clockProviderIsUsedForRelativePartials now passes
...
FuturePastConstraintsTest#testPastOrPresentConstraintForRelativePartial now passes
ConstraintValidatorFactorySpecifiedInValidationXmlTest#testConstraintValidatorFactorySpecifiedInValidationXml now passes
ConstraintValidatorFactorySpecifiedInValidationXmlTest#testConstraintValidatorFactorySpecifiedInValidationXmlCanBeOverridden now passes
MessageInterpolatorSpecifiedInValidationXmlTest#testMessageInterpolatorSpecifiedInValidationXmlCanBeOverridden now passes
Tests run: 981, Failures: 19, Errors: 0, Skipped: 819
```

Those three are `xmlconfiguration` tests — M10 — and Erasmus does not read `validation.xml`
at all, so I looked before deleting their lines. The two `…CanBeOverridden` tests override the
XML through the API and pass for real. The third does not prove what its name says. It
validates a bean, and asserts only if that throws:

```java
try {
    Validator validator = TestUtil.getValidatorUnderTest();
    validator.validate( new User() );
}
catch ( ValidationException e ) {
    assertTrue(
            XmlDefinedConstraintValidatorFactory.numberOfIsReachableCalls > 0,
            "The factory should have been called at least once if it was properly picked up by xml configuration."
    );
}
```

`User` has temporal fields. Until this commit, `validate` threw on them, the assertion ran
and failed; now `validate` returns, and the test passes without checking anything. The ratchet
still wants its line deleted — it passes — so the warning went into `ROADMAP.md`, under M10's
TCK slice: M10 must check that this test really exercises the XML-configured factory, not take
its green for granted. All nineteen lines left the list: **162 of 981.**

## An exception from a validator must reach the caller as a `ValidationException`

*Commit `fix: an exception from a ConstraintValidator reaches the caller as a ValidationException`.
Files to open: [`ErasmusValidator.java`](../../erasmus-core/src/main/java/io/vidocq/erasmus/core/internal/ErasmusValidator.java)
at `evaluateOwnValidator`, and
[`ConstraintValidatorExceptionsTest.java`](../../erasmus-core/src/test/java/io/vidocq/erasmus/core/internal/ConstraintValidatorExceptionsTest.java).*

**Goal.** `ClockProviderTest#testClockProviderExceptionsGetWrappedInValidationException`
configures a clock provider that throws, and validates a `@Past` field:

```java
private static class ExceptionThrowingClockProvider implements ClockProvider {

    @Override
    public Clock getClock() {
        throw new RuntimeException( "This clock provider throws an exception that should be wrapped in a ValidationException" );
    }
}
```

The test expects a `ValidationException`; Erasmus let the `RuntimeException` through as it
was. The rule is in the spec's exception model —
[Jakarta Bean Validation 3.1, §10 *Exception model*](https://jakarta.ee/specifications/bean-validation/3.1/jakarta-validation-spec-3.1#exception):

> Other exceptions raised by Jakarta Validation are or inherit from the runtime exception
> `jakarta.validation.ValidationException`. Exception cases are described in their respective
> sections but include (non exhaustive list): […] error when retrieving, initializing,
> executing `ConstraintValidator`s

The clock provider is called from inside `isValid`, so its exception is an error "executing"
a validator.

**What I did to get there.** Erasmus's own test first, end to end, with the same throwing
clock under a `@Past` field, and a second case — a custom validator whose `isValid` throws:

```java
ValidationException thrown = assertThrows(ValidationException.class, () -> validator.validate(new Event()));
assertSame(CLOCK_FAILURE, thrown.getCause(), "the original exception is kept as the cause");
```

Red, both:

```
$ cd erasmus-core && ../mvnw -ntp test -Dtest=ConstraintValidatorExceptionsTest
org.opentest4j.AssertionFailedError: Unexpected exception type thrown, expected: <jakarta.validation.ValidationException> but was: <java.lang.IllegalStateException>
org.opentest4j.AssertionFailedError: Unexpected exception type thrown, expected: <jakarta.validation.ValidationException> but was: <java.lang.IllegalStateException>
```

The fix sits where a validator is obtained, initialized and run, in `evaluateOwnValidator`:

```java
try {
    ConstraintValidator<A, Object> validator =
            (ConstraintValidator<A, Object>) constraintValidatorFactory.getInstance(validatorClass);
    try {
        validator.initialize(descriptor.getAnnotation());
        valid = validator.isValid(value, context);
    } finally {
        constraintValidatorFactory.releaseInstance(validator);
    }
} catch (ValidationException e) {
    throw e;
} catch (RuntimeException e) {
    throw new ValidationException("Unexpected exception while running " + validatorClass.getName()
            + " for @" + descriptor.getAnnotation().annotationType().getSimpleName()
            + " on " + propertyPath, e);
}
```

Step by step, for the TCK's case:

```
evaluateOwnValidator(@Past on birthday)
  getInstance(PastValidatorForInstant)          ok
  initialize(@Past)                              ok
  isValid(birthday, context)
    context.getClockProvider().getClock()
      -> RuntimeException("This clock provider throws an exception …")
  finally: releaseInstance(validator)
  catch (ValidationException)?                   no, a plain RuntimeException
  catch (RuntimeException e)                     -> new ValidationException("Unexpected exception
                                                    while running …PastValidatorForInstant for
                                                    @Past on birthday", e)
```

Two details matter. A `ValidationException` passes through untouched, so that one already in
the right shape — an `UnexpectedTypeException`, say — is not wrapped a second time. And
`releaseInstance` runs only for an instance that was actually obtained: if `getInstance`
itself fails, there is nothing to release.

**Proof.** The unit tests go green, and the ratchet reported three tests:

```
$ ./run-official-tck-bean-validation-3.1.sh
ClockProviderTest#testClockProviderExceptionsGetWrappedInValidationException now passes
CustomConstraintValidatorTest#testRuntimeExceptionFromInitializeIsWrapped now passes
CustomConstraintValidatorTest#testValidationExceptionIsThrownInCaseFactoryReturnsNull now passes
```

The two others check the same rule from the other two places the spec names: an exception
from `initialize`, and a `ConstraintValidatorFactory` that returns `null` — whose
`NullPointerException` now leaves as a `ValidationException` too. With their lines gone:

```
$ ./run-official-tck-bean-validation-3.1.sh
[INFO] Tests run: 981, Failures: 0, Errors: 0, Skipped: 816
Maven exit status: 0
...
      165      816  TOTAL (981 run)
```

## What Claude proposed, and what I decided

When I said "let's start lot 1" (in French, like most of our exchanges), Claude did not start
from the plan's wording but from the failures: it listed the 23 TCK tests of the lot's
packages with their causes, and grouped them into the five clusters above. Two items of the
plan did not survive that list.

The first was "`@Min` rejecting `Double`", which the plan — written by Claude in part 5, from
the first run's error messages — listed as a gap. It is not one:
the spec's `@Min` says "`double` and `float` are not supported due to rounding errors". The
three TCK tests that fail on it are message-interpolation tests whose fixture puts `@Min` on a
`Double` — lot 3's problem, not this one. `ROADMAP.md` now says so.

The second is `BuiltinValidatorOverrideTest#testXmlConfiguredValidatorConfigurationHasPrecedence`,
in the built-in constraints' own package, which needs `validation.xml`. It stays listed, as
M10's.

Along the way, Claude wrote Erasmus's own unit test first every time, and let the ratchet
decide what else had moved — which is how the three M4 tests under `@Null` and the vacuous XML
test surfaced; neither was in the plan. It also caught, while adding `@Null`, that
`NotNullValidator`'s Javadoc still called it "the only constraint responsible for rejecting
`null`", and folded that fix into the E-001 commit, where it belongs, rather than leaving it
in the `@Null` one. Every commit was rebuilt on its own, with the ratchet, before the branch
was pushed.

## Where it stands now

- **165 of 981 TCK tests pass**, up from 135; `tck-known-failures.txt` lost 30 lines in five
  commits, each one deleting the lines of the tests it turned green.
- `E-001` is fixed: `@NotBlank` and `@NotEmpty` reject `null`, and `CLAUDE.md` rule 3 names
  the three constraints that do.
- `@Null` has a validator; `@Size` and `@NotEmpty` accept every primitive array type;
  `@Past`, `@PastOrPresent`, `@Future` and `@FutureOrPresent` accept all sixteen temporal
  types of the spec. Both M2 gaps are closed.
- An exception from a `ConstraintValidator`, its factory or its clock reaches the caller as a
  `ValidationException`, with the original as its cause.
- 107 unit tests in `erasmus-core`'s module-path run, plus `ClassPathBootstrapTest`.
- Left in lot 1's packages: one test, which needs `validation.xml` (M10).

## What's next

Lot 2: constraint definitions — about 35 TCK tests in `invalidconstraintdefinitions`,
`validatorresolution`, `constraintcomposition` and `customconstraint`, which all come down to
throwing the right exception, `ConstraintDefinitionException` or `UnexpectedTypeException`,
when a constraint is declared wrong. That is engine work rather than one validator per type:
the next post will need more step-by-step walks than this one.
