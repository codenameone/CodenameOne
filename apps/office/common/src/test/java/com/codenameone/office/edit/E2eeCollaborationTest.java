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
package com.codenameone.office.edit;

import com.codename1.testing.junit.CodenameOneTest;
import com.codename1.wordprocessing.DocumentModel;
import com.codename1.wordprocessing.Paragraph;
import com.codename1.wordprocessing.TextPosition;
import com.codenameone.office.e2ee.DeviceIdentity;
import com.codenameone.office.e2ee.DocumentCrypto;
import com.codenameone.office.e2ee.Ed25519Signer;
import com.codenameone.office.e2ee.HybridSigner;
import com.codenameone.office.e2ee.MemberKeys;
import com.codenameone.office.model.OfficeFile;
import com.codenameone.office.model.PartKind;
import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// End-to-end encrypted collaboration: two editors converge through a relay that
/// only ever holds ciphertext, and forged, tampered, replayed and revoked traffic
/// is refused.
@CodenameOneTest
public class E2eeCollaborationTest {
    private static final String DOC = "doc42";
    private static final String MARKER = "ZebraPlaintextMarker";

    private static DocumentCrypto[] members(DeviceIdentity... ids) {
        DocumentCrypto[] c = new DocumentCrypto[ids.length];
        for (int i = 0; i < ids.length; i++) {
            c[i] = new DocumentCrypto(DOC, ids[i]);
            for (DeviceIdentity other : ids) {
                c[i].addMember(other.publicKeys());
                // the first is the owner, and these are the people it shares with
                c[i].addReader(other.getMember(), null);
            }
        }
        for (String wrap : c[0].createFirstEpoch()) {
            for (int i = 1; i < c.length; i++) {
                if (wrap.indexOf("\t" + ids[i].getMember() + "\t") > 0) {
                    assertTrue(c[i].acceptWrap(wrap));
                }
            }
        }
        return c;
    }

    @Test
    public void twoEditorsConvergeThroughACiphertextOnlyRelay() throws Exception {
        DocumentCrypto[] c = members(DeviceIdentity.generate("alice"), DeviceIdentity.generate("bob"));
        OfficeFile f = new OfficeFile(PartKind.DOCUMENT, "Shared");
        CollaborationTest.Replica a = new CollaborationTest.Replica(f, "a");
        a.file.setPartData("root", a.editor.save());
        a.session.prepareSave();
        CollaborationTest.Replica b = new CollaborationTest.Replica(OfficeFile.read(a.file.toBytes()), "b");
        DocumentModel am = ((PartEditors.DocEditor) a.editor).getModel();
        DocumentModel bm = ((PartEditors.DocEditor) b.editor).getModel();
        Paragraph p = (Paragraph) am.getDocument().blocks.get(0);
        am.insertText(new TextPosition(p.id, 0), MARKER, null);
        Paragraph q = (Paragraph) bm.getDocument().blocks.get(0);
        bm.insertText(new TextPosition(q.id, 0), "Bob ", null);

        // what the server stores is exactly what it relays: sealed lines
        String stored = c[0].sealOps(a.outbox) + "\n" + c[1].sealOps(b.outbox);
        assertFalse(stored.indexOf(MARKER) >= 0);
        assertFalse(stored.indexOf("Bob ") >= 0);
        b.session.receive(c[1].openOps(stored));
        a.session.receive(c[0].openOps(stored));
        String at = am.getDocument().plainText();
        assertEquals(at, bm.getDocument().plainText());
        assertTrue(at.indexOf(MARKER) >= 0, at);
        assertTrue(at.indexOf("Bob ") >= 0, at);
    }

    @Test
    public void tamperedForgedReplayedAndMisdirectedMessagesAreRefused() {
        DeviceIdentity alice = DeviceIdentity.generate("alice");
        DeviceIdentity bob = DeviceIdentity.generate("bob");
        DocumentCrypto[] c = members(alice, bob);
        String line = c[0].seal(DocumentCrypto.PRESENCE, "r1", "{\"caret\":3}".getBytes());
        // tampered: one ciphertext character changed
        int ct = line.lastIndexOf('\t') - 3;
        char ch = line.charAt(ct);
        String tampered = line.substring(0, ct) + (ch == 'A' ? 'B' : 'A') + line.substring(ct + 1);
        assertNull(c[1].open(tampered, DocumentCrypto.PRESENCE));
        // another kind: an operation envelope cannot pass as presence
        assertNull(c[1].open(line, DocumentCrypto.OPS));
        assertNotNull(c[1].open(line, DocumentCrypto.PRESENCE));
        // replayed
        assertNull(c[1].open(line, DocumentCrypto.PRESENCE));
        // forged: someone holding the epoch key but not alice's device key
        DocumentCrypto mallory = new DocumentCrypto(DOC, DeviceIdentity.generate("alice"));
        mallory.createFirstEpoch();
        assertNull(c[1].open(mallory.seal(DocumentCrypto.PRESENCE, "r2", "{}".getBytes()),
                DocumentCrypto.PRESENCE));
        // a wrap the server made up for bob, signed by no member
        DocumentCrypto server = new DocumentCrypto(DOC, DeviceIdentity.generate("server"));
        server.createFirstEpoch();
        String fake = server.share(bob.publicKeys());
        assertFalse(c[1].acceptWrap(fake));
    }

