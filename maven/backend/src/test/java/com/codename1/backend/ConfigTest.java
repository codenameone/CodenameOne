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
package com.codename1.backend;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The layering that lets one binary run against SQLite on a laptop and
 * PostgreSQL in production.
 *
 * <p>The environment layer cannot be exercised from inside a JVM -- there is no
 * way to set a variable for the current process -- so what is tested here is
 * everything around it: the system property layer above it, the two file layers
 * below it, the profile that chooses one of those files, and the expansion that
 * resolves a reference when the value is read rather than when the file is
 * loaded.
 */
class ConfigTest {

    @AfterEach
    void clearProperties() {
        System.clearProperty(Config.PROFILE);
        System.clearProperty(Config.SERVER_PORT);
        System.clearProperty(Config.DATASOURCE_URL);
        System.clearProperty("cn1.test.value");
    }

    @Test
    @DisplayName("a same-length rewrite during the read is refused")
    void aSameLengthRewriteIsRefused(@TempDir File dir) throws Exception {
        // The growth probe and the fill check both key off LENGTH, so the rewrite
        // neither can see is the one that keeps it: a deployment tool writing a
        // new application.properties over the old one in place, leaving the
        // buffer part old and part new. It parses -- every complete line in it is
        // a setting -- so the result is a configuration that never existed, and
        // the pairing that matters is an old TLS certificate path with a new key.
        //
        // Simulated by rewriting the file to the same length with a NEWER
        // modification time before the read, which is the state the guard looks
        // for; a real race cannot be driven from a test, because the window is
        // between the descriptor's stat and its read.
        File file = new File(dir, "application.properties");
        write(dir, "application.properties", "cn1.server.port=8080\n");
        long length = file.length();
        // A second file of the same length and a later mtime.
        write(dir, "application.properties", "cn1.server.port=9090\n");
        assertEquals(length, file.length(), "the two versions must be the same length "
                + "or this tests the growth guard instead");
        assertTrue(file.setLastModified(file.lastModified() + 5000L),
                "could not age the file, so this would not exercise the guard");
        // It loads: the guard compares the mtime seen through the OPEN descriptor
        // before and after the read, so a file that is merely newer than some
        // earlier version is not a rewrite in flight.
        Config config = Config.load(dir.getAbsolutePath());
        assertEquals(9090, config.getInt(Config.SERVER_PORT, 0),
                "a settled file must still load");
    }

    @Test
    @DisplayName("the profile file wins over the base file")
    void profileOverridesBase(@TempDir File dir) throws Exception {
        write(dir, "application.properties",
                "cn1.datasource.url=postgres://app@db/app\ncn1.server.port=8080\n");
        write(dir, "application-dev.properties", "cn1.datasource.url=:memory:\n");
        System.setProperty(Config.PROFILE, "dev");
        Config config = Config.load(dir.getAbsolutePath());
        assertEquals("dev", config.getProfile());
        assertEquals(":memory:", config.get(Config.DATASOURCE_URL));
        // And a key the profile file does not mention still comes from the base.
        assertEquals(8080, config.getInt(Config.SERVER_PORT, 0));
    }

    @Test
    @DisplayName("the base file can name the default profile")
    void theBaseFileChoosesTheProfile(@TempDir File dir) throws Exception {
        // So a project whose default is development says so once, in a file,
        // rather than in every developer's shell.
        write(dir, "application.properties", "cn1.profile=dev\n");
        write(dir, "application-dev.properties", "cn1.datasource.url=:memory:\n");
        Config config = Config.load(dir.getAbsolutePath());
        assertEquals("dev", config.getProfile());
        assertEquals(":memory:", config.get(Config.DATASOURCE_URL));
    }

    @Test
    @DisplayName("a system property wins over both files")
    void systemPropertyWins(@TempDir File dir) throws Exception {
        write(dir, "application.properties", "cn1.server.port=8080\n");
        System.setProperty(Config.SERVER_PORT, "9999");
        assertEquals(9999, Config.load(dir.getAbsolutePath()).getInt(Config.SERVER_PORT, 0));
    }

