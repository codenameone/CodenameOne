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
package com.codename1.tools.codemodel;

import com.codename1.tools.javac.SourceOutliner;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/// Adds the outline of one Java file to a `CodeModel`.
final class ModelBuilder implements OutlineSink {
    private final CodeModel model;
    private final CodeModel.SourceFile file;
    private final Deque<CodeModel.Type> typeStack = new ArrayDeque<CodeModel.Type>();
    /// The open method. Anonymous and local classes are never opened as types: their
    /// bodies arrive as the enclosing method's own calls.
    private CodeModel.Method method;

    private ModelBuilder(CodeModel model, CodeModel.SourceFile file) {
        this.model = model;
        this.file = file;
    }

    /// Outlines `text` into `model` as `file`; false when it could not be parsed.
    static boolean add(CodeModel model, CodeModel.SourceFile file, String text) {
        return SourceOutliner.outline(file.path, text, new ModelBuilder(model, file));
    }

    @Override
    public void packageName(String name) {
        file.pkg = name;
    }

    @Override
    public void importDecl(String name, boolean isStatic, boolean onDemand) {
        if (isStatic) {
            file.staticImports.add(onDemand ? name + ".*" : name);
        } else if (onDemand) {
            file.onDemandImports.add(name);
        } else {
            file.imports.add(name);
        }
    }

    @Override
    public void beginType(String name, String kind, int modifiers, int line, int endLine, String extendsName,
                          List<String> implementsNames) {
        CodeModel.Type outer = typeStack.peek();
        String qn;
        if (outer != null) {
            qn = outer.qualifiedName + "." + name;
        } else {
            qn = file.pkg.length() == 0 ? name : file.pkg + "." + name;
        }
        CodeModel.Type t = new CodeModel.Type(name, qn, kind, modifiers, file, line, endLine, outer, extendsName,
                new ArrayList<String>(implementsNames));
        t.id = model.types.size();
        model.types.add(t);
        if (!model.typesByName.containsKey(qn)) {
            model.typesByName.put(qn, t);
        }
        file.types.add(t);
        if (outer != null) {
            outer.nested.add(t);
        }
        typeStack.push(t);
    }

    @Override
    public void endType() {
        typeStack.pop();
    }

    @Override
    public void field(String name, String typeName, int modifiers, int line) {
        CodeModel.Type t = typeStack.peek();
        if (t != null) {
            t.fields.add(new CodeModel.Field(name, typeName, modifiers, line));
        }
    }

    @Override
    public void beginMethod(String name, String returnType, List<String> paramTypes, List<String> paramNames,
                            int modifiers, int line, int endLine) {
        CodeModel.Type t = typeStack.peek();
        CodeModel.Method m = new CodeModel.Method(t, name, returnType, new ArrayList<String>(paramTypes),
                new ArrayList<String>(paramNames), modifiers, line, endLine);
        m.id = model.methods.size();
        model.methods.add(m);
        t.methods.add(m);
        method = m;
    }

    @Override
    public void local(String name, String typeName) {
        if (method != null && typeName != null && !method.locals.containsKey(name)) {
            method.locals.put(name, typeName);
        }
    }

    @Override
    public void call(String receiver, boolean receiverIsCall, String name, int argCount, int line) {
        record(new CodeModel.Call(receiver, name, argCount, line, false));
    }

    @Override
    public void instantiation(String typeName, int argCount, int line) {
        record(new CodeModel.Call(typeName, "<init>", argCount, line, true));
    }

    private void record(CodeModel.Call c) {
        if (method != null) {
            method.rawCalls.add(c);
        } else if (!typeStack.isEmpty()) {
            typeStack.peek().initCalls.add(c);
        }
    }

    @Override
    public void endMethod(int complexity) {
        if (method != null) {
            method.complexity = complexity;
        }
        method = null;
    }
}
