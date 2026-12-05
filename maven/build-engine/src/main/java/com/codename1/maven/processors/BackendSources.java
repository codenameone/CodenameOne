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
import com.codename1.maven.annotations.FieldInfo;
import com.codename1.maven.annotations.MethodInfo;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;

/// The Java source of the classes generated beside a backend's own: the aspect
/// helpers the woven methods call, the task class of each `@Async` method, the
/// stand-ins for request, session and lazy beans, and the adapters that publish
/// `@McpTool` and `@ManagedResource` beans.
///
/// Source rather than bytecode because javac then writes every frame, every
/// boxing conversion and every exception table, and the result reads like code a
/// person could have written -- which is what someone debugging into it sees.
final class BackendSources {
    private static final String GENERATED = "@com.codename1.backend.annotations.Generated\n";

    private final BackendBeans beans;

    BackendSources(BackendBeans beans) {
        this.beans = beans;
    }

    // ---------------------------------------------------------------- aspects

    /// The helper class of one class's aspects, and the task class of each of its
    /// `@Async` methods.
    void aspects(BackendBeans.Aspects a, Map<String, String> out) {
        AnnotatedClass cls = a.cls;
        String owner = cls.getSourceName();
        StringBuilder sb = header(a.helperBinary, "the aspects of " + cls.getBinaryName());
        sb.append("final class ").append(simple(a.helperBinary)).append(" {\n");
        sb.append("    private ").append(simple(a.helperBinary)).append("() {\n    }\n\n");
        for (int index = 0; index < a.methods.size(); index++) {
            BackendBeans.Aspect aspect = a.methods.get(index);
            MethodInfo m = aspect.method;
            boolean isStatic = m.isStatic();
            // A signature naming a type this class cannot write -- a private
            // member class of the component -- is written with the nearest
            // superclass it can, and calls the entry the weaver added for it.
            String descriptor = aspect.erased != null ? aspect.erased : m.getDescriptor();
            Type[] args = Type.getArgumentTypes(descriptor);
            Type ret = Type.getReturnType(descriptor);
            boolean isVoid = ret.getSort() == Type.VOID;
            String retType = isVoid ? "void" : typeName(ret);
            String params = parameters(owner, isStatic, args);
            String callArgs = arguments(isStatic, args.length);
            String inner = (isStatic ? owner : "self") + "."
                    + (aspect.erased != null
                            ? BackendWeaver.erasedBodyName(cls.getInternalName(), m.getName())
                            : BackendWeaver.bodyName(cls.getInternalName(), m.getName()))
                    + "(" + plainArguments(args.length) + ")";
            List<String> layers = new ArrayList<String>();
            if (aspect.transactional != null) {
                layers.add("tx");
            }
            if (aspect.cache != null) {
                // Outside the transaction, so a hit opens none; inside the
                // timing, so a timed method's histogram counts its hits.
                layers.add("cache");
            }
            if (aspect.timed != null || aspect.counted != null) {
                layers.add("metrics");
            }
            boolean secured = aspect.secured();
            for (int i = 0; i < layers.size(); i++) {
                boolean outermost = i == layers.size() - 1 && aspect.async == null && !secured;
                String name = outermost ? m.getName() : m.getName() + "$cn1" + layers.get(i);
                sb.append("    static ").append(retType).append(' ').append(name).append('(')
                  .append(params).append(") throws Throwable {\n");
                if ("tx".equals(layers.get(i))) {
                    transaction(sb, aspect, inner, isVoid, retType);
                } else if ("cache".equals(layers.get(i))) {
                    cache(sb, aspect, inner, isVoid, retType);
                } else {
                    metrics(sb, cls, aspect, index, inner, isVoid, retType);
                }
                sb.append("    }\n\n");
                inner = simple(a.helperBinary) + "." + name + "(" + callArgs + ")";
            }
            if (aspect.async != null) {
                String name = secured ? m.getName() + "$cn1async" : m.getName();
                async(sb, cls, aspect, index, params, callArgs, isVoid, retType, name);
                out.put(aspect.asyncTaskBinary, task(cls, aspect, args, inner, isVoid));
                inner = simple(a.helperBinary) + "." + name + "(" + callArgs + ")";
            }
            if (secured) {
                // Outermost, and before an @Async hand-off: who is calling is
                // known on the caller's thread and nowhere else.
                sb.append("    static ").append(retType).append(' ').append(m.getName())
                  .append('(').append(params).append(") throws Throwable {\n");
                sb.append("        com.codename1.backend.security.Authentication ")
                  .append(MethodSecurityCompiler.AUTH).append(" = ")
                  .append(MethodSecurityCompiler.RUNTIME).append(".authentication();\n");
                String denied = "            throw " + MethodSecurityCompiler.RUNTIME + ".denied("
                        + MethodSecurityCompiler.AUTH + ", "
                        + quote(cls.getBinaryName() + "." + m.getName()) + ");\n";
                // Spring's order: @PreFilter, @PreAuthorize, the call,
                // @PostFilter, then @PostAuthorize on what is left.
                if (aspect.preFilter != null) {
                    filter(sb, "a" + aspect.preFilterIndex, args[aspect.preFilterIndex],
                            aspect.preFilterElement, aspect.preFilter);
                }
                if (aspect.security != null) {
                    sb.append("        if (!(").append(aspect.security).append(")) {\n")
                      .append(denied).append("        }\n");
                }
                if (aspect.postAuthorize == null && aspect.postFilter == null) {
                    sb.append("        ").append(isVoid ? "" : "return ").append(inner)
                      .append(";\n");
                } else {
                    sb.append("        ").append(retType).append(" cn1Ret = ").append(inner)
                      .append(";\n");
                    if (aspect.postFilter != null) {
                        filter(sb, "cn1Ret", ret, aspect.postFilterElement, aspect.postFilter);
                    }
                    if (aspect.postAuthorize != null) {
                        sb.append("        if (!(").append(aspect.postAuthorize).append(")) {\n")
                          .append(denied).append("        }\n");
                    }
                    sb.append("        return cn1Ret;\n");
                }
                sb.append("    }\n\n");
                for (Map.Entry<String, String> bean : aspect.securityBeans.entrySet()) {
                    beanAccessor(bean.getKey(), bean.getValue());
                }
            }
        }
        sb.append("}\n");
        out.put(a.helperBinary, flushMembers(sb.toString()));
    }