    @Test
    public void revokedMemberCannotReadTheNewEpoch() {
        DeviceIdentity carol = DeviceIdentity.generate("carol");
        DocumentCrypto[] c = members(DeviceIdentity.generate("alice"), DeviceIdentity.generate("bob"), carol);
        String before = c[0].seal(DocumentCrypto.BLOB, "r1", "old".getBytes());
        assertNotNull(c[2].open(before, DocumentCrypto.BLOB));
        List<String> wraps = c[0].rotate(Collections.singletonList("carol"));
        assertEquals(2, wraps.size());
        for (String w : wraps) {
            assertFalse(c[2].acceptWrap(w));
            if (w.indexOf("\tbob\t") > 0) {
                assertTrue(c[1].acceptWrap(w));
            }
        }
        assertEquals(2, c[1].getEpoch());
        String after = c[0].seal(DocumentCrypto.BLOB, "r1", (MARKER).getBytes());
        assertNull(c[2].open(after, DocumentCrypto.BLOB));
        assertEquals(MARKER, new String(c[1].open(after, DocumentCrypto.BLOB)));
    }

    @Test
    public void identityAndPublicKeysRoundTrip() {
        DeviceIdentity id = DeviceIdentity.generate("dana");
        DeviceIdentity back = DeviceIdentity.parse(id.serialize());
        assertNotNull(back);
        assertEquals(id.serialize(), back.serialize());
        MemberKeys pub = MemberKeys.parse(id.publicKeys().serialize());
        assertNotNull(pub);
        assertEquals(id.publicKeys().fingerprint(), pub.fingerprint());
        assertNull(DeviceIdentity.parse("1\tx\tnot base64!\ta\tb"));
    }

    @Test
    public void identitySignsWithHybridKeys() {
        DeviceIdentity id = DeviceIdentity.generate("erin");
        assertEquals(HybridSigner.ALGORITHM, id.getSigner().algorithm());
        assertEquals(com.codename1.security.HybridSignature.PUBLIC_KEY_BYTES, id.getSigner().publicKey().length);
        byte[] msg = "m".getBytes();
        byte[] sig = id.getSigner().sign(msg);
        assertTrue(HybridSigner.verify(HybridSigner.ALGORITHM, id.getSigner().publicKey(), msg, sig));
        assertFalse(HybridSigner.verify(Ed25519Signer.ALGORITHM, id.getSigner().publicKey(), msg, sig));
    }

    @Test
    public void ed25519IdentityMigratesKeepingKemKeys() {
        DeviceIdentity fresh = DeviceIdentity.generate("finn");
        String[] f = fresh.serialize().split("\t");
        String v1 = "1\tfinn\t" + com.codename1.util.Base64.encodeNoNewline(new byte[32]) + "\t" + f[4] + "\t" + f[5];
        DeviceIdentity m = DeviceIdentity.parse(v1);
        assertNotNull(m);
        assertTrue(m.isMigrated());
        assertEquals(HybridSigner.ALGORITHM, m.getSigner().algorithm());
        DeviceIdentity again = DeviceIdentity.parse(m.serialize());
        assertFalse(again.isMigrated());
        assertEquals(m.serialize(), again.serialize());
        // a wrap addressed to the pre-migration KEM key still opens
        DeviceIdentity alice = DeviceIdentity.generate("alice");
        DocumentCrypto owner = new DocumentCrypto(DOC, alice);
        owner.addMember(fresh.publicKeys());
        owner.addReader(fresh.getMember(), null);
        DocumentCrypto mc = new DocumentCrypto(DOC, m);
        mc.addMember(alice.publicKeys());
        boolean accepted = false;
        for (String wrap : owner.createFirstEpoch()) {
            if (wrap.indexOf("\tfinn\t") > 0) {
                accepted = mc.acceptWrap(wrap);
            }
        }
        assertTrue(accepted);
    }
}
