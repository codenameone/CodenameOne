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
package com.codename1.maven.processors;

import com.codename1.maven.annotations.AnnotatedClass;
import com.codename1.maven.annotations.AnnotationValues;
import com.codename1.maven.annotations.MethodInfo;
import com.codename1.maven.annotations.ProcessorContext;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.objectweb.asm.Type;

/// `@GraphQlExceptionHandler` methods, on a GraphQL controller or a
/// `@ControllerAdvice` bean, compiled to a `DataFetcherExceptionResolver`
/// whose body is an `instanceof` chain ordered deepest declared type first --
/// the precedence [BackendExceptionHandlers] gives REST handlers, decided at
/// build time the same way.
final class BackendGraphQlHandlers {
    static final String GRAPHQL_EXCEPTION_HANDLER = BackendExceptionHandlers.PKG
            + "GraphQlExceptionHandler;";
    private static final String GQL = "com.codename1.backend.graphql.";
    private static final String ENV = GQL + "DataFetchingEnvironment";
    private static final String ERROR = GQL + "GraphQLError";

    private static final class Handler {
        String exception;
        int depth;
        int declared;
        String call;
    }

    private BackendGraphQlHandlers() {
    }

    /// Whether `cls` declares any `@GraphQlExceptionHandler` method.
    static boolean has(AnnotatedClass cls) {
        if (cls == null) {
            return false;
        }
        for (MethodInfo m : cls.getMethods()) {
            if (m.getAnnotation(GRAPHQL_EXCEPTION_HANDLER) != null) {
                return true;
            }
        }
        return false;
    }

    /// The generated adapter of an advice class's GraphQL handlers.
    static String adviceAdapterName(String binary) {
        String pkg = RestClientAnnotationProcessor.packageOf(binary);
        String simple = binary.substring(pkg.length() == 0 ? 0 : pkg.length() + 1)
                .replace('$', '_') + "Cn1GraphQlAdvice";
        return pkg.length() == 0 ? simple : pkg + "." + simple;
    }

    /// A `DataFetcherExceptionResolver` expression over the local `impl` (of
    /// `cls`'s type), or null after reporting an error.
    static String resolver(ProcessorContext ctx, AnnotatedClass cls) {
        List<Handler> handlers = collect(ctx, cls);
        if (handlers == null) {
            return null;
        }
        StringBuilder sb = new StringBuilder();
        sb.append("new ").append(GQL).append("DataFetcherExceptionResolver() {\n");
        sb.append("            @SuppressWarnings({\"unchecked\", \"rawtypes\"})\n");
        sb.append("            public java.util.List<").append(ERROR)
          .append("> resolveException(Throwable failure, ").append(ENV).append(" env) {\n");
        for (Handler h : handlers) {
            sb.append("                if (failure instanceof ")
              .append(h.exception.replace('$', '.')).append(") {\n");
            // A handler may declare checked exceptions, which the resolver's
            // interface does not: rethrown unchecked, as a failure in a handler.
            sb.append("                try {\n");
            sb.append(h.call);
            sb.append("                } catch (RuntimeException cn1Unchecked) {\n"
                    + "                    throw cn1Unchecked;\n"
                    + "                } catch (Exception cn1Checked) {\n"
                    + "                    throw new RuntimeException(cn1Checked);\n"
                    + "                }\n");
            sb.append("                }\n");
        }
        sb.append("                return null;\n            }\n        }");
        return sb.toString();
    }

    /// The whole adapter class for an advice bean.
    static String adviceAdapter(ProcessorContext ctx, AnnotatedClass cls) {
        String expr = resolver(ctx, cls);
        if (expr == null) {
            return null;
        }
        String binary = adviceAdapterName(cls.getBinaryName());
        String name = binary.substring(binary.lastIndexOf('.') + 1);
        String pkg = RestClientAnnotationProcessor.packageOf(binary);
        String type = cls.getSourceName();
        StringBuilder sb = new StringBuilder();
        if (pkg.length() > 0) {
            sb.append("package ").append(pkg).append(";\n\n");
        }
        sb.append("// Generated from the @GraphQlExceptionHandler methods of ")
          .append(cls.getBinaryName()).append(". Do not edit.\n");
        sb.append("@com.codename1.backend.annotations.Generated\n");
        sb.append("public final class ").append(name).append(" implements ").append(GQL)
          .append("DataFetcherExceptionResolver {\n");
        sb.append("    private final ").append(GQL).append("DataFetcherExceptionResolver chain;\n\n");
        sb.append("    public ").append(name).append("(final ").append(type).append(" impl) {\n");
        sb.append("        this.chain = ").append(expr).append(";\n    }\n\n");
        sb.append("    public java.util.List<").append(ERROR)
          .append("> resolveException(Throwable failure, ").append(ENV).append(" env) {\n");
        sb.append("        return chain.resolveException(failure, env);\n    }\n}\n");
        return sb.toString();
    }