    /// Filters `var` -- a collection in place through its iterator, as Spring
    /// does, or an array into a shorter copy -- keeping the elements for which
    /// `test`, over the typed local `cn1Item`, holds.
    private void filter(StringBuilder sb, String var, Type type, String element, String test) {
        sb.append("        if (").append(var).append(" != null) {\n");
        if (type.getSort() == Type.ARRAY) {
            sb.append("            boolean[] cn1Keep = new boolean[").append(var)
              .append(".length];\n");
            sb.append("            int cn1Kept = 0;\n");
            sb.append("            for (int cn1I = 0; cn1I < ").append(var).append(".length; cn1I++) {\n");
            sb.append("                ").append(element).append(" cn1Item = ").append(var)
              .append("[cn1I];\n");
            sb.append("                if (").append(test).append(") {\n");
            sb.append("                    cn1Keep[cn1I] = true;\n                    cn1Kept++;\n");
            sb.append("                }\n            }\n");
            sb.append("            if (cn1Kept != ").append(var).append(".length) {\n");
            String alloc = element.indexOf('[') < 0 ? element + "[cn1Kept]"
                    : element.substring(0, element.indexOf('[')) + "[cn1Kept]"
                            + element.substring(element.indexOf('['));
            sb.append("                ").append(element).append("[] cn1Out = new ").append(alloc)
              .append(";\n");
            sb.append("                int cn1At = 0;\n");
            sb.append("                for (int cn1I = 0; cn1I < ").append(var).append(".length; cn1I++) {\n");
            sb.append("                    if (cn1Keep[cn1I]) {\n                        cn1Out[cn1At++] = ")
              .append(var).append("[cn1I];\n                    }\n                }\n");
            sb.append("                ").append(var).append(" = cn1Out;\n            }\n");
        } else {
            boolean object = "Object".equals(element) || "java.lang.Object".equals(element);
            sb.append("            for (java.util.Iterator cn1It = ((java.util.Collection) ")
              .append(var).append(").iterator(); cn1It.hasNext();) {\n");
            sb.append("                Object cn1Raw = cn1It.next();\n");
            if (!object) {
                // Never a bare cast: on the translated runtime a failed one does
                // not throw. An element of another type is removed.
                sb.append("                if (cn1Raw != null && !(cn1Raw instanceof ").append(element)
                  .append(")) {\n                    cn1It.remove();\n                    continue;\n")
                  .append("                }\n");
            }
            sb.append("                ").append(element).append(" cn1Item = ")
              .append(object ? "" : "(" + element + ") ").append("cn1Raw;\n");
            sb.append("                if (!(").append(test).append(")) {\n")
              .append("                    cn1It.remove();\n                }\n            }\n");
        }
        sb.append("        }\n");
    }

    private void transaction(StringBuilder sb, BackendBeans.Aspect aspect, String inner,
                             boolean isVoid, String retType) {
        AnnotationValues tx = aspect.transactional;
        String propagation = BackendBeans.enumName(tx.get("propagation"), "REQUIRED");
        sb.append("        Object cn1Tx = com.codename1.impl.backend.BackendAccess.get().begin(")
          .append("com.codename1.impl.backend.BackendAccess.").append(propagation).append(", ")
          .append(tx.getBoolOrDefault("readOnly", false)).append(", ")
          .append(tx.getIntOrDefault("timeout", -1)).append(", ")
          .append("com.codename1.backend.annotations.Isolation.")
          .append(BackendBeans.enumName(tx.get("isolation"), "DEFAULT")).append(");\n");
        if (!isVoid) {
            sb.append("        ").append(retType).append(" cn1Result;\n");
        }
        sb.append("        try {\n");
        sb.append("            ").append(isVoid ? "" : "cn1Result = ").append(inner)
          .append(";\n");
        sb.append("        } catch (Throwable cn1Error) {\n");
        sb.append("            com.codename1.impl.backend.BackendAccess.get().afterThrow(cn1Tx, ")
          .append(rollbackDecision(tx)).append(");\n");
        sb.append("            throw cn1Error;\n");
        sb.append("        }\n");
        sb.append("        com.codename1.impl.backend.BackendAccess.get().commit(cn1Tx);\n");
        if (!isVoid) {
            sb.append("        return cn1Result;\n");
        }
    }

