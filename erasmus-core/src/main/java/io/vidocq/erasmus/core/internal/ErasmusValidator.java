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

import io.vidocq.erasmus.core.internal.metadata.BeanMetadata;
import io.vidocq.erasmus.core.internal.metadata.ConstraintDescriptorImpl;
import io.vidocq.erasmus.core.internal.metadata.ConstraintMetadataBuilder;
import io.vidocq.erasmus.core.internal.metadata.PropertyMetadata;
import jakarta.validation.ClockProvider;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorFactory;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.MessageInterpolator;
import jakarta.validation.ParameterNameProvider;
import jakarta.validation.TraversableResolver;
import jakarta.validation.ValidationException;
import jakarta.validation.Validator;
import jakarta.validation.executable.ExecutableValidator;
import jakarta.validation.metadata.BeanDescriptor;
import jakarta.validation.metadata.ConstraintDescriptor;

import java.lang.annotation.Annotation;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentMap;

/**
 * Bean Validation engine: {@code @Valid} cascading with cycle detection, groups and
 * {@code @GroupSequence} short-circuiting (ROADMAP M3), plus custom constraint
 * authoring — composed constraints and {@code @ReportAsSingleViolation} (ROADMAP M2) —
 * over a reflective bean-metadata model. No container-element unwrapping yet (see M4),
 * no executable validation (see M5).
 */
final class ErasmusValidator implements Validator {

    private final MessageInterpolator messageInterpolator;
    private final TraversableResolver traversableResolver;
    private final ConstraintValidatorFactory constraintValidatorFactory;
    private final ParameterNameProvider parameterNameProvider;
    private final ClockProvider clockProvider;
    private final ConcurrentMap<Class<?>, BeanMetadata> metadataCache;

    ErasmusValidator(MessageInterpolator messageInterpolator, TraversableResolver traversableResolver,
                      ConstraintValidatorFactory constraintValidatorFactory, ParameterNameProvider parameterNameProvider,
                      ClockProvider clockProvider, ConcurrentMap<Class<?>, BeanMetadata> metadataCache) {
        this.messageInterpolator = messageInterpolator;
        this.traversableResolver = traversableResolver;
        this.constraintValidatorFactory = constraintValidatorFactory;
        this.parameterNameProvider = parameterNameProvider;
        this.clockProvider = clockProvider;
        this.metadataCache = metadataCache;
    }

    @Override
    public <T> Set<ConstraintViolation<T>> validate(T object, Class<?>... groups) {
        if (object == null) {
            throw new IllegalArgumentException("object must not be null");
        }
        @SuppressWarnings("unchecked")
        Class<T> beanClass = (Class<T>) object.getClass();

        for (List<Class<?>> effectiveGroups : GroupsSupport.resolveOrderedGroups(groups)) {
            Set<ConstraintViolation<T>> violations = new LinkedHashSet<>();
            // Fresh per group: cycle detection is scoped to (bean identity, group), not to
            // the whole call, so revisiting the same bean under a later, independent group
            // is never mistaken for a cycle.
            Set<Object> visited = Collections.newSetFromMap(new IdentityHashMap<>());
            validateGraph(object, beanClass, object, effectiveGroups, null, visited, violations);
            if (!violations.isEmpty()) {
                return violations;
            }
        }
        return Set.of();
    }

    @Override
    public <T> Set<ConstraintViolation<T>> validateProperty(T object, String propertyName, Class<?>... groups) {
        if (object == null) {
            throw new IllegalArgumentException("object must not be null");
        }
        @SuppressWarnings("unchecked")
        Class<T> beanClass = (Class<T>) object.getClass();
        PropertyMetadata property = propertyOf(beanClass, propertyName);
        Object value = property.accessor().get(object);

        for (List<Class<?>> effectiveGroups : GroupsSupport.resolveOrderedGroups(groups)) {
            Set<ConstraintViolation<T>> violations = new LinkedHashSet<>();
            validatePropertyConstraints(object, beanClass, object, property, value, effectiveGroups, violations);
            if (!violations.isEmpty()) {
                return violations;
            }
        }
        return Set.of();
    }

