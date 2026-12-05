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

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/// One entry of a response's `errors`, as a [DataFetcherExceptionResolver] or a
/// `@GraphQlExceptionHandler` method returns it. The location and path are the
/// failing field's and are filled in by the engine.
///
/// ```java
/// return GraphQLError.newError().errorType(GraphQLError.ErrorType.NOT_FOUND)
///         .message("No book " + e.getId()).build();
/// ```
public final class GraphQLError {
    /// The classifications Spring for GraphQL's `ErrorType` names, written as the
    /// error's `extensions.classification`.
    public enum ErrorType {
        BAD_REQUEST,
        UNAUTHORIZED,
        FORBIDDEN,
        NOT_FOUND,
        INTERNAL_ERROR
    }

    private final String message;
    private final Map<String, Object> extensions;

    private GraphQLError(String message, Map<String, Object> extensions) {
        this.message = message;
        this.extensions = extensions;
    }

    /// A builder with no message and the classification `DataFetchingException`.
    public static Builder newError() {
        return new Builder();
    }

    public String getMessage() {
        return message;
    }

    /// The error's `extensions`, `classification` included.
    public Map<String, Object> getExtensions() {
        return Collections.unmodifiableMap(extensions);
    }

    /// Builds a [GraphQLError].
    public static final class Builder {
        private String message;
        private final Map<String, Object> extensions = new LinkedHashMap<String, Object>();

        Builder() {
            extensions.put("classification", "DataFetchingException");
        }

        public Builder message(String message) {
            this.message = message;
            return this;
        }

        public Builder errorType(ErrorType type) {
            extensions.put("classification", type == null ? "DataFetchingException"
                    : type.name());
            return this;
        }

        /// A classification of your own, such as `"CONFLICT"`.
        public Builder errorType(String classification) {
            extensions.put("classification", classification);
            return this;
        }

        public Builder extension(String key, Object value) {
            extensions.put(key, value);
            return this;
        }

        public GraphQLError build() {
            return new GraphQLError(message == null ? "" : message,
                    new LinkedHashMap<String, Object>(extensions));
        }
    }
}
