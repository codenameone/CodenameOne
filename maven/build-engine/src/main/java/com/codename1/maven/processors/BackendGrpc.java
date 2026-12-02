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
package com.codename1.maven.processors;

import com.codename1.maven.annotations.AnnotatedClass;
import com.codename1.maven.annotations.AnnotationValues;
import com.codename1.maven.annotations.MethodInfo;
import org.objectweb.asm.Type;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/// The gRPC services of a backend: every `@GrpcService` bean's `@Rpc` methods,
/// checked here, and an adapter per bean that registers them on the server's
/// `GrpcServer` with direct calls. The shape of each RPC comes from its
/// signature; see `GrpcService`.
final class BackendGrpc {
    static final String GRPC_SERVICE = BackendBeans.PKG + "GrpcService;";
    static final String RPC = "Lcom/codename1/annotations/grpc/Rpc;";
    private static final String ITERATOR = "Ljava/util/Iterator;";
    private static final String OBSERVER = "Lcom/codename1/backend/grpc/StreamObserver;";
    private static final String CONTEXT = "Lcom/codename1/backend/grpc/GrpcContext;";
    private static final String G = "com.codename1.backend.grpc.";

    static final int UNARY = 0;
    static final int SERVER_STREAMING = 1;
    static final int CLIENT_STREAMING = 2;
    static final int BIDI = 3;

    /// One RPC method.
    static final class Rpc {
        final MethodInfo method;
        final String where;
        String service;
        String name;
        int kind;
        /// Binary names of the message classes.
        String request;
        String response;
        boolean context;

        Rpc(MethodInfo method, String where) {
            this.method = method;
            this.where = where;
        }
    }

    private BackendGrpc() {
    }

    static boolean isRpc(MethodInfo m) {
        return m.getAnnotation(RPC) != null;
    }

    /// The @Rpc on a method of the same name and descriptor declared by an
    /// interface `cls` or one of its superclasses implements, or null.
    private static AnnotationValues fromInterfaces(BackendBeans model, AnnotatedClass cls,
                                                   String key, int depth) {
        for (AnnotatedClass c = cls; c != null && depth < 64; depth++) {
            for (String i : c.getInterfaceInternalNames()) {
                AnnotatedClass ic = RestControllerAnnotationProcessor.resolveClass(model.ctx, i);
                if (ic == null) {
                    continue;
                }
                for (MethodInfo im : ic.getMethods()) {
                    if (key.equals(im.getName() + im.getDescriptor())
                            && im.getAnnotation(RPC) != null) {
                        return im.getAnnotation(RPC);
                    }
                }
                AnnotationValues deeper = fromInterfaces(model, ic, key, depth + 1);
                if (deeper != null) {
                    return deeper;
                }
            }
            String sup = c.getSuperInternalName();
            c = sup == null || "java/lang/Object".equals(sup) ? null
                    : RestControllerAnnotationProcessor.resolveClass(model.ctx, sup);
        }
        return null;
    }

    static void collect(BackendBeans model, BackendBeans.Bean bean) {
        AnnotatedClass cls = bean.cls;
        if (cls == null) {
            return;
        }
        AnnotationValues onClass = cls.getClassAnnotation(GRPC_SERVICE);
        if (onClass == null) {
            return;
        }
        String service = onClass.getStringOrDefault("value", "").trim();
        if (service.length() == 0) {
            model.ctx.error(cls, "@GrpcService on " + cls.getSourceName()
                    + " needs the service name, @GrpcService(\"package.Service\")");
            return;
        }
        for (MethodInfo m : model.inheritedMembers(cls)) {
            AnnotationValues a = m.getAnnotation(RPC);
            if (a == null && !m.isStatic()) {
                // An implementation of a generated service interface: the @Rpc
                // is on the interface's method, which an override never inherits.
                a = fromInterfaces(model, cls, m.getName() + m.getDescriptor(), 0);
            }
            if (a == null) {
                continue;
            }
            Rpc r = new Rpc(m, cls.getSourceName() + "." + m.getName());
            String override = a.getStringOrDefault("service", "").trim();
            r.service = override.length() > 0 ? override : service;
            r.name = a.getStringOrDefault("value", "").trim();
            if (shape(model, cls, r)) {
                bean.grpc.add(r);
            }
        }
        if (bean.grpc.isEmpty()) {
            model.ctx.error(cls, "@GrpcService " + cls.getSourceName()
                    + " has no @Rpc methods, so it would serve nothing");
        }
    }