    @Override
    public <T> Set<ConstraintViolation<T>> validateValue(Class<T> beanType, String propertyName, Object value,
                                                           Class<?>... groups) {
        PropertyMetadata property = propertyOf(beanType, propertyName);

        for (List<Class<?>> effectiveGroups : GroupsSupport.resolveOrderedGroups(groups)) {
            Set<ConstraintViolation<T>> violations = new LinkedHashSet<>();
            // Per spec: getRootBean()/getLeafBean() legitimately return null here — there is
            // no bean instance, only a candidate value for a property not yet assigned to one.
            validatePropertyConstraints(null, beanType, null, property, value, effectiveGroups, violations);
            if (!violations.isEmpty()) {
                return violations;
            }
        }
        return Set.of();
    }

    private PropertyMetadata propertyOf(Class<?> beanClass, String propertyName) {
        BeanMetadata metadata = metadataCache.computeIfAbsent(beanClass, ConstraintMetadataBuilder::build);
        return metadata.property(propertyName)
                .orElseThrow(() -> new IllegalArgumentException(propertyName + " is not a property of " + beanClass.getName()));
    }

    /**
     * Recursive graph walk: validates every constrained property of {@code currentBean}
     * against {@code effectiveGroups}, then descends into any {@code @Valid}-cascaded
     * property whose value is non-null. {@code pathPrefix} is {@code null} at the root bean
     * itself; nested calls extend it one property segment at a time. {@code visited} guards
     * against infinite recursion on circular graphs — bean *identity*, not {@code equals()}.
     */
    private <T> void validateGraph(T rootBean, Class<T> rootBeanClass, Object currentBean,
                                    List<Class<?>> effectiveGroups, PathImpl pathPrefix,
                                    Set<Object> visited, Set<ConstraintViolation<T>> violations) {
        if (!visited.add(currentBean)) {
            return;
        }
        BeanMetadata metadata = metadataCache.computeIfAbsent(currentBean.getClass(), ConstraintMetadataBuilder::build);
        for (PropertyMetadata property : metadata.properties()) {
            Object value = property.accessor().get(currentBean);
            PathImpl propertyPath = pathPrefix == null ? PathImpl.ofProperty(property.name()) : pathPrefix.append(property.name());

            for (ConstraintDescriptorImpl<?> descriptor : property.constraints()) {
                if (!GroupsSupport.intersects(descriptor.getGroups(), effectiveGroups)) {
                    continue;
                }
                violations.addAll(evaluateConstraint(rootBean, rootBeanClass, currentBean, propertyPath,
                        property.accessor().getType(), value, descriptor));
            }

            if (property.cascaded() && value != null) {
                validateGraph(rootBean, rootBeanClass, value, effectiveGroups, propertyPath, visited, violations);
            }
        }
    }

    private <T> void validatePropertyConstraints(T rootBean, Class<T> rootBeanClass, Object leafBean,
                                                  PropertyMetadata property, Object value,
                                                  List<Class<?>> effectiveGroups, Set<ConstraintViolation<T>> violations) {
        PathImpl propertyPath = PathImpl.ofProperty(property.name());
        for (ConstraintDescriptorImpl<?> descriptor : property.constraints()) {
            if (!GroupsSupport.intersects(descriptor.getGroups(), effectiveGroups)) {
                continue;
            }
            violations.addAll(evaluateConstraint(rootBean, rootBeanClass, leafBean, propertyPath,
                    property.accessor().getType(), value, descriptor));
        }
    }

