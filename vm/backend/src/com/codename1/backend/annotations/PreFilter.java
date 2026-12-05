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

/// Removes the elements of a `Collection` or array argument for which the
/// expression is false before the method runs, with `filterObject` bound to
/// each element, as Spring Security's annotation of the same name does.
///
/// ```java
/// @PreFilter("filterObject.owner == authentication.name")
/// public void deleteAll(List<Document> documents) { ... }
/// ```
///
/// A collection is filtered in place through its iterator, as Spring does, so it
/// must be modifiable. An array is replaced by a shorter copy. With more than
/// one such argument, `filterTarget` names the one to filter.
@Retention(RetentionPolicy.CLASS)
@Target(ElementType.METHOD)
public @interface PreFilter {
    /// The expression, evaluated once per element.
    String value();

    /// The parameter to filter; needed only when more than one could be.
    String filterTarget() default "";
}