    private static List<Handler> collect(ProcessorContext ctx, AnnotatedClass cls) {
        List<Handler> out = new ArrayList<Handler>();
        Set<String> seen = new HashSet<String>();
        int declared = 0;
        for (MethodInfo m : cls.getMethods()) {
            AnnotationValues a = m.getAnnotation(GRAPHQL_EXCEPTION_HANDLER);
            if (a == null) {
                continue;
            }
            String where = cls.getBinaryName() + "." + m.getName();
            if (!m.isPublic() || m.isStatic()) {
                ctx.error(cls, "@GraphQlExceptionHandler " + where + " must be a public "
                        + "instance method: the generated code calls it from another class");
                return null;
            }
            Type[] params = Type.getArgumentTypes(m.getDescriptor());
            StringBuilder args = new StringBuilder();
            String exceptionParam = null;
            for (int i = 0; i < params.length; i++) {
                String t = params[i].getClassName();
                if (i > 0) {
                    args.append(", ");
                }
                if (ENV.equals(t)) {
                    args.append("env");
                } else if (exceptionParam == null && params[i].getSort() == Type.OBJECT) {
                    exceptionParam = t;
                    args.append("(").append(t.replace('$', '.')).append(") failure");
                } else {
                    ctx.error(cls, "@GraphQlExceptionHandler " + where + " takes a " + t
                            + ". A handler takes the exception and the "
                            + "DataFetchingEnvironment, in any order, and nothing else");
                    return null;
                }
            }
            List<String> types = new ArrayList<String>();
            Object value = a.get("value");
            if (value instanceof List) {
                for (Object o : (List<?>) value) {
                    if (o instanceof Type) {
                        types.add(((Type) o).getClassName());
                    }
                }
            }
            if (types.isEmpty()) {
                if (exceptionParam == null) {
                    ctx.error(cls, "@GraphQlExceptionHandler " + where + " names no exception "
                            + "and takes none; say which it handles");
                    return null;
                }
                types.add(exceptionParam);
            }
            String call = invocation(ctx, cls, m, args.toString(), where);
            if (call == null) {
                return null;
            }
            for (String type : types) {
                List<String> chain = BackendExceptionHandlers.superChain(ctx, type);
                if (chain == null || !chain.contains("java.lang.Throwable")) {
                    ctx.error(cls, "@GraphQlExceptionHandler " + where + " handles " + type
                            + ", which the build cannot resolve as an exception");
                    return null;
                }
                if (exceptionParam != null && !chain.contains(exceptionParam)) {
                    ctx.error(cls, "@GraphQlExceptionHandler " + where + " handles " + type
                            + " but its parameter is a " + exceptionParam + ", which it is not");
                    return null;
                }
                if (!seen.add(type)) {
                    ctx.error(cls, "Two @GraphQlExceptionHandler methods of "
                            + cls.getBinaryName() + " handle " + type
                            + "; which one answers would be a guess");
                    return null;
                }
                Handler h = new Handler();
                h.exception = type;
                h.depth = chain.size();
                h.declared = declared++;
                h.call = call;
                out.add(h);
            }
        }
        Collections.sort(out, new Comparator<Handler>() {
            @Override
            public int compare(Handler x, Handler y) {
                return x.depth != y.depth ? y.depth - x.depth : x.declared - y.declared;
            }
        });
        return out;
    }

    private static String invocation(ProcessorContext ctx, AnnotatedClass cls, MethodInfo m,
                                     String args, String where) {
        Type ret = Type.getReturnType(m.getDescriptor());
        String call = "impl." + m.getName() + "(" + args + ")";
        String in = "                    ";
        if (ret.getSort() == Type.VOID) {
            return in + call + ";\n" + in + "return java.util.Collections.emptyList();\n";
        }
        String name = ret.getClassName();
        if (ERROR.equals(name)) {
            return in + ERROR + " error = " + call + ";\n" + in
                    + "return error == null ? null : java.util.Collections.singletonList(error);\n";
        }
        if ("java.util.List".equals(name) || "java.util.Collection".equals(name)
                || "java.util.ArrayList".equals(name)) {
            return in + "java.util.Collection errors = " + call + ";\n" + in
                    + "return errors == null ? null : new java.util.ArrayList(errors);\n";
        }
        ctx.error(cls, "@GraphQlExceptionHandler " + where + " returns " + name
                + "; it returns a GraphQLError, a List or Collection of them, or nothing");
        return null;
    }
}