    private static boolean shape(BackendBeans model, AnnotatedClass cls, Rpc r) {
        MethodInfo m = r.method;
        String head = "@Rpc method " + r.where;
        if (r.name.length() == 0) {
            model.ctx.error(cls, head + " needs the method name, @Rpc(\"Method\")");
            return false;
        }
        if (m.isStatic()) {
            model.ctx.error(cls, head + " is static; an RPC is an instance method of the bean");
            return false;
        }
        Type[] params = Type.getArgumentTypes(m.getDescriptor());
        String[] generic = RestClientAnnotationProcessor.parseGenericParameterSignatures(
                m.getSignature(), params.length);
        int n = params.length;
        if (n > 0 && CONTEXT.equals(params[n - 1].getDescriptor())) {
            r.context = true;
            n--;
        }
        Type ret = Type.getReturnType(m.getDescriptor());
        String usage = " Expected one of: R m(Q), void m(Q, StreamObserver<R>), "
                + "R m(Iterator<Q>), void m(Iterator<Q>, StreamObserver<R>), each optionally "
                + "followed by a GrpcContext, where Q and R are @ProtoMessage classes.";
        boolean streamIn = n >= 1 && ITERATOR.equals(params[0].getDescriptor());
        boolean streamOut = n == 2 && OBSERVER.equals(params[1].getDescriptor());
        if (n < 1 || n > 2 || (n == 2 && !streamOut)) {
            model.ctx.error(cls, head + " has a signature gRPC cannot serve." + usage);
            return false;
        }
        r.request = streamIn ? message(generic, 0) : className(params[0]);
        if (streamOut) {
            if (ret.getSort() != Type.VOID) {
                model.ctx.error(cls, head + " streams its responses to a StreamObserver, so it "
                        + "returns void.");
                return false;
            }
            r.response = message(generic, 1);
            r.kind = streamIn ? BIDI : SERVER_STREAMING;
        } else {
            if (ret.getSort() != Type.OBJECT) {
                model.ctx.error(cls, head + " returns no message." + usage);
                return false;
            }
            r.response = ret.getClassName();
            r.kind = streamIn ? CLIENT_STREAMING : UNARY;
        }
        if (r.request == null || r.response == null) {
            model.ctx.error(cls, head + " leaves a message type unnamed: declare Iterator<Q> and "
                    + "StreamObserver<R> with the message classes, not raw types.");
            return false;
        }
        if (r.request.startsWith("java.") || r.response.startsWith("java.")) {
            model.ctx.error(cls, head + " uses a JDK type as a message; gRPC messages are "
                    + "@ProtoMessage classes.");
            return false;
        }
        return true;
    }

    private static String className(Type t) {
        return t.getSort() == Type.OBJECT ? t.getClassName() : null;
    }

    private static String message(String[] generic, int index) {
        if (generic == null) {
            return null;
        }
        String arg = BackendGraphQL.typeArgument(generic[index], 0);
        if (arg != null && (arg.startsWith("+") || arg.startsWith("-"))) {
            arg = arg.substring(1);   // Iterator<? extends Q>, StreamObserver<? super R>
        }
        if (arg == null || !arg.startsWith("L")) {
            return null;
        }
        return BackendGraphQL.erase(arg).substring(1, BackendGraphQL.erase(arg).length() - 1)
                .replace('/', '.');
    }

    // ------------------------------------------------------------------- emit

    static void emit(BackendBeans model, Map<String, String> sources) {
        List<String> paths = new ArrayList<String>();
        for (BackendBeans.Bean b : model.beans) {
            for (Rpc r : b.grpc) {
                String path = "/" + r.service + "/" + r.name;
                if (paths.contains(path)) {
                    model.ctx.error(b.cls, "@Rpc method " + r.where + " serves " + path
                            + ", which another @Rpc method already serves.");
                }
                paths.add(path);
            }
        }
        if (model.ctx.hasErrors()) {
            return;
        }
        name(model);
        for (BackendBeans.Bean b : model.beans) {
            if (b.grpcAdapter != null) {
                sources.put(b.grpcAdapter, adapter(b));
            }
        }
    }

    static void name(BackendBeans model) {
        for (BackendBeans.Bean b : model.beans) {
            if (!b.grpc.isEmpty()) {
                String pkg = RestClientAnnotationProcessor.packageOf(b.type.replace('/', '.'));
                b.grpcAdapter = BackendBeans.qualify(pkg, BackendBeans.baseName(b.type) + "Cn1Grpc");
            }
        }
    }

