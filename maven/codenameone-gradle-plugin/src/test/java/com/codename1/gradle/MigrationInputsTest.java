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
package com.codename1.gradle;

import com.codename1.project.BuildSystem;
import com.codename1.project.ProjectKind;
import com.codename1.project.ProjectLayouts;
import org.gradle.api.Task;
import org.gradle.api.tasks.TaskInputFilePropertyBuilder;
import org.gradle.api.tasks.TaskInputs;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertTrue;

/// The migration scripts are compiled into the application, so they are inputs
/// of the compile. They were not, and a build after a change to a script alone
/// kept the old schema.
class MigrationInputsTest {

    @Test
    void theScriptsOfAppAndBackendAreInputs(@TempDir File dir) {
        List<Object> files = new ArrayList<Object>();
        AppSupport.processingInputs(task(files), ProjectLayouts.of(BuildSystem.GRADLE, ProjectKind.APP, dir, dir), null);
        assertTrue(files.contains(new File(dir, "src/main/db/migration")), files.toString());
        assertTrue(files.contains(new File(dir, "src/main/resources/db/migration")), files.toString());
    }

    private static Task task(List<Object> files) {
        ClassLoader loader = MigrationInputsTest.class.getClassLoader();
        Object builder = Proxy.newProxyInstance(loader, new Class<?>[]{TaskInputFilePropertyBuilder.class},
                (proxy, method, args) -> proxy);
        Object inputs = Proxy.newProxyInstance(loader, new Class<?>[]{TaskInputs.class}, (proxy, method, args) -> {
            if ("files".equals(method.getName())) {
                files.addAll(Arrays.asList((Object[]) args[0]));
                return builder;
            }
            return null;
        });
        return (Task) Proxy.newProxyInstance(loader, new Class<?>[]{Task.class},
                (proxy, method, args) -> "getInputs".equals(method.getName()) ? inputs : null);
    }
}
