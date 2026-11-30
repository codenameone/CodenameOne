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
package com.codename1.pdf;

import com.codename1.junit.UITestBase;
import com.codename1.security.PrivateKey;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.math.BigInteger;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/// Signs generated documents and reads the signatures back, through the
/// device API ([PdfSigner]) and, when `openssl` is installed, through an
/// independent CMS verifier.
class PdfSignatureTest extends UITestBase {

    @Test
    void rsaSignatureRoundTrips() throws Exception {
        KeyPair kp = jdkKeys("RSA", 2048);
        byte[] cert = selfSignedCertificate(kp, "SHA256withRSA", "Lingo Test Academy");
        byte[] pdf = signedCertificate(PrivateKey.fromPkcs8("RSA", kp.getPrivate().getEncoded()), cert, true);

        List<PdfSignatureInfo> sigs = PdfSignatureInfo.find(pdf);
        assertEquals(1, sigs.size());
        PdfSignatureInfo info = sigs.get(0);
        assertTrue(info.isDigestValid());
        assertTrue(info.isCertificateBound());
        assertTrue(info.coversWholeDocument());
        assertEquals("SHA256withRSA", info.getSignatureAlgorithm());
        assertEquals("Lingo Test Academy", info.getSignerName());
        assertArrayEquals(cert, info.getSignerCertificate());
        assertTrue(PdfSigner.verify(info));
        // Still a readable PDF with its text intact.
        assertTrue(PdfReader.open(pdf).extractText(0).contains("Certificate of Completion"));
        opensslVerify(pdf, info, cert);
        pdfsigVerify(pdf);
    }

    @Test
    void ecSignatureRoundTrips() throws Exception {
        KeyPair kp = jdkKeys("EC", 256);
        byte[] cert = selfSignedCertificate(kp, "SHA256withECDSA", "EC Signer");
        byte[] pdf = signedCertificate(PrivateKey.fromPkcs8("EC", kp.getPrivate().getEncoded()), cert, false);
        PdfSignatureInfo info = PdfSignatureInfo.find(pdf).get(0);
        assertEquals("SHA256withECDSA", info.getSignatureAlgorithm());
        assertTrue(PdfSigner.verify(info));
    }

    @Test
    void tamperingIsDetected() throws Exception {
        KeyPair kp = jdkKeys("RSA", 2048);
        byte[] cert = selfSignedCertificate(kp, "SHA256withRSA", "Tamper");
        byte[] pdf = signedCertificate(PrivateKey.fromPkcs8("RSA", kp.getPrivate().getEncoded()), cert, true);
        int at = indexOf(pdf, "/Producer (Codename One)");
        assertTrue(at > 0);
        pdf[at + 11] = 'X';
        PdfSignatureInfo info = PdfSignatureInfo.find(pdf).get(0);
        assertFalse(info.isDigestValid());
        assertFalse(PdfSigner.verify(info));
    }

    @Test
    void appendedBytesAreReported() throws Exception {
        KeyPair kp = jdkKeys("EC", 256);
        byte[] cert = selfSignedCertificate(kp, "SHA256withECDSA", "Append");
        byte[] pdf = signedCertificate(PrivateKey.fromPkcs8("EC", kp.getPrivate().getEncoded()), cert, false);
        byte[] longer = new byte[pdf.length + 8];
        System.arraycopy(pdf, 0, longer, 0, pdf.length);
        PdfSignatureInfo info = PdfSignatureInfo.find(longer).get(0);
        assertTrue(info.isDigestValid());
        assertFalse(info.coversWholeDocument());
    }

    @Test
    void unsignedDocumentHasNoSignatures() throws Exception {
        PdfDocument doc = new PdfDocument();
        doc.addPage(PdfPageSize.A4);
        assertTrue(PdfSignatureInfo.find(doc.toByteArray()).isEmpty());
    }