    private void cache(StringBuilder sb, BackendBeans.Aspect aspect, String inner,
                       boolean isVoid, String retType) {
        String rt = "com.codename1.impl.backend.CacheRuntime.";
        String name = quote(aspect.cacheName);
        String d = aspect.cache.getDescriptor();
        if (aspect.cacheKey != null) {
            sb.append("        String cn1Key = ").append(aspect.cacheKey).append(";\n");
        }
        if (BackendBeans.CACHE_EVICT.equals(d)) {
            String evict = aspect.cacheKey == null ? rt + "evictAll(" + name + ");\n"
                    : rt + "evict(" + name + ", cn1Key);\n";
            boolean before = aspect.cache.getBoolOrDefault("beforeInvocation", false);
            if (before) {
                sb.append("        ").append(evict);
            }
            if (!isVoid) {
                sb.append("        ").append(retType).append(" cn1Result = ").append(inner)
                  .append(";\n");
            } else {
                sb.append("        ").append(inner).append(";\n");
            }
            if (!before) {
                sb.append("        ").append(evict);
            }
            if (!isVoid) {
                sb.append("        return cn1Result;\n");
            }
            return;
        }
        String type = BackendJsonCodecs.source(aspect.cacheType);
        if (BackendBeans.CACHEABLE.equals(d)) {
            sb.append("        byte[] cn1Hit = ").append(rt).append("get(").append(name)
              .append(", cn1Key);\n");
            sb.append("        if (cn1Hit != null) {\n");
            sb.append("            Object j = ").append(rt).append("parse(cn1Hit);\n");
            sb.append("            ").append(type).append(" target = ")
              .append(defaultValue(retType)).append(";\n");
            for (String line : aspect.cacheRead.split("\n")) {
                sb.append("            ").append(line).append('\n');
            }
            sb.append("            return target;\n");
            sb.append("        }\n");
        }
        sb.append("        final ").append(type).append(" result = ").append(inner).append(";\n");
        boolean primitive = retType.indexOf('.') < 0 && !retType.endsWith("]")
                && Character.isLowerCase(retType.charAt(0));
        String writer = "new com.codename1.backend.Json.Writable() {\n"
                + "            public void writeTo(com.codename1.backend.ByteSink out) {\n";
        StringBuilder w = new StringBuilder(writer);
        for (String line : aspect.cacheWrite.split("\n")) {
            w.append("                ").append(line).append('\n');
        }
        w.append("            }\n        }");
        if (primitive) {
            sb.append("        ").append(rt).append("put(").append(name).append(", cn1Key, ")
              .append(w).append(");\n");
        } else if (BackendBeans.CACHEABLE.equals(d)) {
            // A null result is a miss next time too; there is nothing to remove.
            sb.append("        if (result != null) {\n            ").append(rt).append("put(")
              .append(name).append(", cn1Key, ").append(w).append(");\n        }\n");
        } else {
            // @CachePut of null removes the entry, so a later read cannot be
            // answered with a value the method no longer gives.
            sb.append("        ").append(rt).append("put(").append(name).append(", cn1Key, ")
              .append("result == null ? null : ").append(w).append(");\n");
        }
        sb.append("        return result;\n");
    }

    static String defaultValue(String type) {
        if ("boolean".equals(type)) {
            return "false";
        }
        if ("byte".equals(type) || "short".equals(type) || "int".equals(type)
                || "long".equals(type) || "char".equals(type) || "float".equals(type)
                || "double".equals(type)) {
            return "(" + type + ") 0";
        }
        return "null";
    }

    /// Spring's rollback rule as one expression over `cn1Error`: the listed types,
    /// most specific first, then unchecked-rolls-back.
    String rollbackDecision(AnnotationValues tx) {
        List<Object[]> rules = new ArrayList<Object[]>();
        addRules(rules, tx.get("rollbackFor"), Boolean.TRUE);
        addRules(rules, tx.get("noRollbackFor"), Boolean.FALSE);
        final Map<String, Integer> depth = new java.util.HashMap<String, Integer>();
        for (Object[] rule : rules) {
            depth.put((String) rule[0], Integer.valueOf(depthOf((String) rule[0])));
        }
        Collections.sort(rules, new Comparator<Object[]>() {
            public int compare(Object[] a, Object[] b) {
                return depth.get((String) b[0]).intValue() - depth.get((String) a[0]).intValue();
            }
        });
        StringBuilder sb = new StringBuilder();
        int open = 0;
        for (Object[] rule : rules) {
            sb.append("cn1Error instanceof ").append(sourceOf((String) rule[0])).append(" ? ")
              .append(rule[1]).append(" : (");
            open++;
        }
        // Spring's default, plus DataAccessException: in Spring a failed statement
        // is unchecked and rolls back, and here it is this checked subtype of
        // IOException -- so listing it is what keeps the outcome Spring's.
        sb.append("cn1Error instanceof java.lang.RuntimeException || cn1Error instanceof "
                + "java.lang.Error || cn1Error instanceof "
                + "com.codename1.backend.DataAccessException");
        for (int i = 0; i < open; i++) {
            sb.append(')');
        }
        return sb.toString();
    }

    private static void addRules(List<Object[]> rules, Object value, Boolean rollback) {
        if (!(value instanceof List)) {
            return;
        }
        for (Object o : (List<?>) value) {
            if (o instanceof Type) {
                rules.add(new Object[] {((Type) o).getInternalName(), rollback});
            }
        }
    }

    /// How many superclasses an exception type has: the more, the more specific.
    private int depthOf(String internal) {
        int depth = 0;
        String current = internal;
        while (current != null && !"java/lang/Object".equals(current) && depth < 64) {
            AnnotatedClass c = RestControllerAnnotationProcessor.resolveClass(beans.ctx, current);
            if (c != null) {
                current = c.getSuperInternalName();
                depth++;
                continue;
            }
            try {
                Class<?> jdk = Class.forName(current.replace('/', '.'), false,
                        BackendSources.class.getClassLoader());
                while (jdk != null) {
                    depth++;
                    jdk = jdk.getSuperclass();
                }
            } catch (ClassNotFoundException | LinkageError err) {
                // Unknown: counted as shallow, which is what an unresolvable type
                // most likely is, being an exception from a library.
            }
            break;
        }
        return depth;
    }