    static boolean any(BackendBeans model) {
        for (BackendBeans.Bean b : model.beans) {
            if (b.grpcAdapter != null) {
                return true;
            }
        }
        return false;
    }

    private static String codec(String binary) {
        // ProtoMessageAnnotationProcessor writes the codec as a top-level class
        // named after the binary name, so p.Outer$Inner's is p.Outer$InnerProtoCodec.
        return binary + "ProtoCodec.INSTANCE";
    }

    static String adapter(BackendBeans.Bean b) {
        String binary = b.grpcAdapter;
        String name = binary.substring(binary.lastIndexOf('.') + 1);
        String type = b.cls.getSourceName();
        StringBuilder sb = new StringBuilder();
        String pkg = RestClientAnnotationProcessor.packageOf(binary);
        if (pkg.length() > 0) {
            sb.append("package ").append(pkg).append(";\n\n");
        }
        sb.append("// Generated from the @Rpc methods of ").append(b.cls.getBinaryName())
          .append(". Do not edit.\n");
        sb.append("@com.codename1.backend.annotations.Generated\n");
        sb.append("@SuppressWarnings({\"unchecked\", \"rawtypes\"})\n");
        sb.append("public final class ").append(name).append(" {\n");
        sb.append("    private final ").append(type).append(" target;\n\n");
        sb.append("    public ").append(name).append('(').append(type)
          .append(" target) {\n        this.target = target;\n    }\n\n");
        sb.append("    public void register(").append(G).append("GrpcServer s) {\n");
        for (Rpc r : b.grpc) {
            String call = "target." + (BackendBeans.bridged(r.method)
                    ? BackendWeaver.bridge(r.method.getName()) : r.method.getName());
            String ctx = r.context ? ", c" : "";
            String svc = BackendSources.quote(r.service);
            String mname = BackendSources.quote(r.name);
            String codecs = codec(r.request) + ", " + codec(r.response);
            switch (r.kind) {
                case UNARY:
                    sb.append("        s.add(").append(G).append("GrpcMethod.unary(").append(svc)
                      .append(", ").append(mname).append(", ").append(codecs).append(",\n")
                      .append("                new ").append(G).append("GrpcMethod.Unary() {\n")
                      .append("            public Object call(Object q, ").append(G)
                      .append("GrpcContext c) throws Exception {\n")
                      .append("                return ").append(call).append("((")
                      .append(r.request.replace('$', '.')).append(") q").append(ctx).append(");\n")
                      .append("            }\n        }));\n");
                    break;
                case SERVER_STREAMING:
                    sb.append("        s.add(").append(G).append("GrpcMethod.serverStreaming(").append(svc)
                      .append(", ").append(mname).append(", ").append(codecs).append(",\n")
                      .append("                new ").append(G).append("GrpcMethod.ServerStreaming() {\n")
                      .append("            public void call(Object q, ").append(G)
                      .append("StreamObserver o, ").append(G)
                      .append("GrpcContext c) throws Exception {\n")
                      .append("                ").append(call).append("((")
                      .append(r.request.replace('$', '.')).append(") q, o").append(ctx).append(");\n")
                      .append("            }\n        }));\n");
                    break;
                case CLIENT_STREAMING:
                    sb.append("        s.add(").append(G).append("GrpcMethod.clientStreaming(").append(svc)
                      .append(", ").append(mname).append(", ").append(codecs).append(",\n")
                      .append("                new ").append(G).append("GrpcMethod.ClientStreaming() {\n")
                      .append("            public Object call(java.util.Iterator q, ").append(G)
                      .append("GrpcContext c) throws Exception {\n")
                      .append("                return ").append(call).append("(q").append(ctx).append(");\n")
                      .append("            }\n        }));\n");
                    break;
                default:
                    sb.append("        s.add(").append(G).append("GrpcMethod.bidiStreaming(").append(svc)
                      .append(", ").append(mname).append(", ").append(codecs).append(",\n")
                      .append("                new ").append(G).append("GrpcMethod.BidiStreaming() {\n")
                      .append("            public void call(java.util.Iterator q, ").append(G)
                      .append("StreamObserver o, ").append(G)
                      .append("GrpcContext c) throws Exception {\n")
                      .append("                ").append(call).append("(q, o").append(ctx).append(");\n")
                      .append("            }\n        }));\n");
                    break;
            }
        }
        sb.append("    }\n}\n");
        return sb.toString();
    }
}