    /**
     * Evaluates one constraint descriptor — its own validator (if it has one) plus every
     * composing constraint (recursively, so a composing constraint that is itself composed
     * works with no extra code) — and returns the resulting violations. With
     * {@code @ReportAsSingleViolation}, any failure anywhere in that tree collapses into a
     * single violation carrying this descriptor's own message, instead of one violation per
     * failing part. Group membership is decided by the caller, before this method ever runs —
     * a composing constraint's own {@code groups()} is not consulted separately.
     */
    private <T, A extends Annotation> List<ConstraintViolationImpl<T>> evaluateConstraint(
            T rootBean, Class<T> rootBeanClass, Object leafBean, PathImpl propertyPath, Class<?> declaredType,
            Object value, ConstraintDescriptorImpl<A> descriptor) {

        List<ConstraintViolationImpl<T>> collected = new ArrayList<>();
        if (!descriptor.getConstraintValidatorClasses().isEmpty()) {
            collected.addAll(evaluateOwnValidator(rootBean, rootBeanClass, leafBean, propertyPath, declaredType, value, descriptor));
        }
        for (ConstraintDescriptor<?> composing : descriptor.getComposingConstraints()) {
            @SuppressWarnings("unchecked")
            ConstraintDescriptorImpl<Annotation> composingImpl = (ConstraintDescriptorImpl<Annotation>) composing;
            collected.addAll(evaluateConstraint(rootBean, rootBeanClass, leafBean, propertyPath, declaredType, value, composingImpl));
        }

        if (collected.isEmpty()) {
            return List.of();
        }
        if (descriptor.isReportAsSingleViolation()) {
            String template = descriptor.getMessageTemplate();
            String message = messageInterpolator.interpolate(template, new MessageInterpolatorContextImpl(descriptor, value));
            return List.of(new ConstraintViolationImpl<>(message, template, rootBean, rootBeanClass, leafBean, value,
                    propertyPath, descriptor));
        }
        return collected;
    }

    private <T, A extends Annotation> List<ConstraintViolationImpl<T>> evaluateOwnValidator(
            T rootBean, Class<T> rootBeanClass, Object leafBean, PathImpl propertyPath, Class<?> declaredType,
            Object value, ConstraintDescriptorImpl<A> descriptor) {

        // Resolution uses the declared (static) type when the value is null — the runtime
        // class of `null` does not exist. Every built-in validator but @NotNull, @NotEmpty and
        // @NotBlank treats null as valid, whichever candidate gets picked.
        Class<?> targetType = value != null ? value.getClass() : declaredType;
        List<Class<? extends ConstraintValidator<A, ?>>> candidates = descriptor.getConstraintValidatorClasses();
        Class<? extends ConstraintValidator<A, ?>> validatorClass = ConstraintValidatorResolver.resolve(candidates, targetType);

        ErasmusConstraintValidatorContext context = new ErasmusConstraintValidatorContext(descriptor, clockProvider);
        boolean valid;
        // §10: an error "when retrieving, initializing, executing ConstraintValidators" reaches the
        // caller as a ValidationException — whether it comes from the validator itself or from a
        // component it calls, such as the ClockProvider. One already a ValidationException passes as is.
        try {
            @SuppressWarnings("unchecked")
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
        if (valid) {
            return List.of();
        }

        List<String> templates = new ArrayList<>();
        if (!context.isDefaultConstraintViolationDisabled()) {
            templates.add(descriptor.getMessageTemplate());
        }
        templates.addAll(context.getCustomMessageTemplates());

        List<ConstraintViolationImpl<T>> result = new ArrayList<>();
        for (String template : templates) {
            String message = messageInterpolator.interpolate(template, new MessageInterpolatorContextImpl(descriptor, value));
            result.add(new ConstraintViolationImpl<>(message, template, rootBean, rootBeanClass, leafBean, value,
                    propertyPath, descriptor));
        }
        return result;
    }

    @Override
    public BeanDescriptor getConstraintsForClass(Class<?> clazz) {
        throw new UnsupportedOperationException("Constraint metadata API lands in ROADMAP M6");
    }

    @Override
    public <T> T unwrap(Class<T> type) {
        if (type.isInstance(this)) {
            return type.cast(this);
        }
        throw new ValidationException("Cannot unwrap " + getClass().getName() + " as " + type.getName());
    }

    @Override
    public ExecutableValidator forExecutables() {
        throw new UnsupportedOperationException("Executable validation lands in ROADMAP M5");
    }
}
