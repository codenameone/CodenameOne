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
package com.codename1.tools.uimodel;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.io.IOException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/// Which revision a project is compared with, in the checkouts people and build servers have.
class BaseTreeTest {
    @TempDir
    File tmp;

    private File repository(String branch) throws IOException {
        File root = new File(tmp, "origin");
        SourceChangesTest.write(new File(root, "a.txt"), "one");
        Proc.git(root, "init", "-q", "-b", branch);
        SourceChangesTest.commit(root, "one");
        return root;
    }

    private static String head(File root) throws IOException {
        return Proc.git(root, "rev-parse", "HEAD").trim();
    }

    private static String failure(File root, String base) {
        return assertThrows(IOException.class, () -> BaseTree.resolve(root, base)).getMessage();
    }

    /// The window compares the code with what the screens were compared with, unless that was the
    /// comparison of a branch that is not the one checked out.
    @Test
    void theCodeGoesWithTheScreensOfTheSameBranchOnly() throws IOException {
        File root = repository("main");
        String start = head(root);
        UiModelSession session = new UiModelSession(root, null);
        assertNull(session.comparedWith(), "nothing was compared");
        SourceChangesTest.write(new File(root, ".git/info/exclude"), "target/\n");
        File report = UiModelSession.reportFile(UiModelSession.outputDir(root));
        SourceChangesTest.write(report, "{\"sha\": \"" + start + "\"}");
        assertEquals(start.substring(0, 10), session.comparedWith());
        SourceChangesTest.write(new File(root, "a.txt"), "two");
        SourceChangesTest.commit(root, "two");
        assertEquals(start.substring(0, 10), session.comparedWith());
        SourceChangesTest.write(report, "{\"sha\": \"" + head(root) + "\"}");
        Proc.git(root, "checkout", "-q", "-b", "other", start);
        assertNull(session.comparedWith(), "another branch");
        // Whichever comparison is there by now, the one on show was made with this commit.
        assertEquals(start.substring(0, 10), session.base(start));
        assertNull(session.base("--all"), "no commit");
        SourceChangesTest.write(report, "{\"sha\": \"1234567890123456789012345678901234567890\"}");
        assertNull(session.comparedWith(), "a commit that is not here");
        SourceChangesTest.write(report, "{}");
        assertNull(session.comparedWith());
    }

    @Test
    void aBranchIsComparedWithWhereItLeftTheMainOne() throws IOException {
        File root = repository("main");
        String start = head(root);
        assertEquals(start, BaseTree.resolve(root, null));
        assertTrue(BaseTree.isUntouched(root, start));
        SourceChangesTest.write(new File(root, "ui-review.jsonl"), "{}");
        assertTrue(BaseTree.isUntouched(root, start), "a verdict changes no screen");
        Proc.git(root, "config", "status.showUntrackedFiles", "no");
        SourceChangesTest.write(new File(root, "New.java"), "class New {}");
        assertFalse(BaseTree.isUntouched(root, start));
        assertTrue(new File(root, "New.java").delete() && new File(root, "ui-review.jsonl").delete());
        Proc.git(root, "checkout", "-q", "-b", "work");
        SourceChangesTest.write(new File(root, "a.txt"), "two");
        assertFalse(BaseTree.isUntouched(root, start));
        SourceChangesTest.commit(root, "two");
        assertEquals(start, BaseTree.resolve(root, null));
        assertFalse(BaseTree.isUntouched(root, start));
    }

