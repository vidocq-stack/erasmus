/*
 * Copyright (c) 2026 Yann Blazart, Antoine Sabot-Durand and the Vidocq contributors
 *
 * This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License 2.0 which is available at
 * https://www.eclipse.org/legal/epl-2.0/
 *
 * This Source Code may also be made available under the following Secondary
 * Licenses when the conditions for such availability set forth in the Eclipse
 * Public License, v. 2.0 are satisfied: GNU General Public License, version 2
 * or any later version, which is available at
 * https://www.gnu.org/licenses/old-licenses/gpl-2.0.html
 *
 * It is also made available under the European Union Public Licence v. 1.2,
 * which is available at
 * https://joinup.ec.europa.eu/collection/eupl/eupl-text-eupl-12
 *
 * SPDX-License-Identifier: EPL-2.0 OR EUPL-1.2 OR GPL-2.0-or-later
 */
package io.vidocq.erasmus.core.internal.constraints;

import jakarta.validation.ClockProvider;
import jakarta.validation.ConstraintValidatorContext;
import org.junit.jupiter.api.Test;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.constraints.Future;
import jakarta.validation.constraints.FutureOrPresent;
import jakarta.validation.constraints.Past;
import jakarta.validation.constraints.PastOrPresent;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.MonthDay;
import java.time.OffsetDateTime;
import java.time.OffsetTime;
import java.time.Year;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.chrono.HijrahDate;
import java.time.chrono.JapaneseDate;
import java.time.chrono.MinguoDate;
import java.time.chrono.ThaiBuddhistDate;
import java.time.temporal.ChronoUnit;
import java.util.Calendar;
import java.util.Date;
import java.util.GregorianCalendar;
import java.util.TimeZone;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Bean Validation 3.1 built-in constraints: {@code @Past}/{@code @PastOrPresent}/
 * {@code @Future}/{@code @FutureOrPresent}, for every temporal type the spec lists (§8.15 to
 * §8.18), against a fixed clock: 2026-06-15T12:00:00Z.
 */
class PastFutureValidatorTest {

    private static final Instant NOW_INSTANT = Instant.parse("2026-06-15T12:00:00Z");
    private static final ConstraintValidatorContext FIXED_NOW = fixedClockContext(NOW_INSTANT);

    private static ConstraintValidatorContext fixedClockContext(Instant instant) {
        Clock clock = Clock.fixed(instant, ZoneOffset.UTC);
        ClockProvider clockProvider = () -> clock;
        return new ConstraintValidatorContext() {
            @Override
            public void disableDefaultConstraintViolation() {
                throw new UnsupportedOperationException();
            }

            @Override
            public String getDefaultConstraintMessageTemplate() {
                throw new UnsupportedOperationException();
            }

            @Override
            public ClockProvider getClockProvider() {
                return clockProvider;
            }

            @Override
            public ConstraintViolationBuilder buildConstraintViolationWithTemplate(String messageTemplate) {
                throw new UnsupportedOperationException();
            }

            @Override
            public <T> T unwrap(Class<T> type) {
                throw new UnsupportedOperationException();
            }
        };
    }

    @Test
    void instant() {
        Instant past = NOW_INSTANT.minusSeconds(60);
        Instant future = NOW_INSTANT.plusSeconds(60);

        assertTrue(new PastValidatorForInstant().isValid(past, FIXED_NOW));
        assertFalse(new PastValidatorForInstant().isValid(future, FIXED_NOW));
        assertFalse(new PastValidatorForInstant().isValid(NOW_INSTANT, FIXED_NOW), "exactly now is not strictly past");

        assertTrue(new PastOrPresentValidatorForInstant().isValid(NOW_INSTANT, FIXED_NOW));
        assertFalse(new PastOrPresentValidatorForInstant().isValid(future, FIXED_NOW));

        assertTrue(new FutureValidatorForInstant().isValid(future, FIXED_NOW));
        assertFalse(new FutureValidatorForInstant().isValid(NOW_INSTANT, FIXED_NOW));

        assertTrue(new FutureOrPresentValidatorForInstant().isValid(NOW_INSTANT, FIXED_NOW));
        assertFalse(new FutureOrPresentValidatorForInstant().isValid(past, FIXED_NOW));

        assertTrue(new PastValidatorForInstant().isValid(null, FIXED_NOW), "null is trivially valid");
    }

