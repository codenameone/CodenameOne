/*
 * Copyright (c) 2012, Codename One and/or its affiliates. All rights reserved.
 * DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
 * This code is free software; you can redistribute it and/or modify it
 * under the terms of the GNU General Public License version 2 only, as
 * published by the Free Software Foundation.  Codename One designates this
 * particular file as subject to the "Classpath" exception as provided
 * by Oracle in the LICENSE file that accompanied this code.
 *
 * This code is distributed in the hope that it will be useful, but WITHOUT
 * ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or
 * FITNESS FOR A PARTICULAR PURPOSE.  See the GNU General Public License
 * version 2 for more details (a copy is included in the LICENSE file that
 * accompanied this code).
 *
 * You should have received a copy of the GNU General Public License version
 * 2 along with this work; if not, write to the Free Software Foundation,
 * Inc., 51 Franklin St, Fifth Floor, Boston, MA 02110-1301 USA.
 *
 * Please contact Codename One through http://www.codenameone.com/ if you
 * need additional information or have any questions.
 */
package com.codename1.backend.annotations;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/// The same as [ControllerAdvice]; the name Spring applications use for advice
/// whose handlers answer with data rather than views.
///
/// A bean whose [ExceptionHandler] methods apply to every controller.
///
/// Several are asked in [Order] order, the unordered ones last by bean name, and
/// only after the failing controller's own handlers declined. The build writes
/// the dispatch to each handler as code; nothing is found by reflection.
@Retention(RetentionPolicy.CLASS)
@Target(ElementType.TYPE)
public @interface RestControllerAdvice {
    /// The bean name; empty for the default.
    String value() default "";

    /// Limits the advice to controllers in these packages and their
    /// subpackages; empty for every controller.
    String[] basePackages() default {};

    /// Spring's type-safe basePackages: the packages of these classes.
    Class<?>[] basePackageClasses() default {};

    /// Only controllers assignable to one of these types (a subclass, or an
    /// implementation of an interface), resolved at build time.
    Class<?>[] assignableTypes() default {};

    /// Only controllers annotated with one of these annotations.
    Class<? extends java.lang.annotation.Annotation>[] annotations() default {};
}
