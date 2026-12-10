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

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.FileOutputStream;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// The app stub installs the settings bootstrap exactly when the project has
/// one. Nothing else instantiates it on iOS or Android, so a missing line here
/// is a `@PreferenceGroup` whose fields never load their stored values on the
/// device.
class SettingsBootstrapInstallTest {

    @Test
    void theStubInstallsTheBootstrapWhenTheProjectHasOne(@TempDir File dir) throws Exception {
        File f = new File(dir, "cn1app/SettingsBootstrap.class");
        assertTrue(f.getParentFile().mkdirs());
        new FileOutputStream(f).close();
        String install = Executor.annotationFrameworksInstallSource(dir, "    ");
        assertTrue(install.contains("new cn1app.SettingsBootstrap();"), install);
    }

    @Test
    void anAppWithoutItGetsNoInstallLine(@TempDir File dir) throws Exception {
        assertFalse(Executor.annotationFrameworksInstallSource(dir, "    ")
                .contains("SettingsBootstrap"));
    }
}
