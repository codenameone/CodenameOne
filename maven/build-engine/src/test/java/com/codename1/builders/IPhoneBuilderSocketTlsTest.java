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

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// The iOS builder compiles socket TLS (CN1_INCLUDE_SOCKET_TLS) and links CFNetwork
/// only for an application that references an API able to start TLS on a socket. It
/// sees the application's references, not the core's, so every core API built on a
/// socket must be named in [IPhoneBuilder#SOCKET_TLS_PREFIXES]; an API left out
/// builds, and then fails its TLS handshake on the device with "not compiled in".
class IPhoneBuilderSocketTlsTest {

    /// What starts or opens a socket in core source.
    private static final Pattern OPENS_SOCKET = Pattern.compile(
            "\\bSocket\\.(open|connect)\\(|\\.startTls(Tunnelled)?\\(|startSocketTls\\(|"
            + "implements\\s+[^{]*\\b(SocketConnection|StreamConnection|SqlSocket)\\b");

    @Test
    void theSocketApiAndItsUsersEnableTls() {
        assertTrue(IPhoneBuilder.reachesSocketTls("com/codename1/io/Socket"));
        assertTrue(IPhoneBuilder.reachesSocketTls("com/codename1/io/SocketConnection"));
        assertTrue(IPhoneBuilder.reachesSocketTls("com/codename1/db/sql/Postgres"));
        assertTrue(IPhoneBuilder.reachesSocketTls("com/codename1/mail/smtp/SmtpConnection"));
        assertFalse(IPhoneBuilder.reachesSocketTls("com/codename1/ui/Form"));
        assertFalse(IPhoneBuilder.reachesSocketTls("com/codename1/db/Database"));
        assertFalse(IPhoneBuilder.reachesSocketTls("com/codename1/io/ConnectionRequest"));
    }

    /// Every core class that opens a socket, and every class naming one of those, is
    /// covered: one hop is how the SQL, mail, MQTT, POS and terminal facades reach it.
    @Test
    void everyCoreSocketUserIsListed() throws IOException {
        File src = new File("../../CodenameOne/src");
        assertTrue(src.isDirectory(), "core sources at " + src.getAbsolutePath());
        Map<String, String> sources = new LinkedHashMap<String, String>();
        collect(src, src, sources);
        List<String> direct = new ArrayList<String>();
        for (Map.Entry<String, String> e : sources.entrySet()) {
            if (!internal(e.getKey()) && OPENS_SOCKET.matcher(e.getValue()).find()) {
                direct.add(e.getKey());
            }
        }
        List<String> missing = new ArrayList<String>();
        for (Map.Entry<String, String> e : sources.entrySet()) {
            String cls = e.getKey();
            if (internal(cls) || IPhoneBuilder.reachesSocketTls(cls)) {
                continue;
            }
            if (direct.contains(cls)) {
                missing.add(cls);
                continue;
            }
            for (String d : direct) {
                if (names(e.getValue(), packageOf(cls), d)) {
                    missing.add(cls + " (through " + d + ")");
                    break;
                }
            }
        }
        assertEquals(new ArrayList<String>(), missing,
                "core classes that can start TLS on a socket, outside IPhoneBuilder.SOCKET_TLS_PREFIXES");
    }

    /// The port and implementation layer is not something an application references.
    private static boolean internal(String cls) {
        return cls.startsWith("com/codename1/impl/");
    }

    private static String packageOf(String cls) {
        return cls.substring(0, cls.lastIndexOf('/'));
    }

    private static boolean names(String source, String pkg, String cls) {
        String simple = cls.substring(cls.lastIndexOf('/') + 1);
        if (!Pattern.compile("\\b" + Pattern.quote(simple) + "\\b").matcher(source).find()) {
            return false;
        }
        String dotted = cls.replace('/', '.');
        return pkg.equals(packageOf(cls)) || source.contains(dotted)
                || source.contains("import " + packageOf(cls).replace('/', '.') + ".*;");
    }

    private static void collect(File root, File dir, Map<String, String> out) throws IOException {
        File[] files = dir.listFiles();
        if (files == null) {
            return;
        }
        for (File f : files) {
            if (f.isDirectory()) {
                collect(root, f, out);
            } else if (f.getName().endsWith(".java") && !f.getName().equals("package-info.java")) {
                String rel = root.toURI().relativize(f.toURI()).getPath();
                out.put(rel.substring(0, rel.length() - ".java".length()),
                        new String(Files.readAllBytes(f.toPath()), StandardCharsets.ISO_8859_1));
            }
        }
    }
}