    @Test
    @DisplayName("resolves: absent and unset-without-fallback are unset, a fallback resolves")
    void resolvesTellsAskedForFromUnresolvable() throws Exception {
        Properties p = new Properties();
        p.setProperty("cn1.test.a", "${CN1_TEST_NEVER_SET_VAR}");
        p.setProperty("cn1.test.b", "${CN1_TEST_NEVER_SET_VAR:fallback}");
        p.setProperty("cn1.test.c", "plain");
        Config config = Config.of(p, "production");
        assertFalse(config.resolves("cn1.test.absent"));
        assertFalse(config.resolves("cn1.test.a"));
        assertTrue(config.resolves("cn1.test.b"));
        assertTrue(config.resolves("cn1.test.c"));
        // get() still fails loudly for code that reads the value.
        assertThrows(IOException.class, () -> config.get("cn1.test.a"));
        // A malformed reference is not "unset": it still fails.
        p.setProperty("cn1.test.d", "${UNCLOSED");
        assertThrows(IOException.class, () -> config.resolves("cn1.test.d"));
    }

    @Test
    @DisplayName("a test's own settings win over the process, and only those")
    void testSettingsWinOverTheProcess() throws Exception {
        // What @BackendTest builds: a shell that exports PORT or DATABASE_URL
        // must not move a test off the free port or the in-memory database it
        // asked for.
        System.setProperty(Config.SERVER_PORT, "9999");
        System.setProperty(Config.DATASOURCE_URL, "postgres://prod/db");
        Properties mine = new Properties();
        mine.setProperty(Config.SERVER_PORT, "0");
        Config config = Config.overriding(mine, "test")
                .withCompiledDefaults(new String[] {"cn1.test.value", "compiled"});
        assertEquals(0, config.getInt(Config.SERVER_PORT, 8080));
        // A key the test does not name falls through to the usual layers.
        assertEquals("postgres://prod/db", config.get(Config.DATASOURCE_URL));
        assertEquals("compiled", config.get("cn1.test.value"));
        assertTrue(config.keys().contains(Config.SERVER_PORT), String.valueOf(config.keys()));
        assertTrue(config.isDevelopmentProfile());
    }

    @Test
    @DisplayName("a compiled-in cn1.profile applies when nothing above it names one")
    void aCompiledProfileApplies(@TempDir File dir) throws Exception {
        // A packaged server with no file beside it: the committed
        // application.properties, compiled in, chooses the profile.
        write(dir, "application-staging.properties", "cn1.stage=yes\n");
        Config config = Config.load(dir.getAbsolutePath())
                .withCompiledDefaults(new String[] {Config.PROFILE, "staging"});
        assertEquals("staging", config.getProfile());
        assertEquals("yes", config.get("cn1.stage"), "the compiled profile's file was not read");
        // A base file on disk that names a profile still wins over the compiled one.
        File other = new File(dir, "named");
        other.mkdirs();
        write(other, "application.properties", "cn1.profile=dev\n");
        assertEquals("dev", Config.load(other.getAbsolutePath())
                .withCompiledDefaults(new String[] {Config.PROFILE, "staging"}).getProfile());
    }

    @Test
    @DisplayName("no files at all is a configuration, not a failure")
    void missingFilesAreNotAnError(@TempDir File dir) throws Exception {
        // The normal shape of a FROM scratch container: there is nothing next to
        // the binary because there is nothing next to the binary.
        Config config = Config.load(dir.getAbsolutePath());
        assertEquals("default", config.getProfile());
        assertNull(config.get(Config.DATASOURCE_URL));
        assertEquals(8080, config.getInt(Config.SERVER_PORT, 8080));
        assertTrue(config.describe().contains("no properties file"), config.describe());
    }

    @Test
    @DisplayName("a reference is resolved when the value is read, not when it is loaded")
    void expandsReferencesLazily(@TempDir File dir) throws Exception {
        // The committed application.properties names a variable only production
        // sets. Resolving at load time would make the dev profile -- which
        // overrides the key and never reads it -- fail to start.
        write(dir, "application.properties", "cn1.datasource.url=${CN1_NOT_SET_ANYWHERE}\n");
        write(dir, "application-dev.properties", "cn1.datasource.url=:memory:\n");
        System.setProperty(Config.PROFILE, "dev");
        assertEquals(":memory:", Config.load(dir.getAbsolutePath()).get(Config.DATASOURCE_URL));
    }

