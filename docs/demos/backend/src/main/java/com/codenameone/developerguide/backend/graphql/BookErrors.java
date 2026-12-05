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
package com.codenameone.developerguide.backend.graphql;

import com.codename1.backend.annotations.ControllerAdvice;
import com.codename1.backend.annotations.GraphQlExceptionHandler;
import com.codename1.backend.graphql.DataFetchingEnvironment;
import com.codename1.backend.graphql.GraphQLError;

@ControllerAdvice
public class BookErrors {
    public static class BookNotFound extends RuntimeException {
        private final String id;

        public BookNotFound(String id) {
            super("No book " + id);
            this.id = id;
        }

        public String getId() {
            return id;
        }
    }

// tag::backend-graphql-exception-handler[]
    @GraphQlExceptionHandler
    public GraphQLError notFound(BookNotFound e, DataFetchingEnvironment env) {
        return GraphQLError.newError().errorType(GraphQLError.ErrorType.NOT_FOUND)
                .message("No book " + e.getId()).build();
    }
// end::backend-graphql-exception-handler[]
}
