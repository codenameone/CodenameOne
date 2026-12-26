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

package com.codename1.maven;

import com.codename1.maven.annotations.JavaSourceCompiler;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashSet;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// A class the processors generated last build and no longer do (its shared type was
/// deleted) goes, and so does the copy of its source; one they still generate, and one
/// javac wrote since, stay.
class AnnotationProcessingOrphansTest {
    private static File write(File f, long modified) throws Exception {
        Files.createDirectories(f.getParentFile().toPath());
        Files.write(f.toPath(), new byte[] {1});
        assertTrue(f.setLastModified(modified));
        return f;
    }

    @Test
    void whatTheProcessorsNoLongerGenerateIsDeleted(@TempDir Path tmp) throws Exception {
        File classes = tmp.resolve("classes").toFile();
        long listed = 1700000000000L;
        File gone = write(new File(classes, "a/GoneMapper.class"), listed - 5000);
        File goneInner = write(new File(classes, "a/GoneMapper$1.class"), listed - 5000);
        File goneSource = write(new File(JavaSourceCompiler.generatedSourcesDir(classes), "a/GoneMapper.java"),
                listed - 5000);
        File kept = write(new File(classes, "a/KeptMapper.class"), listed + 9000);
        File javacs = write(new File(classes, "a/NowASource.class"), listed + 9000);

        AnnotationProcessing.removeOrphans(classes,
                new HashSet<String>(Arrays.asList("a/GoneMapper", "a/GoneMapper$1", "a/KeptMapper", "a/NowASource")),
                new HashSet<String>(Arrays.asList("a/KeptMapper")), listed);

        assertFalse(gone.exists());
        assertFalse(goneInner.exists());
        assertFalse(goneSource.exists(), "the source copy goes with the class");
        assertTrue(kept.exists(), "generated again this run");
        assertTrue(javacs.exists(), "written after the list: the project's own now");
    }
}