    @Test
    void localDate() {
        LocalDate today = LocalDate.ofInstant(NOW_INSTANT, ZoneOffset.UTC);
        LocalDate yesterday = today.minusDays(1);
        LocalDate tomorrow = today.plusDays(1);

        assertTrue(new PastValidatorForLocalDate().isValid(yesterday, FIXED_NOW));
        assertFalse(new PastValidatorForLocalDate().isValid(today, FIXED_NOW));

        assertTrue(new PastOrPresentValidatorForLocalDate().isValid(today, FIXED_NOW));
        assertFalse(new PastOrPresentValidatorForLocalDate().isValid(tomorrow, FIXED_NOW));

        assertTrue(new FutureValidatorForLocalDate().isValid(tomorrow, FIXED_NOW));
        assertFalse(new FutureValidatorForLocalDate().isValid(today, FIXED_NOW));

        assertTrue(new FutureOrPresentValidatorForLocalDate().isValid(today, FIXED_NOW));
        assertFalse(new FutureOrPresentValidatorForLocalDate().isValid(yesterday, FIXED_NOW));
    }

    @Test
    void utilDate() {
        Date past = Date.from(NOW_INSTANT.minusSeconds(60));
        Date future = Date.from(NOW_INSTANT.plusSeconds(60));

        assertTrue(new PastValidatorForDate().isValid(past, FIXED_NOW));
        assertFalse(new PastValidatorForDate().isValid(future, FIXED_NOW));

        assertTrue(new FutureValidatorForDate().isValid(future, FIXED_NOW));
        assertFalse(new FutureValidatorForDate().isValid(past, FIXED_NOW));

        assertTrue(new PastOrPresentValidatorForDate().isValid(Date.from(NOW_INSTANT), FIXED_NOW));
        assertTrue(new FutureOrPresentValidatorForDate().isValid(Date.from(NOW_INSTANT), FIXED_NOW));
    }

    @Test
    void localDateTime() {
        LocalDateTime now = LocalDateTime.ofInstant(NOW_INSTANT, ZoneOffset.UTC);
        assertTemporalSemantics(new PastValidatorForLocalDateTime(), new PastOrPresentValidatorForLocalDateTime(),
                new FutureValidatorForLocalDateTime(), new FutureOrPresentValidatorForLocalDateTime(),
                now.minusSeconds(60), now, now.plusSeconds(60));
    }

    @Test
    void localTime() {
        LocalTime now = LocalTime.ofInstant(NOW_INSTANT, ZoneOffset.UTC);
        assertTemporalSemantics(new PastValidatorForLocalTime(), new PastOrPresentValidatorForLocalTime(),
                new FutureValidatorForLocalTime(), new FutureOrPresentValidatorForLocalTime(),
                now.minusSeconds(60), now, now.plusSeconds(60));
    }

    @Test
    void monthDay() {
        MonthDay now = MonthDay.of(6, 15);
        assertTemporalSemantics(new PastValidatorForMonthDay(), new PastOrPresentValidatorForMonthDay(),
                new FutureValidatorForMonthDay(), new FutureOrPresentValidatorForMonthDay(),
                MonthDay.of(6, 14), now, MonthDay.of(6, 16));
    }

    @Test
    void offsetDateTime() {
        OffsetDateTime now = OffsetDateTime.ofInstant(NOW_INSTANT, ZoneOffset.UTC);
        assertTemporalSemantics(new PastValidatorForOffsetDateTime(), new PastOrPresentValidatorForOffsetDateTime(),
                new FutureValidatorForOffsetDateTime(), new FutureOrPresentValidatorForOffsetDateTime(),
                now.minusSeconds(60), now, now.plusSeconds(60));
    }

    @Test
    void offsetTime() {
        OffsetTime now = OffsetTime.ofInstant(NOW_INSTANT, ZoneOffset.UTC);
        assertTemporalSemantics(new PastValidatorForOffsetTime(), new PastOrPresentValidatorForOffsetTime(),
                new FutureValidatorForOffsetTime(), new FutureOrPresentValidatorForOffsetTime(),
                now.minusSeconds(60), now, now.plusSeconds(60));
    }

    @Test
    void year() {
        Year now = Year.of(2026);
        assertTemporalSemantics(new PastValidatorForYear(), new PastOrPresentValidatorForYear(),
                new FutureValidatorForYear(), new FutureOrPresentValidatorForYear(),
                Year.of(2025), now, Year.of(2027));
    }

    @Test
    void yearMonth() {
        YearMonth now = YearMonth.of(2026, 6);
        assertTemporalSemantics(new PastValidatorForYearMonth(), new PastOrPresentValidatorForYearMonth(),
                new FutureValidatorForYearMonth(), new FutureOrPresentValidatorForYearMonth(),
                YearMonth.of(2026, 5), now, YearMonth.of(2026, 7));
    }