    /// git init, remote add and push, as for a project from the Initializr, leave no `origin/HEAD`, and
    /// nobody updates a main branch they do not work on.
    @Test
    void whatTheTeamMergedIsNotPartOfThisChange() throws IOException {
        File origin = repository("main");
        File mine = new File(tmp, "mine");
        Proc.git(tmp, "clone", "-q", origin.getPath(), mine.getPath());
        Proc.git(mine, "remote", "set-head", "origin", "--delete");
        SourceChangesTest.write(new File(origin, "a.txt"), "the team's");
        SourceChangesTest.commit(origin, "the team's");
        Proc.git(mine, "-c", "remote.origin.followRemoteHEAD=never", "fetch", "-q");
        Proc.git(mine, "checkout", "-q", "-b", "feature", "origin/main");
        SourceChangesTest.write(new File(mine, "b.txt"), "mine");
        SourceChangesTest.commit(mine, "mine");
        assertEquals(head(origin), BaseTree.resolve(mine, null));
        // Here the main branch has more than the one on the server, and this started from that.
        Proc.git(mine, "checkout", "-q", "-B", "main");
        Proc.git(mine, "checkout", "-q", "-b", "next");
        String start = head(mine);
        SourceChangesTest.write(new File(mine, "c.txt"), "next");
        SourceChangesTest.commit(mine, "next");
        assertEquals(start, BaseTree.resolve(mine, null));
    }

    /// What a hook of the repository runs is told where that is, as seen from the top of it.
    @Test
    void aProjectBelowTheRepositoryIsComparedFromAHook() throws Exception {
        File root = repository("main");
        SourceChangesTest.write(new File(root, "app/pom.xml"), "<project></project>");
        SourceChangesTest.commit(root, "app");
        ProcessBuilder hook = new ProcessBuilder(System.getProperty("java.home") + "/bin/java", "-cp",
                System.getProperty("java.class.path"), Hook.class.getName(), new File(root, "app").getPath());
        hook.environment().put("GIT_DIR", ".git");
        hook.environment().put("GIT_INDEX_FILE", ".git/index");
        hook.redirectErrorStream(true);
        Process p = hook.start();
        try (java.util.Scanner said = new java.util.Scanner(p.getInputStream(), "UTF-8").useDelimiter("\\A")) {
            // A virtual machine may have something of its own to say first.
            String all = said.hasNext() ? said.next().trim() : "";
            assertTrue(all.endsWith(head(root)), all);
        }
        assertEquals(0, p.waitFor());
    }

    /// What `aProjectBelowTheRepositoryIsComparedFromAHook` starts.
    public static final class Hook {
        public static void main(String[] args) throws IOException {
            System.out.println(BaseTree.resolve(new File(args[0]), null));
        }
    }

    /// As a build server checks out a pull request: one commit, and no branch.
    @Test
    void aShallowCheckoutIsAnErrorAndNotAnEmptyComparison() throws IOException {
        File origin = repository("main");
        SourceChangesTest.write(new File(origin, "a.txt"), "two");
        SourceChangesTest.commit(origin, "two");
        File ci = new File(tmp, "ci");
        Proc.mkdirs(ci);
        Proc.git(ci, "init", "-q");
        Proc.git(ci, "fetch", "-q", "--depth", "1", origin.toURI().toString().replace("file:/", "file:///"), "HEAD");
        Proc.git(ci, "checkout", "-q", "FETCH_HEAD");
        assertTrue(failure(ci, null).contains("git fetch --unshallow"), failure(ci, null));
        assertTrue(failure(ci, "main").contains("git fetch --unshallow"), failure(ci, "main"));
    }

    /// The project gave up master for main, and a clone made before that still takes master for it.
    @Test
    void aMainBranchThatWasRenamedSinceTheClone() throws IOException {
        File origin = repository("master");
        File clone = new File(tmp, "clone");
        Proc.git(tmp, "clone", "-q", origin.getPath(), clone.getPath());
        Proc.git(origin, "checkout", "-q", "-b", "main");
        SourceChangesTest.write(new File(origin, "a.txt"), "somebody else's");
        SourceChangesTest.commit(origin, "somebody else's");
        String main = Proc.git(origin, "rev-parse", "HEAD").trim();
        Proc.git(clone, "fetch", "-q");
        assertEquals("origin/master", Proc.git(clone, "rev-parse", "--abbrev-ref", "origin/HEAD").trim());
        String first = Proc.git(clone, "rev-parse", "HEAD").trim();
        assertEquals(first, BaseTree.resolve(clone, null), "not started from main");
        Proc.git(clone, "checkout", "-q", "-b", "mine", "origin/main");
        SourceChangesTest.write(new File(clone, "b.txt"), "mine");
        SourceChangesTest.commit(clone, "mine");
        assertEquals(main, BaseTree.resolve(clone, null));
        // What is on the main branch here and not pushed yet is a change too.
        Proc.git(clone, "checkout", "-q", "-B", "main", "mine");
        assertEquals(main, BaseTree.resolve(clone, null));
    }

