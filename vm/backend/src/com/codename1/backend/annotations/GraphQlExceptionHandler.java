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

/// Marks a method that turns an exception a GraphQL resolver threw into the
/// response's errors, as in Spring for GraphQL.
///
/// On a `@Controller` it handles that controller's resolvers only, and is
/// consulted first; on a [ControllerAdvice] bean it handles every resolver's.
/// Among the handlers of one class, the one naming the closest superclass of
/// the thrown exception is chosen, at build time.
///
/// ```java
/// @GraphQlExceptionHandler
/// public GraphQLError notFound(BookNotFound e) {
///     return GraphQLError.newError().errorType(GraphQLError.ErrorType.NOT_FOUND)
///             .message(e.getMessage()).build();
/// }
/// ```
///
/// The method is public and may take, in any order, the exception and the
/// `com.codename1.backend.graphql.DataFetchingEnvironment`. It returns a
/// `GraphQLError`, a `List` or `Collection` of them, or null to let the next
/// handler answer; a `void` method reports no error and leaves the field null.
@Retention(RetentionPolicy.CLASS)
@Target(ElementType.METHOD)
public @interface GraphQlExceptionHandler {
    /// The exceptions handled. Empty means the method's exception parameter's type.
    Class<?>[] value() default {};
}