    private void metrics(StringBuilder sb, AnnotatedClass cls, BackendBeans.Aspect aspect,
                         int index, String inner, boolean isVoid, String retType) {
        String base = cls.getBinaryName() + "." + aspect.method.getName();
        if (aspect.timed != null) {
            String name = aspect.timed.getStringOrDefault("value", "");
            fieldAccessor(sb, "com.codename1.backend.metrics.Histogram", "T" + index,
                    "com.codename1.backend.metrics.Metrics.histogram("
                    + quote(name.length() > 0 ? name : base + ".duration") + ", "
                    + quote(aspect.timed.getStringOrDefault("description", "")) + ", \"ms\")");
        }
        if (aspect.counted != null) {
            String name = aspect.counted.getStringOrDefault("value", "");
            String calls = name.length() > 0 ? name : base + ".calls";
            fieldAccessor(sb, "com.codename1.backend.metrics.Counter", "C" + index,
                    "com.codename1.backend.metrics.Metrics.counter(" + quote(calls) + ", "
                    + quote(aspect.counted.getStringOrDefault("description", "")) + ", \"{call}\")");
            fieldAccessor(sb, "com.codename1.backend.metrics.Counter", "F" + index,
                    "com.codename1.backend.metrics.Metrics.counter(" + quote(calls + ".failures")
                    + ", \"Calls that threw\", \"{call}\")");
        }
        sb.append("        long cn1Start = System.nanoTime();\n");
        sb.append("        boolean cn1Ok = false;\n");
        sb.append("        try {\n");
        if (isVoid) {
            sb.append("            ").append(inner).append(";\n");
            sb.append("            cn1Ok = true;\n");
        } else {
            sb.append("            ").append(retType).append(" cn1Result = ").append(inner)
              .append(";\n");
            sb.append("            cn1Ok = true;\n");
            sb.append("            return cn1Result;\n");
        }
        sb.append("        } finally {\n");
        if (aspect.timed != null) {
            sb.append("            t").append(index).append("().record((System.nanoTime() - ")
              .append("cn1Start) / 1000000.0);\n");
        }
        if (aspect.counted != null) {
            sb.append("            c").append(index).append("().increment();\n");
            sb.append("            if (!cn1Ok) {\n                f").append(index)
              .append("().increment();\n            }\n");
        }
        sb.append("        }\n");
    }

    /// A lazily created instrument: a static field and the accessor that fills it
    /// the first time. Emitted inside the method body's class, before it.
    private void fieldAccessor(StringBuilder sb, String type, String field, String create) {
        // Written as a local class-level member by splicing: the caller is in the
        // middle of a method, so the member goes into a separate buffer that the
        // class writer appends. Kept simple by emitting them as nested holders.
        pendingMembers.append("    private static ").append(type).append(' ').append(field)
          .append(";\n\n");
        pendingMembers.append("    static ").append(type).append(' ')
          .append(Character.toLowerCase(field.charAt(0))).append(field.substring(1))
          .append("() {\n");
        pendingMembers.append("        ").append(type).append(" value = ").append(field)
          .append(";\n");
        pendingMembers.append("        if (value == null) {\n            value = ").append(create)
          .append(";\n            ").append(field).append(" = value;\n        }\n");
        pendingMembers.append("        return value;\n    }\n\n");
    }

    private final StringBuilder pendingMembers = new StringBuilder();
    private final java.util.Set<String> pendingBeans = new java.util.HashSet<String>();

    /// The accessor of a bean an authorization expression calls: asked of the
    /// calling thread's server on every call, and checked to be what the call
    /// was compiled against before it is cast.
    private void beanAccessor(String name, String type) {
        if (!pendingBeans.add(name)) {
            return;
        }
        pendingMembers.append("    private static ").append(type).append(' ')
          .append(MethodSecurityCompiler.accessor(name)).append("() {\n");
        pendingMembers.append("        Object bean = ").append(MethodSecurityCompiler.RUNTIME)
          .append(".bean(").append(quote(name)).append(");\n");
        pendingMembers.append("        if (bean instanceof ").append(type).append(") {\n");
        pendingMembers.append("            return (").append(type).append(") bean;\n        }\n");
        pendingMembers.append("        throw ").append(MethodSecurityCompiler.RUNTIME)
          .append(".noBean(").append(quote(name)).append(", ").append(quote(type))
          .append(", bean);\n    }\n\n");
    }

    private void async(StringBuilder sb, AnnotatedClass cls, BackendBeans.Aspect aspect,
                       int index, String params, String callArgs, boolean isVoid,
                       String retType, String name) {
        String executor = aspect.async.getStringOrDefault("value", "");
        String thread = BackendBeans.enumName(aspect.async.get("thread"), "PLATFORM");
        // Looked up on every call, never cached in a static: the executor
        // belongs to the server the calling thread works for, and two servers
        // in one process -- or one started again -- each have their own.
        String lookup = "com.codename1.impl.backend.BackendAccess.get().executor("
                + quote(executor) + ", com.codename1.impl.backend.BackendAccess." + thread + ")";
        sb.append("    static ").append(retType).append(' ').append(name).append('(')
          .append(params).append(") throws Throwable {\n");
        sb.append("        ").append(simple(aspect.asyncTaskBinary)).append(" cn1Task = new ")
          .append(simple(aspect.asyncTaskBinary)).append('(').append(callArgs).append(");\n");
        sb.append("        ").append(lookup).append(".execute(cn1Task);\n");
        if (!isVoid) {
            sb.append("        return cn1Task;\n");
        }
        sb.append("    }\n\n");
    }

    private String task(AnnotatedClass cls, BackendBeans.Aspect aspect, Type[] args,
                        String inner, boolean isVoid) {
        MethodInfo m = aspect.method;
        boolean isStatic = m.isStatic();
        String owner = cls.getSourceName();
        String name = simple(aspect.asyncTaskBinary);
        StringBuilder sb = header(aspect.asyncTaskBinary, "@Async " + cls.getBinaryName() + "."
                + m.getName());
        sb.append("final class ").append(name)
          .append(" extends com.codename1.impl.backend.AsyncTask {\n");
        if (!isStatic) {
            sb.append("    private final ").append(owner).append(" self;\n");
        }
        for (int i = 0; i < args.length; i++) {
            sb.append("    private final ").append(typeName(args[i])).append(" a").append(i)
              .append(";\n");
        }
        sb.append("\n    ").append(name).append('(').append(parameters(owner, isStatic, args))
          .append(") {\n");
        sb.append("        super(").append(quote(cls.getBinaryName() + "." + m.getName()))
          .append(", ").append(isVoid).append(");\n");
        if (!isStatic) {
            sb.append("        this.self = self;\n");
        }
        for (int i = 0; i < args.length; i++) {
            sb.append("        this.a").append(i).append(" = a").append(i).append(";\n");
        }
        sb.append("    }\n\n");
        sb.append("    protected Object call() throws Exception {\n");
        sb.append("        try {\n");
        if (isVoid) {
            sb.append("            ").append(inner).append(";\n");
            sb.append("            return null;\n");
        } else {
            sb.append("            return ").append(inner).append(";\n");
        }
        sb.append("        } catch (Exception cn1Error) {\n            throw cn1Error;\n");
        sb.append("        } catch (Error cn1Error) {\n            throw cn1Error;\n");
        sb.append("        } catch (Throwable cn1Error) {\n");
        sb.append("            throw new RuntimeException(cn1Error);\n        }\n");
        sb.append("    }\n}\n");
        return sb.toString();
    }

