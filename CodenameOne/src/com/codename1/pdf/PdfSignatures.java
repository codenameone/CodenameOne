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

import com.codename1.impl.pdf.PdfCms;
import com.codename1.impl.pdf.PdfFormat;
import com.codename1.impl.pdf.PdfWriter;
import com.codename1.security.Hash;
import java.io.IOException;

/// Writes the signature field of a signed [PdfDocument] and, once the file
/// is complete, fills in its byte range and CMS contents.
///
/// The signature dictionary is written with a fixed-width `/ByteRange`
/// placeholder and a `/Contents` hex string of zeros. Both are patched in
/// place after saving, so no offset in the file moves.
@com.codename1.impl.SharedWithBackend
final class PdfSignatures {
    /// Width of each patched `/ByteRange` number; enough for a 9 GB file.
    private static final int RANGE_WIDTH = 10;
    private static final String RANGE_PLACEHOLDER = "/ByteRange [0 0000000000 0000000000 0000000000]";

    private PdfSignatures() {
    }

    static void writeField(PdfWriter w, PdfSignature sig, PdfPage page, int field) throws IOException {
        int sigDict = w.reserve();
        StringBuilder sb = new StringBuilder("<</Type /Sig /Filter /Adobe.PPKLite /SubFilter /ETSI.CAdES.detached ");
        sb.append(RANGE_PLACEHOLDER).append(" /M ");
        PdfFormat.literal(sb, PdfDocument.pdfDate(sig.getSigningTime()));
        entry(sb, "Name", sig.getName());
        entry(sb, "Reason", sig.getReason());
        entry(sb, "Location", sig.getLocation());
        entry(sb, "ContactInfo", sig.getContactInfo());
        sb.append(" /Contents <");
        for (int i = 0; i < sig.getReservedBytes() * 2; i++) {
            sb.append('0');
        }
        sb.append(">>>");
        w.object(sigDict, sb.toString());

        StringBuilder f = new StringBuilder("<</Type /Annot /Subtype /Widget /FT /Sig /T (Signature1) /F 132 /P ")
                .append(page.objectNumber).append(" 0 R /V ").append(sigDict).append(" 0 R /Rect [");
        if (sig.isVisible()) {
            float[] r = sig.getRect();
            float h = page.getHeight();
            PdfFormat.number(f, r[0]);
            f.append(' ');
            PdfFormat.number(f, h - r[1] - r[3]);
            f.append(' ');
            PdfFormat.number(f, r[0] + r[2]);
            f.append(' ');
            PdfFormat.number(f, h - r[1]);
            int ap = w.reserve();
            f.append("] /AP <</N ").append(ap).append(" 0 R>>>>");
            w.object(field, f.toString());
            writeAppearance(w, sig, ap, r[2], r[3]);
        } else {
            f.append("0 0 0 0]>>");
            w.object(field, f.toString());
        }
    }

    private static void writeAppearance(PdfWriter w, PdfSignature sig, int ap, float width, float height)
            throws IOException {
        String name = sig.getName();
        if (name == null) {
            byte[][] chain = sig.getProvider().getCertificateChain();
            name = chain != null && chain.length > 0 ? PdfCms.subjectCommonName(chain[0]) : null;
        }
        String date = PdfDocument.pdfDate(sig.getSigningTime());
        String[] lines = {
            "Digitally signed by " + (name == null ? "unknown" : name),
            "Date: " + date.substring(2, 6) + "-" + date.substring(6, 8) + "-" + date.substring(8, 10),
            sig.getReason()
        };
        float size = Math.max(5, Math.min(10, height / 4.5f));
        StringBuilder c = new StringBuilder("0.2 0.3 0.6 RG 1 w 0.5 0.5 ");
        PdfFormat.number(c, width - 1);
        c.append(' ');
        PdfFormat.number(c, height - 1);
        c.append(" re S BT 0.1 0.1 0.2 rg /Helv ");
        PdfFormat.number(c, size);
        c.append(" Tf ");
        float y = height - size - 3;
        for (String line : lines) {
            if (line == null) {
                continue;
            }
            c.append("1 0 0 1 4 ");
            PdfFormat.number(c, y);
            c.append(" Tm ");
            PdfFormat.literal(c, latin1(line));
            c.append(" Tj ");
            y -= size * 1.3f;
        }
        c.append("ET");
        StringBuilder dict = new StringBuilder("/Type /XObject /Subtype /Form /BBox [0 0 ");
        PdfFormat.number(dict, width);
        dict.append(' ');
        PdfFormat.number(dict, height);
        dict.append("] /Resources <</Font <</Helv <</Type /Font /Subtype /Type1 /BaseFont /Helvetica "
                + "/Encoding /WinAnsiEncoding>>>>>>");
        w.stream(ap, dict.toString(), PdfFormat.ascii(c.toString()), false);
    }

