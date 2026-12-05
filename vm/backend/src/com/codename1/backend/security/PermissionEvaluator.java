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
package com.codename1.backend.security;

/// Decides `hasPermission(...)` in a method-security expression, as Spring
/// Security's interface of the same name does. Declare one bean that
/// implements it; without one, every `hasPermission` is denied, as with
/// Spring's `DenyAllPermissionEvaluator`.
///
/// ```java
/// @Component
/// public class Permissions implements PermissionEvaluator {
///     public boolean hasPermission(Authentication auth, Object target, Object permission) {
///         return target instanceof Doc && ((Doc) target).getOwner().equals(auth.getName());
///     }
///     public boolean hasPermission(Authentication auth, Object id, String type,
///                                  Object permission) {
///         return false;
///     }
/// }
/// ```
public interface PermissionEvaluator {
    /// `hasPermission(target, permission)`: may the caller act on this object?
    boolean hasPermission(Authentication authentication, Object targetDomainObject,
                          Object permission);

    /// `hasPermission(id, 'Type', permission)`: may the caller act on the object
    /// of this type with this identifier, which the expression does not load?
    boolean hasPermission(Authentication authentication, Object targetId, String targetType,
                          Object permission);
}