    // ----------------------------------------------------------------- proxies

    /// The stand-in for a request, session or lazy bean: a subclass that sends
    /// every call to the instance its scope holds for the current request,
    /// session, or -- for a lazy bean -- the whole server.
    String proxy(BackendBeans.Bean b) {
        String name = simple(b.proxyBinary);
        String type = b.cls.getSourceName();
        StringBuilder sb = header(b.proxyBinary, "the " + (b.lazy ? "lazy" : b.scope)
                + " bean " + b.name);
        sb.append("public final class ").append(name).append(" extends ").append(type)
          .append(" {\n");
        sb.append("    private final com.codename1.impl.backend.Wiring.Scope cn1Scope;\n\n");
        sb.append("    public ").append(name)
          .append("(com.codename1.impl.backend.Wiring.Scope scope) {\n");
        sb.append("        super();\n        this.cn1Scope = scope;\n    }\n\n");
        sb.append("    private ").append(type).append(" cn1Target() {\n");
        sb.append("        return (").append(type).append(") cn1Scope.get(").append(b.slot)
          .append(");\n    }\n\n");
        String pkg = RestClientAnnotationProcessor.packageOf(b.cls.getBinaryName());
        for (MethodInfo m : beans.proxiedMethods(b.cls, false)) {
            boolean isProtected = (m.getAccess() & Opcodes.ACC_PROTECTED) != 0;
            if (isProtected && !declaredIn(b.cls, m, pkg)) {
                continue;
            }
            Type[] args = Type.getArgumentTypes(m.getDescriptor());
            Type ret = Type.getReturnType(m.getDescriptor());
            String access = m.isPublic() ? "public " : isProtected ? "protected " : "";
            sb.append("    ").append(access)
              .append(ret.getSort() == Type.VOID ? "void" : typeName(ret)).append(' ')
              .append(m.getName()).append('(');
            for (int i = 0; i < args.length; i++) {
                if (i > 0) {
                    sb.append(", ");
                }
                sb.append(typeName(args[i])).append(" a").append(i);
            }
            sb.append(')').append(throwsClause(m)).append(" {\n");
            // No scope yet means the stand-in's own constructor is running: the
            // bean's constructor called an overridable method, and dispatch
            // reached here before cn1Scope was assigned. That call belongs to the
            // object being built, so it runs the bean's own code.
            String ret0 = ret.getSort() != Type.VOID ? "return " : "";
            sb.append("        if (cn1Scope == null) {\n            ").append(ret0)
              .append("super.").append(m.getName()).append('(')
              .append(plainArguments(args.length)).append(");\n");
            if (ret.getSort() == Type.VOID) {
                sb.append("            return;\n");
            }
            sb.append("        }\n        ").append(ret0).append("cn1Target().")
              .append(m.getName()).append('(').append(plainArguments(args.length))
              .append(");\n    }\n\n");
        }
        sb.append("}\n");
        return sb.toString();
    }

    /// Whether the method is declared in a class of `pkg` -- a protected method
    /// inherited from another package cannot be called on another instance.
    private boolean declaredIn(AnnotatedClass cls, MethodInfo m, String pkg) {
        AnnotatedClass c = cls;
        while (c != null) {
            if (c.getMethods().contains(m)) {
                return RestClientAnnotationProcessor.packageOf(c.getBinaryName()).equals(pkg);
            }
            String parent = c.getSuperInternalName();
            // The same walk proxiedMethods makes, library classes included.
            c = parent == null || "java/lang/Object".equals(parent) ? null
                    : RestControllerAnnotationProcessor.resolveClass(beans.ctx, parent);
        }
        return false;
    }

    // ------------------------------------------------------------------- tools

