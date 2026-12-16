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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

/**
 * Detection of static libraries current Xcode linkers refuse. Synthetic bytes rather than a
 * committed binary: the shape that matters is a 64-bit Mach-O member at an offset that is
 * not a multiple of 8, which is what the old ZBar library has.
 */
public class StaticLibraryAlignmentTest {

    /** A BSD archive with one long-named 64-bit object member. */
    private static byte[] archive(String memberName) throws Exception {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        o.write("!<arch>\n".getBytes(StandardCharsets.US_ASCII));
        byte[] name = memberName.getBytes(StandardCharsets.US_ASCII);
        byte[] body = new byte[32];
        body[0] = (byte) 0xcf;
        body[1] = (byte) 0xfa;
        body[2] = (byte) 0xed;
        body[3] = (byte) 0xfe;
        String header = pad("#1/" + name.length, 16) + pad("0", 12) + pad("0", 6) + pad("0", 6)
                + pad("100644", 8) + pad(String.valueOf(name.length + body.length), 10) + "`\n";
        o.write(header.getBytes(StandardCharsets.US_ASCII));
        o.write(name);
        o.write(body);
        return o.toByteArray();
    }

    private static String pad(String s, int n) {
        StringBuilder sb = new StringBuilder(s);
        while (sb.length() < n) {
            sb.append(' ');
        }
        return sb.toString();
    }

    /** A fat file holding {@code slice} at {@code offset}. */
    private static byte[] fat(byte[] slice, int offset) {
        byte[] b = new byte[offset + slice.length];
        int[] words = {0xCAFEBABE, 1, 0x0100000C, 0, offset, slice.length, 3};
        for (int i = 0; i < words.length; i++) {
            int w = words[i];
            b[i * 4] = (byte) (w >>> 24);
            b[i * 4 + 1] = (byte) (w >>> 16);
            b[i * 4 + 2] = (byte) (w >>> 8);
            b[i * 4 + 3] = (byte) w;
        }
        System.arraycopy(slice, 0, b, offset, slice.length);
        return b;
    }

    @Test
    public void memberMisalignedInsideAThinArchiveIsFound() throws Exception {
        // 8 + 60 + 6 = 74: the object starts four bytes off.
        assertTrue(StaticLibraryAlignment.hasMisalignedMembers(archive("ab.o\0\0")));
    }

    @Test
    public void alignedThinArchiveIsLeftAlone() throws Exception {
        // 8 + 60 + 12 = 80.
        assertFalse(StaticLibraryAlignment.hasMisalignedMembers(archive("config.o\0\0\0\0")));
    }

    @Test
    public void sliceAtAnOffsetThatIsNotAMultipleOfEightIsFound() throws Exception {
        // Aligned inside its archive, but the fat header puts the slice four bytes off --
        // exactly the ZBar library, whose arm64 slice starts at byte 2575268.
        byte[] aligned = archive("config.o\0\0\0\0");
        assertFalse(StaticLibraryAlignment.hasMisalignedMembers(fat(aligned, 4096)));
        assertTrue(StaticLibraryAlignment.hasMisalignedMembers(fat(aligned, 4100)));
    }

    @Test
    public void symbolTableAndNonObjectsAreIgnored() throws Exception {
        byte[] b = archive("__.SYMDEF\0\0\0\0\0\0\0\0\0\0\0\0\0\0\0\0\0\0\0");
        assertEquals(0, StaticLibraryAlignment.members(b,
                StaticLibraryAlignment.slices(b).get(0)).size());
        assertFalse(StaticLibraryAlignment.hasMisalignedMembers("not an archive".getBytes(StandardCharsets.US_ASCII)));
    }
}