    @Test
    void tooSmallReservationFails() throws Exception {
        KeyPair kp = jdkKeys("RSA", 2048);
        byte[] cert = selfSignedCertificate(kp, "SHA256withRSA", "Small");
        PdfDocument doc = new PdfDocument();
        doc.addPage(PdfPageSize.A4);
        doc.sign(new PdfSignature(PdfSigner.provider(PrivateKey.fromPkcs8("RSA", kp.getPrivate().getEncoded()),
                cert)).setReservedBytes(1024));
        assertThrows(IllegalStateException.class, doc::toByteArray);
    }

    private static byte[] signedCertificate(PrivateKey key, byte[] cert, boolean visible) throws Exception {
        PdfDocument doc = new PdfDocument().setTitle("Certificate");
        PdfPage page = doc.addPage(PdfPageSize.A4);
        PdfCanvas c = page.getCanvas();
        c.setFont(PdfFont.HELVETICA_BOLD, 28);
        c.drawText("Certificate of Completion", 72, 120);
        PdfSignature sig = new PdfSignature(PdfSigner.provider(key, cert))
                .setReason("Completed Spanish A1")
                .setLocation("Lingo");
        if (visible) {
            sig.setVisible(page, 360, 720, 180, 50);
        }
        doc.sign(sig);
        return doc.toByteArray();
    }

    private static KeyPair jdkKeys(String alg, int bits) throws Exception {
        KeyPairGenerator g = KeyPairGenerator.getInstance(alg);
        g.initialize(bits);
        return g.generateKeyPair();
    }

    /// A minimal v3 self-signed certificate, encoded by hand so the test
    /// needs no JDK-internal X.509 classes.
    static byte[] selfSignedCertificate(KeyPair kp, String alg, String cn) throws Exception {
        byte[] algId = "SHA256withRSA".equals(alg)
                ? seq(cat(oid("1.2.840.113549.1.1.11"), new byte[] {5, 0}))
                : seq(oid("1.2.840.10045.4.3.2"));
        byte[] name = seq(tlv(0x31, seq(cat(oid("2.5.4.3"), tlv(0x0C, cn.getBytes("UTF-8"))))));
        byte[] validity = seq(cat(tlv(0x17, "260101000000Z".getBytes("US-ASCII")),
                tlv(0x17, "360101000000Z".getBytes("US-ASCII"))));
        byte[] tbs = seq(cat(
                tlv(0xA0, tlv(0x02, new byte[] {2})),
                tlv(0x02, BigInteger.valueOf(System.nanoTime() & 0x7fffffffL).toByteArray()),
                algId, name, validity, name,
                kp.getPublic().getEncoded()));
        java.security.Signature s = java.security.Signature.getInstance(alg);
        s.initSign(kp.getPrivate());
        s.update(tbs);
        byte[] sig = s.sign();
        return seq(cat(tbs, algId, tlv(0x03, cat(new byte[] {0}, sig))));
    }

    /// Hands the embedded CMS to `openssl cms -verify` over the signed byte
    /// ranges, when openssl is on the path.
    private static void opensslVerify(byte[] pdf, PdfSignatureInfo info, byte[] cert) throws Exception {
        if (!onPath("openssl")) {
            return;
        }
        long[] br = info.getByteRange();
        ByteArrayOutputStream content = new ByteArrayOutputStream();
        content.write(pdf, 0, (int) br[1]);
        content.write(pdf, (int) br[2], (int) br[3]);
        String hex = new String(pdf, (int) br[1] + 1, (int) (br[2] - br[1] - 2), "US-ASCII");
        File dir = java.nio.file.Files.createTempDirectory("pdfsig").toFile();
        File data = write(new File(dir, "data.bin"), content.toByteArray());
        File cms = write(new File(dir, "sig.der"), trimHex(hex));
        File ca = write(new File(dir, "ca.der"), cert);
        Process conv = new ProcessBuilder("openssl", "x509", "-inform", "DER", "-in", ca.getPath(),
                "-out", new File(dir, "ca.pem").getPath()).redirectErrorStream(true).start();
        assertEquals(0, conv.waitFor());
        Process p = new ProcessBuilder("openssl", "cms", "-verify", "-binary", "-inform", "DER",
                "-in", cms.getPath(), "-content", data.getPath(), "-CAfile",
                new File(dir, "ca.pem").getPath(), "-purpose", "any", "-out", "/dev/null")
                .redirectErrorStream(true).start();
        ByteArrayOutputStream log = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int n;
        while ((n = p.getInputStream().read(buf)) > 0) {
            log.write(buf, 0, n);
        }
        String out = new String(log.toByteArray(), "UTF-8");
        assertEquals(0, p.waitFor(), out);
    }