    /// The adapter publishing one `@McpTool` method.
    String tool(BackendBeans.Bean b, BackendBeans.Tool t) {
        String name = simple(t.adapterBinary);
        String type = b.cls.getSourceName();
        StringBuilder sb = header(t.adapterBinary, "@McpTool " + b.cls.getBinaryName() + "."
                + t.method.getName());
        sb.append("public final class ").append(name)
          .append(" implements com.codename1.impl.backend.mcp.McpTool {\n");
        sb.append("    private final ").append(type).append(" target;\n\n");
        sb.append("    public ").append(name).append('(').append(type)
          .append(" target) {\n        this.target = target;\n    }\n\n");
        sb.append("    public String name() {\n        return ").append(quote(t.name))
          .append(";\n    }\n\n");
        sb.append("    public String description() {\n        return ")
          .append(quote(t.description)).append(";\n    }\n\n");
        Type[] args = Type.getArgumentTypes(t.method.getDescriptor());
        sb.append("    public java.util.Map inputSchema() {\n");
        sb.append("        java.util.Map properties = new java.util.LinkedHashMap();\n");
        StringBuilder required = new StringBuilder();
        for (int i = 0; i < args.length; i++) {
            String schema = t.paramSchema.get(i) != null ? t.paramSchema.get(i)
                    : jsonType(args[i]);
            sb.append("        properties.put(").append(quote(t.paramNames.get(i)))
              .append(", com.codename1.impl.backend.mcp.McpArgs.property(")
              .append(quote(schema)).append(", ")
              .append(quote(t.paramDescriptions.get(i))).append(", ")
              .append(enumConstants(args[i])).append("));\n");
            if (t.paramRequired.get(i).booleanValue()) {
                if (required.length() > 0) {
                    required.append(", ");
                }
                required.append(quote(t.paramNames.get(i)));
            }
        }
        sb.append("        return com.codename1.impl.backend.mcp.McpArgs.object(properties, ")
          .append("new String[] {").append(required).append("});\n    }\n\n");
        sb.append("    public Object call(java.util.Map arguments) throws Exception {\n");
        for (int i = 0; i < args.length; i++) {
            if (t.paramRead.get(i) == null) {
                continue;
            }
            // Read through the codecs; what they refuse is an IllegalArgumentException,
            // which the server sends the agent as a tool error naming the argument.
            String argType = BackendJsonCodecs.source(t.paramTypes.get(i));
            String argName = quote(t.paramNames.get(i));
            sb.append("        ").append(argType).append(" arg").append(i).append(" = null;\n");
            sb.append("        {\n");
            sb.append("            Object j = arguments.get(").append(argName).append(");\n");
            sb.append("            if (j == null && !arguments.containsKey(").append(argName)
              .append(")) {\n");
            if (t.paramRequired.get(i).booleanValue()) {
                sb.append("                throw new IllegalArgumentException(")
                  .append(quote("Missing required argument \"" + t.paramNames.get(i) + "\""))
                  .append(");\n");
            }
            sb.append("            } else {\n");
            sb.append("                ").append(argType).append(" target = null;\n");
            for (String line : t.paramRead.get(i).split("\n")) {
                sb.append("                ").append(line).append('\n');
            }
            sb.append("                arg").append(i).append(" = target;\n");
            sb.append("            }\n");
            sb.append("        }\n");
        }
        StringBuilder call = new StringBuilder("target.")
                .append(BackendBeans.bridged(t.method) ? BackendWeaver.bridge(t.method.getName())
                        : t.method.getName()).append('(');
        for (int i = 0; i < args.length; i++) {
            if (i > 0) {
                call.append(", ");
            }
            call.append(t.paramRead.get(i) != null ? "arg" + i : convert(args[i], "arguments",
                    t.paramNames.get(i), t.paramRequired.get(i).booleanValue()));
        }
        call.append(')');
        if (Type.getReturnType(t.method.getDescriptor()).getSort() == Type.VOID) {
            sb.append("        ").append(call).append(";\n        return \"done\";\n");
        } else if (t.returnType != null) {
            sb.append("        final ").append(BackendJsonCodecs.source(t.returnType))
              .append(" result = ").append(call).append(";\n");
            sb.append("        return new com.codename1.backend.Json.Writable() {\n");
            sb.append("            public void writeTo(com.codename1.backend.ByteSink out) {\n");
            for (String line : t.returnWrite.split("\n")) {
                sb.append("                ").append(line).append('\n');
            }
            sb.append("            }\n");
            sb.append("        };\n");
        } else {
            sb.append("        return ").append(call).append(";\n");
        }
        sb.append("    }\n}\n");
        return sb.toString();
    }

    /// The expression reading one argument out of a map of arguments, converted.
    String convert(Type t, String map, String name, boolean required) {
        String args = map + ", " + quote(name) + ", " + required;
        String helper = "com.codename1.impl.backend.mcp.McpArgs.";
        switch (t.getSort()) {
            case Type.BOOLEAN: return helper + "booleanValue(" + args + ")";
            case Type.CHAR: return helper + "charValue(" + args + ")";
            // Range-checked, never cast: a narrowing cast would run the tool
            // with a different number than the caller sent.
            case Type.BYTE: return helper + "byteValue(" + args + ")";
            case Type.SHORT: return helper + "shortValue(" + args + ")";
            case Type.INT: return helper + "intValue(" + args + ")";
            case Type.LONG: return helper + "longValue(" + args + ")";
            case Type.FLOAT: return helper + "floatValue(" + args + ")";
            case Type.DOUBLE: return helper + "doubleValue(" + args + ")";
            default:
                break;
        }
        String n = t.getInternalName();
        if ("java/lang/String".equals(n)) {
            return helper + "string(" + args + ")";
        }
        if ("java/lang/Integer".equals(n)) {
            return helper + "integerObject(" + args + ")";
        }
        if ("java/lang/Long".equals(n)) {
            return helper + "longObject(" + args + ")";
        }
        if ("java/lang/Double".equals(n)) {
            return helper + "doubleObject(" + args + ")";
        }
        if ("java/lang/Float".equals(n)) {
            return helper + "floatObject(" + args + ")";
        }
        if ("java/lang/Short".equals(n)) {
            return helper + "shortObject(" + args + ")";
        }
        if ("java/lang/Byte".equals(n)) {
            return helper + "byteObject(" + args + ")";
        }
        if ("java/lang/Boolean".equals(n)) {
            return helper + "booleanObject(" + args + ")";
        }
        if ("java/lang/Character".equals(n)) {
            return helper + "characterObject(" + args + ")";
        }
        if ("java/util/Map".equals(n)) {
            return helper + "map(" + args + ")";
        }
        if ("java/util/List".equals(n) || "java/util/Collection".equals(n)) {
            return helper + "list(" + args + ")";
        }
        if ("java/lang/Object".equals(n)) {
            return helper + "any(" + args + ")";
        }
        String type = sourceOf(n);
        return "(" + type + ") " + helper + "enumValue(" + type + ".values(), " + args + ")";
    }