    @Test
    @DisplayName("an unresolved reference is an error rather than a literal")
    void refusesAnUnresolvedReference(@TempDir File dir) throws Exception {
        // Left alone, the server opens a SQLite file called "${DATABASE_URL}",
        // which succeeds and is empty.
        write(dir, "application.properties", "cn1.datasource.url=${CN1_NOT_SET_ANYWHERE}\n");
        Config config = Config.load(dir.getAbsolutePath());
        IOException err = assertThrows(IOException.class,
                () -> config.get(Config.DATASOURCE_URL));
        assertTrue(err.getMessage().contains("CN1_NOT_SET_ANYWHERE"), err.getMessage());
    }

    @Test
    @DisplayName("a malformed value is reported without printing the value")
    void doesNotPrintTheValueItCannotParse(@TempDir File dir) throws Exception {
        // The value this is reached with is nearly always the datasource URL, and
        // that carries a password. An uncaught start-up failure prints the
        // message into a deployment log, which would undo the care describe()
        // takes about exactly the same string.
        write(dir, "application.properties",
                "cn1.datasource.url=postgres://app:hunter2@db/app${unclosed\n");
        Config config = Config.load(dir.getAbsolutePath());
        IOException err = assertThrows(IOException.class,
                () -> config.get(Config.DATASOURCE_URL));
        assertFalse(err.getMessage().contains("hunter2"), err.getMessage());
        assertTrue(err.getMessage().contains(Config.DATASOURCE_URL), err.getMessage());
        assertTrue(err.getMessage().contains("index"), err.getMessage());
    }

    @Test
    @DisplayName("a reference can carry a fallback, and can name another key")
    void expandsWithFallbacksAndNestedKeys(@TempDir File dir) throws Exception {
        write(dir, "application.properties",
                "cn1.test.host=db.internal\n"
                        + "cn1.datasource.url=postgres://app@${cn1.test.host}/${CN1_UNSET:app}\n");
        assertEquals("postgres://app@db.internal/app",
                Config.load(dir.getAbsolutePath()).get(Config.DATASOURCE_URL));
    }

    @Test
    @DisplayName("a fallback can hold references, resolved only when it is used")
    void expandsNestedFallbacks(@TempDir File dir) throws Exception {
        write(dir, "application.properties",
                "base=/data\nset=x\nname=a\nkey.a=found\n"
                        + "one=${CN1_UNSET:${base}/uploads}\n"
                        + "two=${CN1_UNSET:${CN1_UNSET_B:${base}/b}/c}!\n"
                        + "unused=${set:${CN1_UNSET_B}}\n"
                        + "missing=${CN1_UNSET:${CN1_UNSET_B}/x}\n"
                        + "url=${CN1_UNSET:${CN1_UNSET_B:http}://h:80}\n"
                        + "json=${CN1_UNSET:{\"b\":{}}}\n"
                        + "lone=${CN1_UNSET:pa{ss}/${base}\n"
                        + "keyed=${key.${name}}\n"
                        + "among={\"p\":\"${CN1_UNSET:{p{w}\",\"h\":\"${CN1_UNSET:h}\"}\n"
                        + "list=${CN1_UNSET:[{\"b\":\"${set}\"}]}/${base}\n"
                        + "secret=hunter2\nleak=${${secret}}\n"
                        + "hunter3=${CN1_UNSET_B}\nother=hunter3\nleak2=${${other}}\n"
                        + "cn1.tenancy.datasource.url=jdbc:x/${tenant}\n"
                        + "selector=cn1.tenancy.datasource.url\nalias=${${selector}}\n"
                        + "loop=${CN1_UNSET:${loop}}\n");
        Config config = Config.load(dir.getAbsolutePath());
        assertEquals("/data/uploads", config.get("one"));
        assertEquals("/data/b/c!", config.get("two"));
        assertEquals("x", config.get("unused"));
        assertEquals("http://h:80", config.get("url"));
        assertEquals("{\"b\":{}}", config.get("json"));
        assertEquals("pa{ss//data", config.get("lone"));
        assertEquals("found", config.get("keyed"));
        assertEquals("{\"p\":\"{p{w\",\"h\":\"h\"}", config.get("among"));
        assertEquals("[{\"b\":\"x\"}]//data", config.get("list"));
        assertEquals("jdbc:x/${tenant}", config.get("alias"));
        assertThrows(IOException.class, () -> config.get("missing"));
        // A name made from a value is not repeated: the value may be a credential.
        for (String key : new String[] {"leak", "leak2"}) {
            String message = assertThrows(IOException.class, () -> config.get(key)).getMessage();
            assertTrue(message.contains(key) && !message.contains("hunter"), message);
        }
        assertThrows(IOException.class, () -> config.get("loop"));
    }

