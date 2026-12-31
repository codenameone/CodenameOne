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
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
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
                new HashSet<String>(Arrays.asList("a/KeptMapper")), listed, listed + 60000, null);

        assertFalse(gone.exists());
        assertFalse(goneInner.exists());
        assertFalse(goneSource.exists(), "the source copy goes with the class");
        assertTrue(kept.exists(), "generated again this run");
        assertTrue(javacs.exists(), "written after the list: the project's own now");
    }

    /// A service the processors weave is the project's own class. The second run finds it
    /// woven and leaves it alone, which must not read as "no longer generated".
    @Test
    void aClassOfTheProjectThatWasRewrittenIsNeverAnOrphan(@TempDir Path tmp) throws Exception {
        File classes = tmp.resolve("classes").toFile();
        Map<String, Long> before = new HashMap<String, Long>();
        before.put("a/Service", 1000L);
        before.put("a/OldMapper", 1000L);
        before.put("a/NowASource", 9000L);
        Set<String> written = new HashSet<String>(Arrays.asList("a/Service", "a/OldMapper", "a/NewMapper",
                "a/NowASource"));
        Set<String> added = AnnotationProcessing.added(before, written,
                new HashSet<String>(Arrays.asList("a/OldMapper", "a/NowASource")), 5000L);
        assertEquals("[a/NewMapper, a/OldMapper]", added.toString());

        File service = write(new File(classes, "a/Service.class"), 1700000000000L);
        AnnotationProcessing.removeOrphans(classes, added, new HashSet<String>(), 1700000009000L, 1700000060000L, null);
        assertTrue(service.exists());
    }

    /// Times in whole seconds: a class written again in the second it was last listed in.
    @Test
    void aClassWrittenInTheSameSecondIsLeftForTheNextRun(@TempDir Path tmp) throws Exception {
        File classes = tmp.resolve("classes").toFile();
        File same = write(new File(classes, "a/Mapper.class"), 1700000000000L);
        Set<String> last = new HashSet<String>(Arrays.asList("a/Mapper"));
        assertEquals(last, AnnotationProcessing.removeOrphans(classes, last, new HashSet<String>(),
                1700000000000L, 1700000000700L, null));
        assertTrue(same.exists());
        assertTrue(AnnotationProcessing.removeOrphans(classes, last, new HashSet<String>(),
                1700000000000L, 1700000009000L, null).isEmpty());
        assertFalse(same.exists());
    }

    /// The project now has a class by that name, compiled in the second the list was written.
    @Test
    void aClassWithASourceOfItsOwnIsKept(@TempDir Path tmp) throws Exception {
        File classes = tmp.resolve("classes").toFile();
        File root = tmp.resolve("src").toFile();
        write(new File(root, "a/Mapper.java"), 1700000000000L);
        File mine = write(new File(classes, "a/Mapper.class"), 1700000000000L);
        File inner = write(new File(classes, "a/Mapper$1.class"), 1700000000000L);
        File copy = write(new File(JavaSourceCompiler.generatedSourcesDir(classes), "a/Gone.java"), 1700000000000L);
        File gone = write(new File(classes, "a/Gone.class"), 1700000000000L);
        AnnotationProcessing.removeOrphans(classes, new HashSet<String>(Arrays.asList("a/Mapper", "a/Mapper$1",
                "a/Gone")), new HashSet<String>(), 1700000000000L, 1700000009000L,
                Arrays.asList(root.getPath(), JavaSourceCompiler.generatedSourcesDir(classes).getPath()));
        assertTrue(mine.exists() && inner.exists());
        assertFalse(gone.exists() || copy.exists(), "the processors' own copy is no source of the project");
    }

    private static File compiled(File f, String name, String source) throws Exception {
        org.objectweb.asm.ClassWriter cw = new org.objectweb.asm.ClassWriter(0);
        cw.visit(org.objectweb.asm.Opcodes.V1_8, org.objectweb.asm.Opcodes.ACC_PUBLIC, name, null,
                "java/lang/Object", null);
        cw.visitSource(source, null);
        cw.visitEnd();
        Files.createDirectories(f.getParentFile().toPath());
        Files.write(f.toPath(), cw.toByteArray());
        assertTrue(f.setLastModified(1700000000000L));
        return f;
    }

    /// The mapper of a nested type has its owner's name in front and a source of its own: the
    /// owner's being there does not make the mapper the project's.
    @Test
    void theMapperOfANestedTypeIsNotItsOwners(@TempDir Path tmp) throws Exception {
        File classes = tmp.resolve("classes").toFile();
        File root = tmp.resolve("src").toFile();
        write(new File(root, "a/Outer.java"), 1700000000000L);
        File mapper = compiled(new File(classes, "a/Outer$InnerCn1Mapper.class"), "a/Outer$InnerCn1Mapper",
                "Outer$InnerCn1Mapper.java");
        File nested = compiled(new File(classes, "a/Outer$Kept.class"), "a/Outer$Kept", "Outer.java");
        AnnotationProcessing.removeOrphans(classes,
                new HashSet<String>(Arrays.asList("a/Outer$InnerCn1Mapper", "a/Outer$Kept")), new HashSet<String>(),
                1700000000000L, 1700000009000L, Arrays.asList(root.getPath()));
        assertFalse(mapper.exists());
        assertTrue(nested.exists());
    }

    /// The project took the name over with a Kotlin class, whose file can lie anywhere.
    @Test
    void aClassCompiledFromKotlinIsTheProjects(@TempDir Path tmp) throws Exception {
        File classes = tmp.resolve("classes").toFile();
        File mine = compiled(new File(classes, "a/Mapper.class"), "a/Mapper", "Mappers.kt");
        AnnotationProcessing.removeOrphans(classes, new HashSet<String>(Arrays.asList("a/Mapper")),
                new HashSet<String>(), 1700000000000L, 1700000009000L, Arrays.asList(tmp.resolve("src").toString()));
        assertTrue(mine.exists());
    }

    /// When the source cannot be deleted the class stays, so that the next build finds both.
    @Test
    void aSourceThatCannotBeDeletedIsTriedAgain(@TempDir Path tmp) throws Exception {
        File classes = tmp.resolve("classes").toFile();
        File f = compiled(new File(classes, "a/Old.class"), "a/Old", "Old.java");
        File copy = new File(com.codename1.maven.annotations.JavaSourceCompiler.generatedSourcesDir(classes), "a/Old.java");
        write(copy, 1700000000000L);
        HashSet<String> last = new HashSet<String>(Arrays.asList("a/Old"));
        // a directory that takes no change keeps the file; an administrator can delete it all the same
        org.junit.jupiter.api.Assumptions.assumeTrue(copy.getParentFile().setWritable(false)
                && !Files.isWritable(copy.getParentFile().toPath()));
        try {
            org.junit.jupiter.api.Assertions.assertThrows(com.codename1.build.BuildExecutionException.class,
                    () -> AnnotationProcessing.removeOrphans(classes, last, new HashSet<String>(),
                            1700000000000L, 1700000009000L, new java.util.ArrayList<String>()));
            assertTrue(f.exists());
        } finally {
            copy.getParentFile().setWritable(true);
        }
        AnnotationProcessing.removeOrphans(classes, last, new HashSet<String>(),
                1700000000000L, 1700000009000L, new java.util.ArrayList<String>());
        assertFalse(f.exists());
        assertFalse(copy.exists());
    }
}