    private static String jsonType(Type t) {
        switch (t.getSort()) {
            case Type.BOOLEAN: return "boolean";
            case Type.BYTE:
            case Type.SHORT:
            case Type.INT:
            case Type.LONG: return "integer";
            case Type.FLOAT:
            case Type.DOUBLE: return "number";
            case Type.CHAR: return "string";
            default:
                break;
        }
        String n = t.getInternalName();
        if ("java/lang/Integer".equals(n) || "java/lang/Long".equals(n)
                || "java/lang/Short".equals(n) || "java/lang/Byte".equals(n)) {
            return "integer";
        }
        if ("java/lang/Double".equals(n) || "java/lang/Float".equals(n)) {
            return "number";
        }
        if ("java/lang/Boolean".equals(n)) {
            return "boolean";
        }
        if ("java/util/Map".equals(n)) {
            return "object";
        }
        if ("java/util/List".equals(n) || "java/util/Collection".equals(n)) {
            return "array";
        }
        if ("java/lang/Object".equals(n)) {
            return "";
        }
        return "string";
    }

    /// `new String[] {...}` of an enum's constants, or null.
    private String enumConstants(Type t) {
        if (t.getSort() != Type.OBJECT) {
            return "null";
        }
        AnnotatedClass c = RestControllerAnnotationProcessor.resolveClass(beans.ctx,
                t.getInternalName());
        if (c == null || !c.isEnum()) {
            return "null";
        }
        StringBuilder sb = new StringBuilder("new String[] {");
        boolean first = true;
        for (FieldInfo f : c.getFields()) {
            if ((f.getAccess() & Opcodes.ACC_ENUM) != 0) {
                if (!first) {
                    sb.append(", ");
                }
                first = false;
                sb.append(quote(f.getName()));
            }
        }
        return sb.append('}').toString();
    }

    // ----------------------------------------------------------------- managed

    /// The adapter publishing one `@ManagedResource` bean.
    String managed(BackendBeans.Bean b) {
        BackendBeans.Managed mg = b.managed;
        String name = simple(mg.adapterBinary);
        String type = b.cls.getSourceName();
        StringBuilder sb = header(mg.adapterBinary, "@ManagedResource " + b.cls.getBinaryName());
        sb.append("public final class ").append(name)
          .append(" implements com.codename1.impl.backend.ManagedBean {\n");
        sb.append("    private final ").append(type).append(" target;\n\n");
        sb.append("    public ").append(name).append('(').append(type)
          .append(" target) {\n        this.target = target;\n    }\n\n");
        sb.append("    public String getObjectName() {\n        return ")
          .append(quote(mg.objectName)).append(";\n    }\n\n");
        sb.append("    public String getDescription() {\n        return ")
          .append(quote(mg.description)).append(";\n    }\n\n");
        sb.append("    public String[] attributeNames() {\n        return ")
          .append(array(mg.attributeNames)).append(";\n    }\n\n");
        sb.append("    public String[] attributeDescriptions() {\n        return ")
          .append(array(mg.attributeDescriptions)).append(";\n    }\n\n");
        sb.append("    public Object readAttribute(int index) throws Exception {\n");
        sb.append("        switch (index) {\n");
        for (int i = 0; i < mg.attributes.size(); i++) {
            MethodInfo m = mg.attributes.get(i);
            sb.append("            case ").append(i).append(": return target.")
              .append(callName(m)).append("();\n");
        }
        sb.append("            default: throw new IllegalArgumentException(\"No attribute \" "
                + "+ index);\n        }\n    }\n\n");
        List<String> opNames = new ArrayList<String>();
        for (MethodInfo m : mg.operations) {
            opNames.add(m.getName());
        }
        sb.append("    public String[] operationNames() {\n        return ").append(array(opNames))
          .append(";\n    }\n\n");
        sb.append("    public String[] operationDescriptions() {\n        return ")
          .append(array(mg.operationDescriptions)).append(";\n    }\n\n");
        sb.append("    public String[][] operationParameters() {\n        return new String[][] {");
        for (int i = 0; i < mg.operationParams.size(); i++) {
            if (i > 0) {
                sb.append(", ");
            }
            sb.append(array(mg.operationParams.get(i)));
        }
        sb.append("};\n    }\n\n");
        sb.append("    public Object invoke(int index, java.util.Map arguments) throws Exception {\n");
        sb.append("        switch (index) {\n");
        for (int i = 0; i < mg.operations.size(); i++) {
            MethodInfo m = mg.operations.get(i);
            Type[] args = Type.getArgumentTypes(m.getDescriptor());
            StringBuilder call = new StringBuilder("target.").append(callName(m)).append('(');
            for (int a = 0; a < args.length; a++) {
                if (a > 0) {
                    call.append(", ");
                }
                call.append(convert(args[a], "arguments", mg.operationParams.get(i).get(a), true));
            }
            call.append(')');
            sb.append("            case ").append(i).append(":\n");
            if (Type.getReturnType(m.getDescriptor()).getSort() == Type.VOID) {
                sb.append("                ").append(call).append(";\n");
                sb.append("                return null;\n");
            } else if (mg.operationWrites.get(i) != null) {
                sb.append("            {\n");
                sb.append("                final ")
                  .append(BackendJsonCodecs.source(mg.operationReturnTypes.get(i)))
                  .append(" result = ").append(call).append(";\n");
                sb.append("                return new com.codename1.backend.Json.Writable() {\n");
                sb.append("                    public void writeTo(com.codename1.backend.ByteSink out) {\n");
                for (String line : mg.operationWrites.get(i).split("\n")) {
                    sb.append("                        ").append(line).append('\n');
                }
                sb.append("                    }\n");
                sb.append("                };\n");
                sb.append("            }\n");
            } else {
                sb.append("                return ").append(call).append(";\n");
            }
        }
        sb.append("            default: throw new IllegalArgumentException(\"No operation \" "
                + "+ index);\n        }\n    }\n\n");
        sb.append("    /** Publishes the numeric attributes as gauges. */\n");
        sb.append("    public void registerGauges(com.codename1.impl.backend.WiringEnvironment "
                + "environment) {\n");
        sb.append("        final ").append(type).append(" bean = target;\n");
        for (int i = 0; i < mg.attributes.size(); i++) {
            MethodInfo m = mg.attributes.get(i);
            String read = gaugeRead(Type.getReturnType(m.getDescriptor()),
                    "bean." + callName(m) + "()");
            if (read == null) {
                continue;
            }
            sb.append("        environment.registerGauge(")
              .append(quote(mg.objectName + "." + mg.attributeNames.get(i))).append(", ")
              .append(quote(mg.attributeDescriptions.get(i))).append(", ")
              .append(quote(mg.attributeUnits.get(i))).append(",\n")
              .append("                new com.codename1.backend.metrics.Gauge.Source() {\n")
              .append("            public double read() {\n                return ").append(read)
              .append(";\n            }\n        });\n");
        }
        sb.append("    }\n}\n");
        return sb.toString();
    }

