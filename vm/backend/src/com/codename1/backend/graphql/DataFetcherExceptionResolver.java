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
package com.codename1.backend.graphql;

import java.util.List;

/// Turns an exception a resolver threw into the errors the response reports,
/// as Spring for GraphQL's interface of the same name does (synchronously:
/// there is no reactive type here).
///
/// Register one with [GraphQL.Builder#exceptionResolver(DataFetcherExceptionResolver)];
/// `@GraphQlExceptionHandler` methods compile to one. Resolvers are asked in
/// the order registered, after the failing controller's own handlers.
public interface DataFetcherExceptionResolver {
    /// The errors for `exception`, or null to let the next resolver -- and
    /// finally the built-in mapping -- answer. An empty list reports no error,
    /// and the field is null.
    List<GraphQLError> resolveException(Throwable exception, DataFetchingEnvironment environment);
}