    @Test
    void aMainBranchOfAnotherNameHasToBeNamed() throws IOException {
        File root = repository("develop");
        assertEquals(head(root), BaseTree.resolve(root, null), "the only branch there is");
        String start = head(root);
        Proc.git(root, "checkout", "-q", "-b", "work");
        SourceChangesTest.write(new File(root, "a.txt"), "two");
        SourceChangesTest.commit(root, "two");
        assertTrue(failure(root, null).contains("cn1.uidiff.base"), failure(root, null));
        assertEquals(start, BaseTree.resolve(root, "develop"));
    }

    /// A project in a larger repository, whose build copies the themes from the top of that.
    @Test
    void whatTheBuildReadsAboveTheProjectIsThereToo() throws IOException {
        String[][] cases = {{"common/pom.xml", "<fileset dir=\"${project.basedir}/../../../Themes\">", "true"},
            {"build.gradle.kts", "from(\"../../Themes\")", "true"},
            {"common/build.gradle", "from \"$rootDir/../../Themes\"", "true"},
            {"common/build.gradle", "from \"$rootDir/../shared\"", "true"},
            {"common/build.gradle", "from \"../shared\"", "false"},
            {"common/pom.xml", "<relativePath>../pom.xml</relativePath> <!-- 1...3, a..b -->", "false"},
            {"common/pom.xml", "<dir>${basedir}/../../../../elsewhere</dir>", "false"},
            {"common/readme.txt", "../../../Themes", "false"}};
        for (int i = 0; i < cases.length; i++) {
            File repo = new File(tmp, "above" + i);
            File project = new File(repo, "apps/shop");
            assertTrue(new File(project, "common").mkdirs() && new File(repo, "Themes").mkdirs());
            for (String[] f : new String[][]{{"Themes/a.res", "a"}, {"apps/shop/pom.xml", "<project/>"},
                {"apps/shop/" + cases[i][0], cases[i][1] + "\n"}}) {
                java.nio.file.Files.write(new File(repo, f[0]).toPath(), f[1].getBytes("UTF-8"));
            }
            Proc.git(repo, "init", "-q", "-b", "main");
            Proc.git(repo, "config", "grep.fullName", "true");
            Proc.git(repo, "add", "-A");
            Proc.git(repo, "-c", "user.name=t", "-c", "user.email=t@example.com", "commit", "-q", "-m", "one");
            File out = new File(tmp, "out" + i);
            File there = BaseTree.export(project, head(repo), out);
            assertEquals(new File(out, "apps/shop"), new File(there.getPath()));
            assertTrue(new File(there, "pom.xml").isFile());
            assertEquals(cases[i][2], "" + new File(out, "Themes/a.res").isFile(), cases[i][1]);
        }
    }