    /// Patches the byte range and the CMS signature into a saved file.
    static void complete(byte[] file, PdfSignature sig) throws IOException {
        byte[] marker = PdfFormat.ascii(RANGE_PLACEHOLDER);
        int rangeAt = indexOf(file, marker, 0);
        byte[] contentsKey = PdfFormat.ascii("/Contents <");
        int gapStart = indexOf(file, contentsKey, rangeAt) + contentsKey.length - 1;
        int gapEnd = gapStart + 2 + sig.getReservedBytes() * 2;
        if (rangeAt < 0 || gapStart < rangeAt || file[gapEnd - 1] != '>') {
            throw new IllegalStateException("The signature placeholder was not found");
        }
        long[] br = {0, gapStart, gapEnd, file.length - gapEnd};
        StringBuilder range = new StringBuilder("/ByteRange [0");
        for (int i = 1; i < 4; i++) {
            String n = Long.toString(br[i]);
            if (n.length() > RANGE_WIDTH) {
                throw new IllegalStateException("The document is too large to sign");
            }
            range.append(' ').append(n);
            for (int p = n.length(); p < RANGE_WIDTH; p++) {
                range.append(' ');
            }
        }
        range.append(']');
        byte[] patched = PdfFormat.ascii(range.toString());
        System.arraycopy(patched, 0, file, rangeAt, patched.length);

        Hash h = Hash.create(Hash.SHA256);
        h.update(file, 0, gapStart);
        h.update(file, gapEnd, file.length - gapEnd);
        PdfSignatureProvider provider = sig.getProvider();
        byte[][] chain = provider.getCertificateChain();
        if (chain == null || chain.length == 0) {
            throw new IllegalStateException("The signature provider returned no certificate");
        }
        byte[] attrs = PdfCms.signedAttributes(h.digest(), chain[0]);
        String algorithm = PdfCms.signatureAlgorithm(provider.getKeyAlgorithm());
        byte[] cms = PdfCms.signedData(attrs, provider.sign(attrs), algorithm, chain);
        if (cms.length > sig.getReservedBytes()) {
            throw new IllegalStateException("The signature needs " + cms.length + " bytes but only "
                    + sig.getReservedBytes() + " were reserved; raise PdfSignature.setReservedBytes");
        }
        int p = gapStart + 1;
        for (byte b : cms) {
            file[p++] = (byte) HEX.charAt((b >> 4) & 0xf);
            file[p++] = (byte) HEX.charAt(b & 0xf);
        }
    }

    private static final String HEX = "0123456789ABCDEF";

    private static void entry(StringBuilder sb, String key, String value) {
        if (value != null) {
            sb.append(" /").append(key).append(' ');
            PdfFormat.textString(sb, value);
        }
    }

    /// Characters outside Latin-1 become `?`: the appearance uses a
    /// standard font, which has no other glyphs.
    private static String latin1(String s) {
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            sb.append(ch < 256 ? ch : '?');
        }
        return sb.toString();
    }

    private static int indexOf(byte[] data, byte[] key, int from) {
        if (from < 0) {
            return -1;
        }
        for (int i = from; i <= data.length - key.length; i++) {
            if (matchesAt(data, key, i)) {
                return i;
            }
        }
        return -1;
    }

    private static boolean matchesAt(byte[] data, byte[] key, int at) {
        for (int j = 0; j < key.length; j++) {
            if (data[at + j] != key[j]) {
                return false;
            }
        }
        return true;
    }
}
