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
package com.codenameone.office.nearby;

import com.codenameone.office.model.OfficeFile;
import com.codenameone.office.script.MacroGuidelines;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/// Opens a document that arrived over a nearby link. Its bytes are read as a file and
/// nothing in it runs: every macro gets the review marker of `MacroGuidelines`, which
/// `OfficeScripting` refuses to run, so a received macro must be read and enabled by the
/// person before it can do anything.
public final class ReceivedFiles {
    private ReceivedFiles() {
    }

    /// Reads a received document with its macros disabled.
    ///
    /// #### Parameters
    ///
    /// - `data`: the bytes received
    ///
    /// #### Returns
    ///
    /// the file
    ///
    /// #### Throws
    ///
    /// - `IOException`: when the bytes are too large or are not a document
    public static OfficeFile open(byte[] data) throws IOException {
        if (data == null || data.length == 0 || data.length > NearbyMessage.MAX_BODY) {
            throw new IOException("The received file is empty or too large.");
        }
        OfficeFile f = OfficeFile.read(data);
        List<String> names = new ArrayList<String>();
        Map<String, String> macros = f.getMacros();
        names.addAll(macros.keySet());
        for (String name : names) {
            String src = macros.get(name);
            if (src != null) {
                f.putMacro(name, MacroGuidelines.disable(src, name.endsWith(".py")));
            }
        }
        return f;
    }
}