    /// Whether a build needs what is above it is a question about the base: the parent can be gone by now.
    @Test
    void theParentPomTheBaseHadIsThereToo() throws IOException {
        File repo = new File(tmp, "parent");
        File project = new File(repo, "shop");
        SourceChangesTest.write(new File(repo, "pom.xml"), "<project/>");
        SourceChangesTest.write(new File(project, "pom.xml"), "<project><parent></parent></project>");
        Proc.git(repo, "init", "-q", "-b", "main");
        SourceChangesTest.commit(repo, "one");
        String withParent = head(repo);
        SourceChangesTest.write(new File(project, "pom.xml"), "<project/>");
        SourceChangesTest.commit(repo, "two");
        BaseTree.export(project, withParent, new File(tmp, "with"));
        assertTrue(new File(tmp, "with/pom.xml").isFile());
        BaseTree.export(project, head(repo), new File(tmp, "without"));
        assertFalse(new File(tmp, "without/pom.xml").exists());
        SourceChangesTest.write(new File(repo, "new/pom.xml"), "<project/>");
        assertTrue(org.junit.jupiter.api.Assertions.assertThrows(IOException.class, () -> BaseTree.export(
                new File(repo, "new"), withParent, new File(tmp, "none"))).getMessage().contains("not in git at"));
    }

    /// The line ends git writes are those the base asks for, and not those asked for since.
    @Test
    void theBaseIsWrittenAsItsOwnAttributesSay() throws IOException {
        File root = repository("main");
        SourceChangesTest.write(new File(root, "words.txt"), "one\ntwo\n");
        SourceChangesTest.write(new File(root, "windows.bat"), "one\ntwo\n");
        SourceChangesTest.write(new File(root, ".gitattributes"), "*.txt text eol=lf\n*.bat text eol=crlf\n");
        SourceChangesTest.commit(root, "words");
        SourceChangesTest.write(new File(root, ".gitattributes"), "*.txt text eol=crlf\n*.bat text eol=lf\n");
        File there = BaseTree.export(root, head(root), new File(tmp, "attributes"));
        assertEquals("one\ntwo\n", read(new File(there, "words.txt")));
        assertEquals("one\r\ntwo\r\n", read(new File(there, "windows.bat")));
        assertFalse(new File(there, ".git").exists());
    }

    /// Such as one that puts a version into a file, or takes the comments out of it.
    @Test
    void aFilterThatIsAScriptOfTheRepositoryIsFound() throws IOException {
        org.junit.jupiter.api.Assumptions.assumeFalse(Proc.isWindows(), "the script is one of a shell");
        File root = repository("main");
        SourceChangesTest.write(new File(root, "tools/smudge.sh"), "#!/bin/sh\nsed s/VERSION/seven/\n");
        assertTrue(new File(root, "tools/smudge.sh").setExecutable(true));
        SourceChangesTest.write(new File(root, "app/words.txt"), "this is VERSION\n");
        SourceChangesTest.write(new File(root, ".gitattributes"), "*.txt filter=version\n");
        SourceChangesTest.commit(root, "words");
        Proc.git(root, "config", "filter.version.smudge", "tools/smudge.sh");
        Proc.git(root, "config", "filter.version.required", "true");
        File there = BaseTree.export(root, head(root), new File(tmp, "filtered"));
        assertEquals("this is seven\n", read(new File(there, "app/words.txt")));
    }

    private static String read(File f) throws IOException {
        return new String(java.nio.file.Files.readAllBytes(f.toPath()), "UTF-8");
    }

