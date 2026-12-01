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

package com.codename1.designimport;

import com.codename1.ui.Image;
import java.util.LinkedHashMap;
import java.util.Map;

/// What an import writes: the form's two classes, its CSS, its test and its images.
public final class GeneratedCode {
    public String packageName;
    public String className;
    public String baseSource;
    public String userSource;
    public String css;
    public String testSource;
    /// Image file name to image.
    public final Map<String, Image> images = new LinkedHashMap<String, Image>();
    /// The field each component is kept in, to its Java type.
    public final Map<String, String> fields = new LinkedHashMap<String, String>();

    /// The files to write, relative to a Maven project's `common` module: path to text.
    public Map<String, String> textFiles() {
        Map<String, String> m = new LinkedHashMap<String, String>();
        String dir = packageName.replace('.', '/');
        m.put("src/main/java/" + dir + "/" + className + "Base.java", baseSource);
        m.put("src/main/java/" + dir + "/" + className + ".java", userSource);
        m.put("src/main/css/" + className + ".css", css);
        m.put("src/test/java/" + dir + "/" + className + "Test.java", testSource);
        return m;
    }
}
