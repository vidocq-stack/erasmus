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
package io.vidocq.erasmus.core.internal;

import jakarta.validation.ClockProvider;
import jakarta.validation.Constraint;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import jakarta.validation.Payload;
import jakarta.validation.Validation;
import jakarta.validation.ValidationException;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import jakarta.validation.constraints.Past;
import org.junit.jupiter.api.Test;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Bean Validation 3.1 §10: exceptions raised by Jakarta Validation "are or inherit from the
 * runtime exception {@code jakarta.validation.ValidationException}", including an "error when
 * retrieving, initializing, executing {@code ConstraintValidator}s". Whatever a validator throws
 * — or a component it calls, such as the {@code ClockProvider} — reaches the caller as a
 * {@code ValidationException}, with the original as its cause.
 */
class ConstraintValidatorExceptionsTest {

    private static final RuntimeException CLOCK_FAILURE = new IllegalStateException("no clock today");
    private static final RuntimeException VALIDATOR_FAILURE = new IllegalStateException("validator bug");

    private static final class Event {
        @Past
        private final Instant at = Instant.parse("2020-01-01T00:00:00Z");
    }

    @Test
    void anExceptionFromTheClockProvider_reachesTheCallerAsAValidationException() {
        ClockProvider failing = () -> {
            throw CLOCK_FAILURE;
        };
        try (ValidatorFactory factory = Validation.byDefaultProvider().configure().clockProvider(failing)
                .buildValidatorFactory()) {
            Validator validator = factory.getValidator();

            ValidationException thrown = assertThrows(ValidationException.class, () -> validator.validate(new Event()));
            assertSame(CLOCK_FAILURE, thrown.getCause(), "the original exception is kept as the cause");
        }
    }

    @Constraint(validatedBy = AlwaysThrowsValidator.class)
    @Target(ElementType.FIELD)
    @Retention(RetentionPolicy.RUNTIME)
    public @interface AlwaysThrows {
        String message() default "never shown";

        Class<?>[] groups() default {};

        Class<? extends Payload>[] payload() default {};
    }

    public static final class AlwaysThrowsValidator implements ConstraintValidator<AlwaysThrows, String> {
        @Override
        public boolean isValid(String value, ConstraintValidatorContext context) {
            throw VALIDATOR_FAILURE;
        }
    }

    private static final class Broken {
        @AlwaysThrows
        private final String name = "anything";
    }

    @Test
    void anExceptionFromACustomValidator_reachesTheCallerAsAValidationException() {
        Validator validator = Validation.buildDefaultValidatorFactory().getValidator();

        ValidationException thrown = assertThrows(ValidationException.class, () -> validator.validate(new Broken()));
        assertSame(VALIDATOR_FAILURE, thrown.getCause());
    }
}
