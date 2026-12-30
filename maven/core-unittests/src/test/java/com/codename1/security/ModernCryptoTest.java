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
package com.codename1.security;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

/// BLAKE2b and Argon2id against the published vectors (RFC 7693, RFC 9106) and against values
/// computed by independent implementations (Python's hashlib, argon2-cffi over the reference C
/// code), embedded below as hex.
class ModernCryptoTest {
    private static final String[][] BLAKE = {
        {"", "", "786a02f742015903c6c6fd852552d272912f4740e15847618a86e217f71f5419d25e1031afee585313896444934eb04b903a685b1448b755d56f701afe9be2ce"},
        {"52f226", "", "e0957cadbc8028a747a824737c95119de04592aae6df6470e46d9e026262e7aaf87b547de60d5812e9e9f57efa3fa47d47a5c7d29b84407faed54891c158ae95"},
        {"65a60c12d289185d950ee8813609166f6b113d178d6c0fd3901ff239a1a095f20f9395650cf9380b8edb224a6b248a1e924e8fd0ae2e1a9492a3305f188cb610900f9e347fae886dc6507795ec745c4c3fcb2eb2c73e14934c867ee057ba72499bfa121e836b2ac15726ee7d6b0af6ab13c38e92cae0d15057b159987f94cc74", "", "be31cd8167bdc8356d4dceccdf2a9eae932bbd58c847f2e4d9f5d00ef411597087ca96d33f4ebb880ee32b2982a47206b912288a74314ed480181cc13042b08d"},
        {"11d717f14579b2aa100fbbb34fa593feaed27248b762e3ab5805f0765a2b9c1d7e0f37c44921bd3f6564eadf7f142a72668c47e223d16edd8c47b46afc5baee261f53b26152d263ba83b037cd4962e434801256b885e9c9051f320b0db83f39ea7adbd0d74e6dec7f3dfaecc8f646566641a7ba2660f3011fc3570291c57990d1a", "", "bd379f64d583e5b2e3ca1234b26f885cc5931a23254b7d2a271476cb16d5a88e"},
        {"0091268919f25d9d0612df359d6026a240f4589a5d791f1dd97cfefa777a7b4f15241abf57bd437ad4b129840534f3f3875c25b08bea06c2874cfaa4dd17b2d842845de82a5bc539888ac78054a2399ccfc9fcc2da31ce3dd166bdcd3a33847e5bbb07fd07ca47784231b19af45872ceefb9fc59f4f95d14381a3a783256347b9ffce69cd7007ae8a758cca415d5a91ee863c8b6c0337ae32d6fcaa25516cdf2f8b8657666bef215b9282bfe20072697e777cea7259cd398fa79a8ef59278c8c210503ccf8b9a61a86bfef236ffcdf31d3df360740364a803dc39653428b6bd5210fe8bd5ae575a995d0e7846bd3eae080218826868204df70c62e9b01c6cc262c24799eb91e8e0f53ae84878e7bc8c61be28f0e3f30460ac51981738f07c2e4e91071539cf9819b8333b146", "738288ce7a81f13fb285e0e0f1ed42ec", "bd3b0ed450d3a3a7606611591f9dae18fb0cfca7"},
        {"", "8fe4f133d772236a1f64715012ab3d6d1236ab4dc81fe5c627f0b7a4a95d2440e223f77738bff31865e27c29fdaad53929b46efe8367566b325b5117b85d0456", "c6768b51145242e2a518b965026c1279012818dfdd18438b0a704637c6385173cfe2be60a613644e4b1253f1e9feb6795974f843737b4df333959e09cc166946"},
        {"8d7570b4046254849f4b83f5101cfcebc93af8e01a1543450ae7c72e45c121d16cd9e9add1f242672689eb83927eb35316470eccb02e6ce51244f004a216cd42159bdb381143dc1f740256fe8d6aedea449f210b86b53df01cf829430c2e33ee4fa04e87c2344a7280ac2d4558cd04fe40090304bb818dfa3083793eef721ba8d1a66ea87e8bd5e364f8814eb037fb3a5732d5e1b4baa22367fd58fb0dd6210312a0bde1416e290e15aad761de81abf848993eb14b0b752f28447200435df654f8fc8c523e08f7e14f375b2e00556115794780a7333f81c6011743d1162466960a64054c4da13b1595f587dac027a8e4b7c8e19863c353b8fc7e2648b99ea425", "0bd3d5b7e483a06dbbb3cf8123e886c08191d5d0cd04d3af95cce4b6aef4b1a4", "a9"}
    };
    private static final String[][] ARGON = {
        {"3a15070a22a35cf5", "1a60d5738e0ca004", "1", "8", "1", "dcbdcaf4fed559411e8777889589a72ff84b1ed03af7f02b2006b1a39810e451"},
        {"", "a088ae3e7d430074cc11bfee80e58917", "2", "64", "2", "8222fd438b4d50e73a8e12870e4096bb"},
        {"a88610bebc7940cf13d8433cbac1343bbda6f9757ed861137ae9af49c40b9da1", "a4321399255441a6beb14d9f9122037b", "3", "256", "4", "2b63b8830cde87239e44d8481c843ad7abf544d54dabb595994bd6135dabf5c6"},
        {"0f7c44f8ac", "19b137ac7d4ab58449767777", "1", "1024", "1", "654cc1b0ff98eb46df75a689e6ec36d897ca40ea49f7bf077d8bee6b0df92ee90e3fb15b38b16001494d95f7987412ae2c1efa6d9d8426890391bb02e8dbedec9ae0416896a05bc189fcb973ba54d47e5d6793bbe1c60bf55885692fd3e75336bc5e1247"},
        {"c41efee48c334ffa15ef79044a7513d181f7fe73fe446335eaf2ee3513941724", "bf8643f35c219ad1a18247e31cb45d3b", "3", "65536", "4", "61b21ba536c00f449020cdedacee46c93278959c5929ef10dd2c4331eceb36bd"}
    };

