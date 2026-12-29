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
/// Sandboxed JavaScript and Python interpreters for scripting an application.
///
/// `ScriptEngine.javascript()` and `ScriptEngine.python()` run a practical subset of
/// each language -- functions and closures, arrow functions and lambdas, unpacking of lists,
/// template literals and f-strings, comprehensions, exceptions -- written in plain Java
/// with no reflection, so it runs the same on every Codename One target. A script reaches
/// only what the host passes in as `ScriptObject` and `ScriptFunction` values, and a step
/// limit stops runaway loops.
///
/// `null` and `undefined` are one value. Not supported: classes, generators, `async`, regular expression literals, and
/// importing modules other than the built-in `math`, `json` and `random`.
package com.codename1.script;