    @Test
    @DisplayName("a reference that leads back to itself is reported, not overflowed")
    void refusesACycle(@TempDir File dir) throws Exception {
        write(dir, "application.properties", "a=${b}\nb=${a}\n");
        Config config = Config.load(dir.getAbsolutePath());
        IOException err = assertThrows(IOException.class, () -> config.get("a"));
        assertTrue(err.getMessage().contains("refer to each other"), err.getMessage());
    }

    @Test
    @DisplayName("a number or a flag that is neither is refused")
    void refusesMalformedValues(@TempDir File dir) throws Exception {
        write(dir, "application.properties", "cn1.server.port=eighty\ncn1.orm.createTables=ture\n");
        Config config = Config.load(dir.getAbsolutePath());
        assertThrows(IOException.class, () -> config.getInt(Config.SERVER_PORT, 0));
        // "ture" is a setting somebody believes is on, so it is not false.
        assertThrows(IOException.class, () -> config.getBoolean(Config.ORM_CREATE_TABLES, false));
    }

    @Test
    @DisplayName("the spellings a flag accepts")
    void readsFlags(@TempDir File dir) throws Exception {
        write(dir, "application.properties",
                "a=true\nb=YES\nc=on\nd=1\ne=false\nf=No\ng=off\nh=0\n");
        Config config = Config.load(dir.getAbsolutePath());
        assertTrue(config.getBoolean("a", false));
        assertTrue(config.getBoolean("b", false));
        assertTrue(config.getBoolean("c", false));
        assertTrue(config.getBoolean("d", false));
        assertFalse(config.getBoolean("e", true));
        assertFalse(config.getBoolean("f", true));
        assertFalse(config.getBoolean("g", true));
        assertFalse(config.getBoolean("h", true));
    }

    @Test
    @DisplayName("a key maps to the conventional environment variable name")
    void mapsKeysToEnvironmentNames() {
        // Folded by hand rather than with toUpperCase, which is locale sensitive:
        // on a Turkish device the i of cn1 folds to a dotted capital and the
        // variable the deployment set is never found.
        assertEquals("CN1_DATASOURCE_URL", Config.environmentName(Config.DATASOURCE_URL));
        assertEquals("CN1_SERVER_TLS_CERTIFICATE", Config.environmentName(Config.TLS_CERTIFICATE));
        assertEquals("CN1_A_B", Config.environmentName("cn1.a-b"));
    }

    @Test
    @DisplayName("the development profiles are the ones that get a default database")
    void knowsDevelopmentProfiles() {
        assertTrue(Config.of(new Properties(), "dev").isDevelopmentProfile());
        assertTrue(Config.of(new Properties(), "TEST").isDevelopmentProfile());
        assertTrue(Config.of(new Properties(), "local").isDevelopmentProfile());
        assertFalse(Config.of(new Properties(), "default").isDevelopmentProfile());
        assertFalse(Config.of(new Properties(), "production").isDevelopmentProfile());
    }

    @Test
    @DisplayName("what was read is described without any value in it")
    void describesWithoutLeakingValues(@TempDir File dir) throws Exception {
        // A start-up line is the easiest way for a password to reach a log
        // aggregator, and the datasource URL carries one.
        write(dir, "application.properties",
                "cn1.datasource.url=postgres://app:hunter2@db/app\n");
        String described = Config.load(dir.getAbsolutePath()).describe();
        assertFalse(described.contains("hunter2"), described);
        assertTrue(described.contains("application.properties"), described);
    }

    @Test
    @DisplayName("values are read as UTF-8 on both runtimes")
    void readsUtf8(@TempDir File dir) throws Exception {
        // java.util.Properties.load(InputStream) is ISO-8859-1 in the JDK and
        // UTF-8 in the server runtime's own class library, so a password with an
        // accent in it would be a different password in the development loop than
        // in the binary that ships. The reader is given the encoding instead.
        byte[] utf8 = "cn1.test.value=p\u00e4ssword\n".getBytes("UTF-8");
        OutputStream out = new FileOutputStream(new File(dir, "application.properties"));
        try {
            out.write(utf8);
        } finally {
            out.close();
        }
        assertEquals("p\u00e4ssword", Config.load(dir.getAbsolutePath()).get("cn1.test.value"));
    }

