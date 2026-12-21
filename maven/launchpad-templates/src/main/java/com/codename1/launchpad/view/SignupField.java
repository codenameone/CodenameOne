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
package com.codename1.launchpad.view;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/// An extra question on the waitlist form. `kind` is `text`, `email`, `select` or
/// `checkbox`; `options` lists the choices of a `select`.
public final class SignupField {
    private String name;
    private String label;
    private String kind;
    private boolean required;
    private List<String> options = new ArrayList<String>();

    /// Returns the name.
    public String getName() {
        return name;
    }

    /// Sets the name.
    public SignupField setName(String value) {
        this.name = value;
        return this;
    }

    /// Returns the label.
    public String getLabel() {
        return label;
    }

    /// Sets the label.
    public SignupField setLabel(String value) {
        this.label = value;
        return this;
    }

    /// Returns the kind.
    public String getKind() {
        return kind;
    }

    /// Sets the kind.
    public SignupField setKind(String value) {
        this.kind = value;
        return this;
    }

    /// Returns the required.
    public boolean isRequired() {
        return required;
    }

    /// Sets the required.
    public SignupField setRequired(boolean value) {
        this.required = value;
        return this;
    }

    /// Returns the options.
    public List<String> getOptions() {
        return Collections.unmodifiableList(options);
    }

    /// Replaces the options; null clears them.
    public SignupField setOptions(List<String> value) {
        this.options = value == null ? new ArrayList<String>() : new ArrayList<String>(value);
        return this;
    }
}
