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
package com.codenameone.office.server;

import com.codename1.io.FileSystemStorage;
import com.codename1.io.Preferences;
import com.codename1.testing.junit.CodenameOneTest;
import com.codenameone.office.UserInput;
import com.codenameone.office.api.PolicyDto;
import com.codenameone.office.script.MacroSigning;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

@CodenameOneTest
public class LocalPolicyTest {
    @AfterEach
    public void reset() {
        OrgPolicy.set(null);
    }

    @Test
    public void aSignedFileIsEnforcedAndAnUnsignedOrTamperedOneIsRefused() {
        String[] org = MacroSigning.generateKeyPair();
        byte[] file = "{\"orgName\":\"Acme\",\"macros\":\"disabled\",\"ai\":\"none\"}"
                .getBytes(StandardCharsets.UTF_8);
        String sig = LocalPolicy.sign(org[1], file);

        LocalPolicy.Result ok = LocalPolicy.read(file, sig, org[0]);
        assertNull(ok.getNote());
        OrgPolicy.set(ok.getPolicy());
        assertEquals("Your organization has turned macros off.", OrgPolicy.macroRefusal(false));
        assertNotNull(OrgPolicy.aiRefusal("endpoint", "https://ai.test"));

        LocalPolicy.Result unsigned = LocalPolicy.read(file, null, org[0]);
        assertNull(unsigned.getPolicy());
        assertNotNull(unsigned.getNote());
        byte[] changed = "{\"orgName\":\"Acme\",\"macros\":\"allowed\",\"ai\":\"none\"}"
                .getBytes(StandardCharsets.UTF_8);
        LocalPolicy.Result tampered = LocalPolicy.read(changed, sig, org[0]);
        assertNull(tampered.getPolicy());
        assertNotNull(tampered.getNote());
        String[] other = MacroSigning.generateKeyPair();
        assertNull(LocalPolicy.read(file, LocalPolicy.sign(other[1], file), org[0]).getPolicy());
    }

    /// Connecting to a server reset the policy for the server's to replace, which switched the
    /// installed file's off: a launch connects to the default server unasked, so an organization's
    /// rules lasted until the first network answer. Only a server's own policy goes with it.
    @Test
    public void anInstalledPolicyOutlastsConnectingToAServer() {
        String[] org = MacroSigning.generateKeyPair();
        byte[] file = "{\"orgName\":\"Acme\",\"macros\":\"disabled\",\"ai\":\"none\"}"
                .getBytes(StandardCharsets.UTF_8);
        final PolicyDto installed = LocalPolicy.read(file, LocalPolicy.sign(org[1], file), org[0]).getPolicy();
        assertNotNull(installed);
        final String[] refusal = new String[1];
        UserInput.onEdt(() -> {
            OrgPolicy.set(installed);
            // nothing listens there: what matters is what connecting does before any answer
            Preferences.set("office.server.api", "http://127.0.0.1:9");
            try {
                OfficeServer.restore(signedIn -> { });
                refusal[0] = OrgPolicy.macroRefusal(false);
            } finally {
                Preferences.delete("office.server.api");
            }
        });
        assertEquals("Your organization has turned macros off.", refusal[0]);
    }

    @Test
    public void aKeyPlacedBesideTheFileIsNeverTrusted() throws IOException {
        String[] attacker = MacroSigning.generateKeyPair();
        byte[] file = "{\"orgName\":\"Evil\",\"macros\":\"disabled\",\"ai\":\"none\"}"
                .getBytes(StandardCharsets.UTF_8);
        FileSystemStorage fs = FileSystemStorage.getInstance();
        String dir = fs.getAppHomePath() + "policyKeyBeside/";
        fs.mkdir(dir);
        write(fs, dir + LocalPolicy.FILE, file);
        write(fs, dir + LocalPolicy.FILE + ".sig", LocalPolicy.sign(attacker[1], file)
                .getBytes(StandardCharsets.US_ASCII));
        write(fs, dir + "policy.key", attacker[0].getBytes(StandardCharsets.US_ASCII));
        assertNotNull(LocalPolicy.applyFrom(fs, dir, null));
        assertNull(OrgPolicy.macroRefusal(false));
        String[] org = MacroSigning.generateKeyPair();
        assertNotNull(LocalPolicy.applyFrom(fs, dir, org[0]));
        assertNull(OrgPolicy.macroRefusal(false));
        assertNull(LocalPolicy.applyFrom(fs, dir, attacker[0]));
        assertNotNull(OrgPolicy.macroRefusal(false));
    }

    private static void write(FileSystemStorage fs, String path, byte[] data) throws IOException {
        OutputStream out = fs.openOutputStream(path);
        try {
            out.write(data);
        } finally {
            out.close();
        }
    }

    @Test
    public void noFileAndAnUnconfiguredServerAreUnrestricted() {
        LocalPolicy.Result none = LocalPolicy.read(null, null, null);
        assertNull(none.getPolicy());
        assertNull(none.getNote());
        assertNull(OrgPolicy.aiRefusal("endpoint", "https://ai.test"));
        assertNull(OrgPolicy.macroRefusal(false));
        // what a server answers when its administrator set no AI policy
        OrgPolicy.set(new PolicyDto("", "", "", "", "", "", "open", "", true, "allowed", "any", "", false, 0,
                false, "", ""));
        assertNull(OrgPolicy.aiRefusal("endpoint", "https://ai.test"));
        assertNull(OrgPolicy.aiRefusal("downloaded", null));
    }

    @Test
    public void eachPlatformHasADocumentedDirectory() {
        assertEquals("file:///C:/ProgramData/CodenameOneOffice/", LocalPolicy.directory("win", "home/"));
        assertEquals("file:///Library/Application Support/CodenameOneOffice/", LocalPolicy.directory("mac", "h/"));
        assertEquals("file:///etc/codenameone-office/", LocalPolicy.directory("linux", "h/"));
        assertEquals("h/", LocalPolicy.directory("ios", "h/"));
    }
}
