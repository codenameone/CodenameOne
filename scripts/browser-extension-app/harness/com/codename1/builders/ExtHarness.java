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
package com.codename1.builders;

import java.io.File;

/// Packages the sample the way JavaScriptBuilder does, from already translated classes.
public class ExtHarness {
    public static void main(String[] a) throws Exception {
        BuildRequest r = new BuildRequest();
        r.setDisplayName("Notes");
        r.setPackageName("com.example.notes");
        r.setVersion("1.0");
        r.putArgument("javascript.extension.hosts", "http://127.0.0.1/*");
        ExtensionUsage u = ExtensionUsage.scan(new File(a[0]));
        System.out.println("app=" + u.applicationClass + " pages=" + u.pages + " perms=" + u.permissions + " page=" + u.usesPage);
        File zip = JavaScriptExtension.write(new File(a[1]), "Notes", r, u, new File(a[2]));
        System.out.println(zip);
    }
}