    /// Poppler's `pdfsig`, when installed, reads the file the way a viewer
    /// does: the signature field, the byte range and the CMS together.
    private static void pdfsigVerify(byte[] pdf) throws Exception {
        if (!onPath("pdfsig")) {
            return;
        }
        File f = write(File.createTempFile("signed", ".pdf"), pdf);
        Process p = new ProcessBuilder("pdfsig", f.getPath()).redirectErrorStream(true).start();
        ByteArrayOutputStream log = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int n;
        while ((n = p.getInputStream().read(buf)) > 0) {
            log.write(buf, 0, n);
        }
        p.waitFor();
        String out = new String(log.toByteArray(), "UTF-8");
        assertTrue(out.contains("Signature Validation: Signature is Valid."), out);
        assertTrue(out.contains("Total document signed"), out);
    }

    private static byte[] trimHex(String hex) {
        byte[] all = new byte[hex.length() / 2];
        for (int i = 0; i < all.length; i++) {
            all[i] = (byte) Integer.parseInt(hex.substring(i * 2, i * 2 + 2), 16);
        }
        // One DER element; the zero padding after it is not part of the CMS.
        int len = all[1] & 0xff;
        int header = 2;
        if (len >= 0x80) {
            int n = len & 0x7f;
            len = 0;
            for (int i = 0; i < n; i++) {
                len = (len << 8) | (all[2 + i] & 0xff);
            }
            header += n;
        }
        byte[] out = new byte[header + len];
        System.arraycopy(all, 0, out, 0, out.length);
        return out;
    }

    private static boolean onPath(String tool) {
        try {
            return new ProcessBuilder(tool, "pdfsig".equals(tool) ? "-v" : "version").redirectErrorStream(true).start().waitFor() == 0;
        } catch (Exception e) {
            return false;
        }
    }

    private static File write(File f, byte[] b) throws Exception {
        FileOutputStream o = new FileOutputStream(f);
        try {
            o.write(b);
        } finally {
            o.close();
        }
        return f;
    }

    private static int indexOf(byte[] data, String s) throws Exception {
        byte[] key = s.getBytes("US-ASCII");
        outer:
        for (int i = 0; i <= data.length - key.length; i++) {
            for (int j = 0; j < key.length; j++) {
                if (data[i + j] != key[j]) {
                    continue outer;
                }
            }
            return i;
        }
        return -1;
    }

    private static byte[] oid(String dotted) {
        String[] parts = dotted.split("\\.");
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        bo.write(Integer.parseInt(parts[0]) * 40 + Integer.parseInt(parts[1]));
        for (int i = 2; i < parts.length; i++) {
            long v = Long.parseLong(parts[i]);
            int groups = 1;
            for (long t = v >>> 7; t != 0; t >>>= 7) {
                groups++;
            }
            for (int g = groups - 1; g >= 0; g--) {
                int b = (int) ((v >>> (7 * g)) & 0x7f);
                bo.write(g == 0 ? b : b | 0x80);
            }
        }
        return tlv(0x06, bo.toByteArray());
    }

    private static byte[] seq(byte[] c) {
        return tlv(0x30, c);
    }

    private static byte[] tlv(int tag, byte[] c) {
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        bo.write(tag);
        if (c.length < 0x80) {
            bo.write(c.length);
        } else if (c.length < 0x100) {
            bo.write(0x81);
            bo.write(c.length);
        } else {
            bo.write(0x82);
            bo.write(c.length >> 8);
            bo.write(c.length);
        }
        bo.write(c, 0, c.length);
        return bo.toByteArray();
    }

    private static byte[] cat(byte[]... parts) {
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        for (byte[] p : parts) {
            bo.write(p, 0, p.length);
        }
        return bo.toByteArray();
    }
}
