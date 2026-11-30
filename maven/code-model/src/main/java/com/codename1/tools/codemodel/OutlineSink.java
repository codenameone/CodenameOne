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

import java.util.List;

/// Receives the outline of one Java source file, declaration by declaration, from
/// the parser bridge (`com.codename1.tools.javac.SourceOutliner`).
///
/// Calls nest: `beginType`/`endType` bracket the members of a type (a nested type
/// opens inside its outer one), and `beginMethod`/`endMethod` bracket what a body
/// declares and calls. Lines are 1 based. Type names are as written in the source
/// (`List<String>` arrives as `List`, `a.b.C` as `a.b.C`); resolving them is the
/// model's job.
public interface OutlineSink {
    /// The file's package, empty for the default package.
    void packageName(String name);

    /// One import: `name` is the dotted name without `.*`.
    void importDecl(String name, boolean isStatic, boolean onDemand);

    /// Opens a type. `kind` is `class`, `interface`, `enum`, `record` or `annotation`.
    void beginType(String name, String kind, int modifiers, int line, int endLine,
                   String extendsName, List<String> implementsNames);

    /// Closes the innermost open type.
    void endType();

    /// A field of the innermost open type.
    void field(String name, String typeName, int modifiers, int line);

    /// Opens a method or constructor (`returnType` is null for a constructor).
    void beginMethod(String name, String returnType, List<String> paramTypes, List<String> paramNames,
                     int modifiers, int line, int endLine);

    /// A local variable, parameter or pattern binding of the open method.
    void local(String name, String typeName);

    /// A call made by the open method (or by the initializer of the open type when no
    /// method is open). `receiver` is the qualifier as written: null for an
    /// unqualified call, `this`, `super`, a name such as `list` or `Display`, or a
    /// chain such as `a.b`, `Display.getInstance()`, `new T` or `(T)` that the model
    /// types step by step; `?` when the qualifier is an expression it cannot follow.
    /// `receiverIsCall` says whether the last step of the chain was itself a call.
    void call(String receiver, boolean receiverIsCall, String name, int argCount, int line);

    /// An instance creation (`new T(...)`), which is a call of `T`'s constructor.
    void instantiation(String typeName, int argCount, int line);

    /// Closes the open method; `complexity` is its cyclomatic complexity.
    void endMethod(int complexity);
}