    /// A double from a getter's value, or null when it has none.
    static String gaugeRead(Type t, String call) {
        switch (t.getSort()) {
            case Type.BOOLEAN: return call + " ? 1 : 0";
            case Type.BYTE:
            case Type.SHORT:
            case Type.INT:
            case Type.LONG:
            case Type.FLOAT:
            case Type.DOUBLE:
            case Type.CHAR: return call;
            case Type.OBJECT:
                String n = t.getInternalName();
                if ("java/lang/Boolean".equals(n)) {
                    return "Boolean.TRUE.equals(" + call + ") ? 1 : 0";
                }
                if (n.startsWith("java/lang/") && (n.endsWith("Integer") || n.endsWith("Long")
                        || n.endsWith("Double") || n.endsWith("Float") || n.endsWith("Short")
                        || n.endsWith("Byte"))) {
                    return "com.codename1.impl.backend.mcp.McpArgs.toDouble(" + call + ")";
                }
                return null;
            default:
                return null;
        }
    }

    private static String callName(MethodInfo m) {
        return BackendBeans.bridged(m) ? BackendWeaver.bridge(m.getName()) : m.getName();
    }

    // ----------------------------------------------------------------- helpers

    private StringBuilder header(String binary, String what) {
        StringBuilder sb = new StringBuilder();
        String pkg = RestClientAnnotationProcessor.packageOf(binary);
        if (pkg.length() > 0) {
            sb.append("package ").append(pkg).append(";\n\n");
        }
        sb.append("// Generated from ").append(what).append(". Do not edit.\n");
        sb.append(GENERATED);
        return sb;
    }

    /// Appends the lazily created fields a class's methods asked for, before its
    /// closing brace. Called once per class, after its methods.
    String flushMembers(String source) {
        if (pendingMembers.length() == 0) {
            return source;
        }
        int close = source.lastIndexOf('}');
        String out = source.substring(0, close) + pendingMembers + source.substring(close);
        pendingMembers.setLength(0);
        pendingBeans.clear();
        return out;
    }

    private String parameters(String owner, boolean isStatic, Type[] args) {
        StringBuilder sb = new StringBuilder();
        if (!isStatic) {
            sb.append(owner).append(" self");
        }
        for (int i = 0; i < args.length; i++) {
            if (sb.length() > 0) {
                sb.append(", ");
            }
            sb.append(typeName(args[i])).append(" a").append(i);
        }
        return sb.toString();
    }

    private static String arguments(boolean isStatic, int count) {
        StringBuilder sb = new StringBuilder();
        if (!isStatic) {
            sb.append("self");
        }
        for (int i = 0; i < count; i++) {
            if (sb.length() > 0) {
                sb.append(", ");
            }
            sb.append('a').append(i);
        }
        return sb.toString();
    }

    private static String plainArguments(int count) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < count; i++) {
            if (i > 0) {
                sb.append(", ");
            }
            sb.append('a').append(i);
        }
        return sb.toString();
    }

    private String throwsClause(MethodInfo m) {
        if (m.getExceptions().isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder(" throws ");
        for (int i = 0; i < m.getExceptions().size(); i++) {
            if (i > 0) {
                sb.append(", ");
            }
            sb.append(sourceOf(m.getExceptions().get(i)));
        }
        return sb.toString();
    }

    /// The erased type as Java source writes it.
    String typeName(Type t) {
        switch (t.getSort()) {
            case Type.ARRAY:
                StringBuilder sb = new StringBuilder(typeName(t.getElementType()));
                for (int i = 0; i < t.getDimensions(); i++) {
                    sb.append("[]");
                }
                return sb.toString();
            case Type.OBJECT:
                return sourceOf(t.getInternalName());
            default:
                return t.getClassName();
        }
    }

    /// A class's name as Java source writes it: the scanner's answer for a class
    /// it has seen, which knows nesting from `$` in a name, and dots otherwise.
    String sourceOf(String internal) {
        AnnotatedClass c = RestControllerAnnotationProcessor.resolveClass(beans.ctx, internal);
        if (c != null) {
            return c.getSourceName();
        }
        return internal.replace('/', '.').replace('$', '.');
    }

    private static String simple(String binary) {
        int dot = binary.lastIndexOf('.');
        return dot < 0 ? binary : binary.substring(dot + 1);
    }

    private static String array(List<String> values) {
        StringBuilder sb = new StringBuilder("new String[] {");
        for (int i = 0; i < values.size(); i++) {
            if (i > 0) {
                sb.append(", ");
            }
            sb.append(quote(values.get(i)));
        }
        return sb.append('}').toString();
    }

    /// A Java string literal, ASCII only: anything else is written as an escape.
    static String quote(String value) {
        if (value == null) {
            return "null";
        }
        StringBuilder sb = new StringBuilder("\"");
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == '"' || c == '\\') {
                sb.append('\\').append(c);
            } else if (c == '\n') {
                sb.append("\\n");
            } else if (c == '\r') {
                sb.append("\\r");
            } else if (c == '\t') {
                sb.append("\\t");
            } else if (c < 0x20 || c > 0x7e) {
                sb.append(String.format("\\u%04x", (int) c));
            } else {
                sb.append(c);
            }
        }
        return sb.append('"').toString();
    }
}
