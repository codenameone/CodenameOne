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
package com.codenameone.office.script;

import com.codename1.testing.junit.CodenameOneTest;
import com.codenameone.office.ai.AiSettings;
import com.codenameone.office.api.PolicyDto;
import com.codenameone.office.server.OrgPolicy;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

@CodenameOneTest
public class OrgPolicyEnforcementTest {
    private static PolicyDto policy(String macros, String ai, String endpoint) {
        return new PolicyDto("Acme", "", "", "#123ABC", "", "", "open", "", true, macros, ai,
                endpoint, true, 0, false, "", "");
    }

    @Test
    void signedOnlyRunsMacrosSignedByTheOrganization() {
        String[] org = MacroSigning.generateKeyPair();
        String[] other = MacroSigning.generateKeyPair();
        OrgPolicy.set(new PolicyDto("Acme", "", "", "", "", "", "open", "", true, "signed", "local",
                "", false, 0, false, "", other[0] + "\n" + org[0]));
        OfficeScripting host = new OfficeScripting(new ArrayList<>());
        String src = "print('ran')";
        String unsigned = host.run("m.js", src, null);
        assertTrue(unsigned.indexOf("not signed") >= 0, unsigned);
        String sig = MacroSigning.sign(org[1], "m.js", src);
        assertEquals("ran\n", host.run("m.js", src, sig));
        String tampered = host.run("m.js", src + "\nprint('evil')", sig);
        assertTrue(tampered.indexOf("not valid") >= 0, tampered);
        assertTrue(host.run("n.js", src, sig).indexOf("not valid") >= 0, "a signature is bound to the name");
        String stranger = MacroSigning.generateKeyPair()[1];
        assertTrue(host.run("m.js", src, MacroSigning.sign(stranger, "m.js", src)).indexOf("not valid") >= 0);
        assertNull(MacroSigning.sign("not a key", "m.js", src));

        com.codenameone.office.model.OfficeFile file = new com.codenameone.office.model.OfficeFile(com.codenameone.office.model.PartKind.DOCUMENT, "t");
        file.putMacro("m.js", src);
        file.putMacroSignature("m.js", sig);
        try {
            com.codenameone.office.model.OfficeFile back = com.codenameone.office.model.OfficeFile.read(file.toBytes());
            assertEquals(sig, back.getMacroSignature("m.js"));
        } catch (java.io.IOException e) {
            throw new AssertionError(e);
        }
    }

    @AfterEach
    void unmanaged() {
        OrgPolicy.set(null);
    }

    @Test
    void anUnmanagedAppIsUnrestricted() {
        OrgPolicy.set(null);
        assertNull(OrgPolicy.macroRefusal(false));
        assertNull(OrgPolicy.aiRefusal("endpoint", "https://any.test"));
        assertEquals(-1, OrgPolicy.primaryColor());
    }

    @Test
    void disabledMacrosDoNotRun() {
        OrgPolicy.set(policy("disabled", "local", ""));
        String out = new OfficeScripting(new ArrayList<>()).run("m.js", "print('ran')");
        assertTrue(out.indexOf("turned macros off") >= 0, out);
        assertTrue(out.indexOf("ran") < 0, out);
        OrgPolicy.set(policy("signed", "local", ""));
        assertTrue(OrgPolicy.macroRefusal(false).indexOf("signed") >= 0);
        assertNull(OrgPolicy.macroRefusal(true));
    }

    @Test
    void aiFollowsThePolicy() {
        OrgPolicy.set(policy("allowed", "none", ""));
        assertTrue(OrgPolicy.aiRefusal("system", null).indexOf("off") >= 0);
        AiSettings.useSystem();
        assertNull(AiSettings.client());
        OrgPolicy.set(policy("allowed", "local", ""));
        assertNull(OrgPolicy.aiRefusal("downloaded", null));
        assertTrue(OrgPolicy.aiRefusal("endpoint", "https://cloud.test/v1") != null);
        OrgPolicy.set(policy("allowed", "org", "https://ai.acme.test/"));
        assertNull(OrgPolicy.aiRefusal("endpoint", "https://ai.acme.test/v1"));
        assertTrue(OrgPolicy.aiRefusal("endpoint", "https://cloud.test/v1") != null);
        assertTrue(OrgPolicy.aiRefusal("system", null) != null);
        assertEquals(0x123abc, OrgPolicy.primaryColor());
        assertTrue(OrgPolicy.endToEndByDefault());
    }
}