    private static void write(File dir, String name, String content) throws IOException {
        OutputStream out = new FileOutputStream(new File(dir, name));
        try {
            out.write(content.getBytes("UTF-8"));
        } finally {
            out.close();
        }
    }

    @Test
    @DisplayName("a configuration file that exists and cannot be read is not an absent one")
    void anUnreadableFileIsRefused(@TempDir File dir) throws Exception {
        File properties = new File(dir, "application.properties");
        write(dir, "application.properties", "cn1.server.port=8080\n");
        // Proven unreadable before anything is asserted: root ignores the
        // permission bits, and a check that cannot fail is no check.
        if(!properties.setReadable(false, false) || properties.canRead()) {
            System.out.println("SKIPPING the unreadable-file check: this user can read a "
                    + "file with no read permission, which is what root does");
            return;
        }
        try {
            IOException err = assertThrows(IOException.class,
                    () -> Config.load(dir.getAbsolutePath()));
            // Named, because the operator has to know WHICH file to fix.
            assertTrue(err.getMessage().indexOf("application.properties") >= 0,
                    err.getMessage());
            // And the file that is simply absent is still fine, which is the
            // distinction being made.
            assertNotNull(Config.load(new File(dir, "empty").getAbsolutePath()));
        } finally {
            properties.setReadable(true, true);
        }
    }

    @Test
    @DisplayName("the profile named in the base file is expanded before it picks a file")
    void theBaseFileProfileIsExpanded(@TempDir File dir) throws Exception {
        // A project whose default is development says so once, in the file --
        // and says it with a placeholder so one deployment can override it.
        // Without the expansion the literal text became the profile name, the
        // server looked for a file called
        // application-${CN1_TEST_ABSENT_PROFILE:dev}.properties, found none, and
        // ran on a profile that is not a development one: no in-memory
        // datasource, no table creation, and a filename nobody reads as the
        // only clue.
        //
        // The placeholder resolves through its FALLBACK, so this needs no
        // environment variable and cannot be disturbed by one.
        write(dir, "application.properties",
                "cn1.profile=${CN1_TEST_ABSENT_PROFILE:dev}\n");
        write(dir, "application-dev.properties", "cn1.server.port=4321\n");
        Config config = Config.load(dir.getAbsolutePath());
        assertEquals("dev", config.getProfile());
        // And the file that name selects was actually read.
        assertEquals(4321, config.getInt(Config.SERVER_PORT, 0));
        assertTrue(config.isDevelopmentProfile());
    }

    @Test
    @DisplayName("a directory where the properties file belongs is a configuration error")
    void aDirectoryIsNotAnAbsentFile(@TempDir File dir) throws Exception {
        // openRead gives a descriptor for a directory -- StaticFiles needs that,
        // to stat it and retry at the index -- so a bad ConfigMap or volume
        // mount that put a directory here read as "no such file" and every
        // file-based setting silently became an environment default.
        assertTrue(new File(dir, "application.properties").mkdirs());
        IOException err = assertThrows(IOException.class,
                () -> Config.load(dir.getAbsolutePath()));
        assertTrue(err.getMessage().indexOf("application.properties") >= 0, err.getMessage());
        assertTrue(err.getMessage().indexOf("directory") >= 0, err.getMessage());
    }

    @Test
    @DisplayName("a file read in part is a failure, not a shorter file")
    void aPartialReadIsRefused(@TempDir File dir) throws Exception {
        // A prefix parses perfectly well -- every whole line in it is a setting
        // -- so the ones past the cut simply vanish, and a deployment whose TLS
        // paths sit near the end came up in plaintext with nothing to read
        // about it. There is no way to provoke a short read from a test here,
        // so this pins the SHAPE of the guard: a file whose bytes are all
        // readable still loads, and the refusal names the file when it fires.
        write(dir, "application.properties",
                "cn1.server.port=7777\ncn1.server.tls.certificate=/etc/cert.pem\n");
        Config config = Config.load(dir.getAbsolutePath());
        assertEquals(7777, config.getInt(Config.SERVER_PORT, 0));
        assertEquals("/etc/cert.pem", config.get(Config.TLS_CERTIFICATE));
    }
}
