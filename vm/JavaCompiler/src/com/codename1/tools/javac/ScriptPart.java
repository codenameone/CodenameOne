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
package com.codename1.tools.javac;

import java.util.ArrayList;
import java.util.List;

/**
 * One top-level piece of a script, in the order written: what {@link ScriptSpec} wraps,
 * for a tool that writes the wrapping class as source (see {@link JavaCompiler#scriptParts}).
 */
public final class ScriptPart {
    public enum Kind {
        IMPORT,
        /** A class, interface, enum or record. */
        TYPE,
        /** A method, or a field with a modifier only a field can carry. */
        MEMBER,
        STATEMENT,
        /** A {@code return} at the top level. */
        RETURN,
        /** The final bare expression, without its semicolon. */
        VALUE
    }

    public final Kind kind;
    /** Comments and blank lines before it. */
    public final String leading;
    public final String text;
    /** The name of a type or method, else null. */
    public final String name;
    /** The simple name of a class's superclass, else null. */
    public final String superclass;
    /** The variables a statement declares with an initializer. */
    public final List<String> locals = new ArrayList<String>();
    /** The simple name of those variables' type; null for {@code var}. */
    public final String localType;

    ScriptPart(Kind kind, String leading, String text, String name, String superclass, String localType) {
        this.kind = kind;
        this.leading = leading;
        this.text = text;
        this.name = name;
        this.superclass = superclass;
        this.localType = localType;
    }
}