    @Test
    void zonedDateTime() {
        ZonedDateTime now = ZonedDateTime.ofInstant(NOW_INSTANT, ZoneOffset.UTC);
        assertTemporalSemantics(new PastValidatorForZonedDateTime(), new PastOrPresentValidatorForZonedDateTime(),
                new FutureValidatorForZonedDateTime(), new FutureOrPresentValidatorForZonedDateTime(),
                now.minusSeconds(60), now, now.plusSeconds(60));
    }

    @Test
    void calendar() {
        Calendar now = calendarAt(NOW_INSTANT);
        assertTemporalSemantics(new PastValidatorForCalendar(), new PastOrPresentValidatorForCalendar(),
                new FutureValidatorForCalendar(), new FutureOrPresentValidatorForCalendar(),
                calendarAt(NOW_INSTANT.minusSeconds(60)), now, calendarAt(NOW_INSTANT.plusSeconds(60)));
    }

    @Test
    void hijrahDate() {
        HijrahDate now = HijrahDate.from(LocalDate.of(2026, 6, 15));
        assertTemporalSemantics(new PastValidatorForHijrahDate(), new PastOrPresentValidatorForHijrahDate(),
                new FutureValidatorForHijrahDate(), new FutureOrPresentValidatorForHijrahDate(),
                now.minus(1, ChronoUnit.DAYS), now, now.plus(1, ChronoUnit.DAYS));
    }

    @Test
    void japaneseDate() {
        JapaneseDate now = JapaneseDate.from(LocalDate.of(2026, 6, 15));
        assertTemporalSemantics(new PastValidatorForJapaneseDate(), new PastOrPresentValidatorForJapaneseDate(),
                new FutureValidatorForJapaneseDate(), new FutureOrPresentValidatorForJapaneseDate(),
                now.minus(1, ChronoUnit.DAYS), now, now.plus(1, ChronoUnit.DAYS));
    }

    @Test
    void minguoDate() {
        MinguoDate now = MinguoDate.from(LocalDate.of(2026, 6, 15));
        assertTemporalSemantics(new PastValidatorForMinguoDate(), new PastOrPresentValidatorForMinguoDate(),
                new FutureValidatorForMinguoDate(), new FutureOrPresentValidatorForMinguoDate(),
                now.minus(1, ChronoUnit.DAYS), now, now.plus(1, ChronoUnit.DAYS));
    }

    @Test
    void thaiBuddhistDate() {
        ThaiBuddhistDate now = ThaiBuddhistDate.from(LocalDate.of(2026, 6, 15));
        assertTemporalSemantics(new PastValidatorForThaiBuddhistDate(), new PastOrPresentValidatorForThaiBuddhistDate(),
                new FutureValidatorForThaiBuddhistDate(), new FutureOrPresentValidatorForThaiBuddhistDate(),
                now.minus(1, ChronoUnit.DAYS), now, now.plus(1, ChronoUnit.DAYS));
    }

    /** The same eight checks for every type: strictly before, exactly now, strictly after. */
    private static <T> void assertTemporalSemantics(ConstraintValidator<Past, T> past,
            ConstraintValidator<PastOrPresent, T> pastOrPresent, ConstraintValidator<Future, T> future,
            ConstraintValidator<FutureOrPresent, T> futureOrPresent, T before, T now, T after) {
        assertTrue(past.isValid(before, FIXED_NOW), "@Past accepts a value before now");
        assertFalse(past.isValid(now, FIXED_NOW), "@Past rejects exactly now");
        assertFalse(past.isValid(after, FIXED_NOW), "@Past rejects a value after now");
        assertTrue(pastOrPresent.isValid(now, FIXED_NOW), "@PastOrPresent accepts exactly now");
        assertFalse(pastOrPresent.isValid(after, FIXED_NOW), "@PastOrPresent rejects a value after now");
        assertTrue(future.isValid(after, FIXED_NOW), "@Future accepts a value after now");
        assertFalse(future.isValid(now, FIXED_NOW), "@Future rejects exactly now");
        assertTrue(futureOrPresent.isValid(now, FIXED_NOW), "@FutureOrPresent accepts exactly now");
        assertFalse(futureOrPresent.isValid(before, FIXED_NOW), "@FutureOrPresent rejects a value before now");
        assertTrue(past.isValid(null, FIXED_NOW), "null is valid");
    }

    private static Calendar calendarAt(Instant instant) {
        Calendar calendar = new GregorianCalendar(TimeZone.getTimeZone(ZoneOffset.UTC));
        calendar.setTimeInMillis(instant.toEpochMilli());
        return calendar;
    }
}