    private static byte[] hex(String s) {
        return s.length() == 0 ? new byte[0] : Hash.fromHex(s);
    }

    @Test
    void blake2bMatchesRfc7693() {
        assertEquals("ba80a53f981c4d0d6a2797b69f12f6e94c212f14685ac4b74b12bb6fdbffa2d1"
                + "7d87c5392aab792dc252d5de4533cc9518d38aa8dbf1925ab92386edd4009923",
                Hash.toHex(Hash.blake2b(64, new byte[0], new byte[0], new byte[0]).digest(new byte[] {'a', 'b', 'c'})));
    }

    @Test
    void blake2bMatchesHashlib() {
        for (String[] v : BLAKE) {
            byte[] key = hex(v[1]);
            byte[] want = hex(v[2]);
            Hash b = Hash.blake2b(want.length, key, new byte[0], new byte[0]);
            byte[] m = hex(v[0]);
            b.update(m, 0, m.length);
            assertArrayEquals(want, b.digest(), v[0]);
        }
    }

    @Test
    void argon2idMatchesRfc9106() {
        byte[] pw = fill(32, 1);
        byte[] salt = fill(16, 2);
        byte[] secret = fill(8, 3);
        byte[] ad = fill(12, 4);
        assertEquals("0d640df58d78766c08c037a34a8b53c9d01ef0452d75b65eb52520e96b01e659",
                Hash.toHex(Argon2.argon2id(pw, salt, secret, ad, 3, 32, 4, 32)));
    }

    @Test
    void argon2idMatchesTheReferenceImplementation() {
        for (String[] v : ARGON) {
            byte[] want = hex(v[5]);
            assertArrayEquals(want, Argon2.argon2id(hex(v[0]), hex(v[1]), Integer.parseInt(v[2]),
                    Integer.parseInt(v[3]), Integer.parseInt(v[4]), want.length), v[3]);
        }
    }

    private static byte[] fill(int n, int v) {
        byte[] b = new byte[n];
        for (int i = 0; i < n; i++) {
            b[i] = (byte) v;
        }
        return b;
    }

    // Memory past what one array holds overflowed the block count into a negative array
    // size.
    @Test
    void outOfRangeParametersAreRefusedByName() {
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> Argon2.argon2id(new byte[1], new byte[8], 1, 1 << 24, 1, 32));
    }
}
