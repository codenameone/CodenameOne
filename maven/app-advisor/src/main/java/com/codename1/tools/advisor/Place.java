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
package com.codename1.tools.advisor;

/// Where the developer makes the change a finding asks for: a file of the project, open at a line.
public final class Place {
    private final String path;
    private final int line;
    private final String text;
    private final boolean there;

    /// @param text what the line says, or what to add to it when `there` is false for the line
    Place(String path, int line, String text, boolean there) {
        this.path = path;
        this.line = line;
        this.text = text;
        this.there = there;
    }

    /// The path from the project's root.
    public String path() {
        return path;
    }

    /// The line, from 1, or 0 for a picture, a directory or a file to make.
    public int line() {
        return line;
    }

    /// The line as it is written, or the line to add; empty when there is none to show.
    public String text() {
        return text;
    }

    /// Whether what is to change is there. If not, the line, or without one the file, is to be added.
    public boolean isThere() {
        return there;
    }

    /// `path:line`, or the path alone.
    @Override
    public String toString() {
        return line > 0 ? path + ':' + line : path;
    }
}
