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
package com.codename1.settings.extensions;

import com.codename1.settings.project.ProjectBinding;

/// Desktop integration that opens another Codename One tool for the bound project, through
/// the build tool the project uses. Settings is where a developer looks for signing, and the
/// Certificate Wizard is a separate tool that needs the project handed to it.
public interface ToolLauncher {
    /// Starts the Certificate Wizard and returns once it is starting; it does not wait for
    /// the wizard's window to close. A build tool that starts and then fails -- the project's
    /// plugin has no such goal, nothing resolves offline -- has no window to say so in, so
    /// `failed` is told, on whatever thread noticed.
    void openCertificateWizard(ProjectBinding binding, Failed failed) throws Exception;

    /// Told when the launched build tool ended in failure.
    interface Failed {
        void failed(String message);
    }
}
