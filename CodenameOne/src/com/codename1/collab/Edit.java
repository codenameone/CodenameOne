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
package com.codename1.collab;

/// An operation waiting for an id: what undo issues once it knows what to undo.
@SuppressWarnings("PMD.DataClass")
@com.codename1.impl.SharedWithBackend
final class Edit {
    final String target;
    final int kind;
    final OpId ref;
    final String key;
    final String value;
    /// For a map entry: the stamp the entry must still carry for the undo to
    /// apply, so undo never overwrites what another replica wrote since.
    final OpId expect;
    /// For a map entry: the stamp the entry carried when `value` was its value,
    /// or null when it had none. Once the edit is replayed the entry holds that
    /// value again under a new stamp, and an older step that expects this one
    /// must accept the new stamp in its place.
    final OpId restores;

    Edit(String target, int kind, OpId ref, String key, String value) {
        this(target, kind, ref, key, value, null, null);
    }

    Edit(String target, int kind, OpId ref, String key, String value, OpId expect, OpId restores) {
        this.target = target;
        this.kind = kind;
        this.ref = ref;
        this.key = key;
        this.value = value;
        this.expect = expect;
        this.restores = restores;
    }
}
