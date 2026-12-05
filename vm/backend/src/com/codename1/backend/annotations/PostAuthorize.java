/*
 * Copyright (c) 2026, Codename One and/or its affiliates. All rights reserved.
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

/// Checks an expression after the method returns, with `returnObject` bound to
/// what it returned, and throws `AccessDeniedException` instead of returning
/// when the expression is false, as Spring Security's annotation of the same
/// name does.
///
/// ```java
/// @PostAuthorize("returnObject.owner == authentication.name or hasRole('ADMIN')")
/// public Document load(long id) { ... }
/// ```
///
/// The expression language is [PreAuthorize]'s. `returnObject` may be passed to
/// a bean method or to `hasPermission`, or read through a chain of properties
/// (`returnObject.owner.name`), which the build resolves to public getters or
/// fields of the declared return type. The method has already run, so a
/// transaction it ran in has committed by the time access is refused.
@Retention(RetentionPolicy.CLASS)
@Target(ElementType.METHOD)
public @interface PostAuthorize {
    /// The expression.
    String value();
}