    /// Styles that several projects of a repository have in common.
    @Test
    void whatAProjectLinksToIsThereToo() throws IOException {
        org.junit.jupiter.api.Assumptions.assumeFalse(Proc.isWindows(), "links need a right there");
        File repo = new File(tmp, "linked");
        SourceChangesTest.write(new File(repo, "shared/css/theme.css"), "Label {}\n");
        SourceChangesTest.write(new File(repo, "apps/my shop/pom.xml"), "<project/>");
        SourceChangesTest.write(new File(repo, "apps/other/pom.xml"), "<project/>");
        java.nio.file.Files.createSymbolicLink(new File(repo, "apps/my shop/css").toPath(),
                java.nio.file.Paths.get("../../shared/css"));
        java.nio.file.Files.createSymbolicLink(new File(repo, "apps/other/build.xml").toPath(),
                java.nio.file.Paths.get("pom.xml"));
        Proc.git(repo, "init", "-q", "-b", "main");
        SourceChangesTest.commit(repo, "one");
        File shop = new File(repo, "apps/my shop");
        File there = BaseTree.export(shop, head(repo), new File(tmp, "linked-base"));
        assertTrue(new File(there, "css/theme.css").isFile());
        BaseTree.export(new File(repo, "apps/other"), head(repo), new File(tmp, "alone"));
        assertFalse(new File(tmp, "alone/shared").exists(), "it needs nothing from there");
        // The verdicts on what was compared are no change of it, whatever the directory is called.
        SourceChangesTest.write(new File(shop, "ui-review.jsonl"), "{}\n");
        assertTrue(BaseTree.isUntouched(shop, head(repo)));
        SourceChangesTest.write(new File(shop, "new.txt"), "one");
        assertFalse(BaseTree.isUntouched(shop, head(repo)));
    }

    /// What git lists of a submodule is its commit, and the files are in another repository.
    @Test
    void theBaseHasItsSubmodules() throws IOException {
        File lib = new File(tmp, "lib");
        SourceChangesTest.write(new File(lib, "src/Lib.java"), "one");
        Proc.git(lib, "init", "-q", "-b", "main");
        SourceChangesTest.commit(lib, "one");
        File root = new File(tmp, "shop");
        SourceChangesTest.write(new File(root, "pom.xml"), "<project/>");
        Proc.git(root, "init", "-q", "-b", "main");
        Proc.git(root, "-c", "protocol.file.allow=always", "submodule", "add", "-q", lib.getAbsolutePath(), "libs/a b");
        SourceChangesTest.commit(root, "one");
        String base = head(root);
        File own = new File(root, "libs/a b");
        SourceChangesTest.write(new File(own, "src/Lib.java"), "two");
        SourceChangesTest.commit(own, "two");
        SourceChangesTest.commit(root, "two");
        File then = BaseTree.export(root, base, new File(tmp, "then"));
        assertEquals("one", new String(java.nio.file.Files.readAllBytes(
                new File(then, "libs/a b/src/Lib.java").toPath()), "UTF-8"));
        File now = BaseTree.export(root, head(root), new File(tmp, "now"));
        assertEquals("two", new String(java.nio.file.Files.readAllBytes(
                new File(now, "libs/a b/src/Lib.java").toPath()), "UTF-8"));
        // One that was never checked out is said, and the rest is there: not every build needs it.
        File clone = new File(tmp, "clone");
        Proc.git(tmp, "clone", "-q", root.getAbsolutePath(), "clone");
        File without = BaseTree.export(clone, head(clone), new File(tmp, "without"));
        assertTrue(new File(without, "pom.xml").isFile());
        assertFalse(new File(without, "libs/a b/pom.xml").exists(), "that is the repository around it");
    }

    @Test
    void aProjectWithoutHistoryIsToldHowToGetOne() throws IOException {
        File root = new File(tmp, "new");
        SourceChangesTest.write(new File(root, "a.txt"), "one");
        assertTrue(failure(root, null).contains("git init"), failure(root, null));
        Proc.git(root, "init", "-q");
        assertTrue(failure(root, null).contains("has no commit yet"), failure(root, null));
    }

    @Test
    void theReviewFileOfTheBaseIsRead() throws IOException {
        File root = repository("main");
        File review = new File(root, "ui-review.jsonl");
        assertTrue(BaseTree.lines(root, head(root), review).isEmpty());
        SourceChangesTest.write(review, "{\"a\":1}\n");
        SourceChangesTest.commit(root, "reviewed");
        assertTrue(BaseTree.lines(root, head(root), review).contains("{\"a\":1}"));
        assertTrue(BaseTree.lines(root, head(root), new File(tmp, "elsewhere.jsonl")).isEmpty());
    }
}
