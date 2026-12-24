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
package com.codenameone.office.workflow;

import com.codenameone.office.e2ee.DeviceIdentity;
import com.codenameone.office.model.OfficeFile;
import com.codenameone.office.model.PartKind;
import com.codename1.testing.junit.CodenameOneTest;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

// keys come from the platform's secure random, so Codename One has to be running;
// without the extension this passed only after a class that started it
@CodenameOneTest
class SignedApprovalTest {
    @Test
    void signatureVerifiesAndDetectsModificationAfterApproval() throws Exception {
        byte[] doc = "<doc>total 1250</doc>".getBytes("UTF-8");
        DeviceIdentity mgr = DeviceIdentity.generate("mgr@office.test");
        SignedApproval a = SignedApproval.sign(mgr, doc, "approve", 0, "2026-12-04T10:00:00Z");
        SignedApproval read = SignedApproval.parse(a.serialize());
        assertEquals(SignedApproval.VERIFIED, read.verify(doc, null));
        assertEquals(SignedApproval.VERIFIED, read.verify(doc, mgr.getSigner().publicKey()));
        assertEquals(SignedApproval.MODIFIED, read.verify("<doc>total 9250</doc>".getBytes("UTF-8"), null));
        DeviceIdentity other = DeviceIdentity.generate("mgr@office.test");
        assertEquals(SignedApproval.INVALID, read.verify(doc, other.getSigner().publicKey()));

        // a forged approver name breaks the signature
        String forged = a.serialize().replace("mgr@office.test", "ceo@office.test");
        assertEquals(SignedApproval.INVALID, SignedApproval.parse(forged).verify(doc, null));
        assertNull(SignedApproval.parse("nonsense"));
    }

    @Test
    void recordsTravelInsideTheFileAndOoxmlPart() throws Exception {
        byte[] doc = "content".getBytes("UTF-8");
        String r1 = SignedApproval.sign(DeviceIdentity.generate("x@o.test"), doc, "approve", 0, "t1").serialize();
        String r2 = SignedApproval.sign(DeviceIdentity.generate("y@o.test"), doc, "approve", 1, "t2").serialize();
        OfficeFile f = new OfficeFile(PartKind.values()[0], "Expenses");
        f.addApproval(r1);
        f.addApproval(r2);
        OfficeFile back = OfficeFile.read(new ByteArrayInputStream(f.toBytes()));
        assertEquals(Arrays.asList(r1, r2), back.getApprovals());
        assertEquals("Approved by x@o.test, y@o.test - verified", SignedApproval.banner(back.getApprovals(), doc));
        assertTrue(SignedApproval.banner(back.getApprovals(), "edited".getBytes("UTF-8"))
                .endsWith("modified after approval"));

        List<String> parsed = ApprovalPart.fromXml(ApprovalPart.toXml(Arrays.asList(r1, r2)));
        assertEquals(Arrays.asList(r1, r2), parsed);
        assertNull(SignedApproval.banner(Collections.<String>emptyList(), doc));
    }

    @Test
    void byteHashRecordsStillVerify() throws Exception {
        DeviceIdentity id = DeviceIdentity.generate("old@o.test");
        byte[] doc = "<doc>total 1250</doc>".getBytes("UTF-8");
        String h = SignedApproval.hash(doc);
        com.codenameone.office.e2ee.Signer s = id.getSigner();
        byte[] sig = s.sign(("cn1office-approval\n" + h + "\nold@o.test\napprove\n0\nt").getBytes("UTF-8"));
        String line = "a1\t" + h + "\told@o.test\tapprove\t0\tt\t" + s.algorithm() + '\t'
                + com.codename1.util.Base64.encodeNoNewline(s.publicKey()) + '\t'
                + com.codename1.util.Base64.encodeNoNewline(sig);
        assertEquals(SignedApproval.VERIFIED, SignedApproval.parse(line).verify(doc, null));
        assertEquals(SignedApproval.MODIFIED, SignedApproval.parse(line).verify("x".getBytes("UTF-8"), null));
        // a new record is over the content digest, not the bytes
        SignedApproval a = SignedApproval.sign(id, doc, "approve", 0, "t");
        assertEquals(ContentDigest.of(doc), a.getDocumentHash());
        assertTrue(a.serialize().startsWith("a2\t"));
    }
}
