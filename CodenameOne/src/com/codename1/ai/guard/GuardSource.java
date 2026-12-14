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
package com.codename1.ai.guard;

/// Where a piece of text came from, which decides how much it is trusted.
///
/// None of these is trusted: only the operator's own system prompt is, and that
/// never passes through the guard.
@com.codename1.impl.SharedWithBackend
public enum GuardSource {
    /// Typed by the person being helped.
    USER,
    /// Retrieved from a knowledge base, a web page or a document; an attacker
    /// who can edit those can plant instructions in them (indirect injection).
    RETRIEVED,
    /// Returned by a tool the model called.
    TOOL_OUTPUT,
    /// Written by the model, checked before it reaches the person.
    MODEL_OUTPUT
}
