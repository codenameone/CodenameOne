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
import static org.junit.jupiter.api.Assertions.assertNull;

/// BLAKE2b, Argon2id and AES-GCM against the published vectors (RFC 7693, RFC 9106, the GCM
/// specification's test cases) and against values computed by independent implementations
/// (Python's hashlib, argon2-cffi over the reference C code, and pyca/cryptography over
/// OpenSSL), embedded below as hex.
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
    private static final String[][] GCM = {
        {"7fe5e07c64062800f37dae73674dba246a5860501ed7540053c056d6651ef0ed", "32b603e6bd4a405f106463ff", "", "", "ef9d4d4d8bea16c131c4e365d5ebac53"},
        {"de96135cec6dc146da0c471a0dd5a949a2ef263ff8446f825030c55fc8f46de2", "07cfc2a166e9e0f08d8c34b8", "140ceebb69739dc023a4de497c0ce9ed8c202b78", "6a57484c41bdbdf9a74267a73d4d7b8eab641e2aa429133580e7cf7f8c3873e855ffc2736d238c313e172c578e17513d5e42cf9133e305bfde696269", "9f5e8d78aa128e22fbccad91282313eee869776fe13e39787bd48e2738818efd7f54d8826d821ef1f28b04385434a93ccb7240300e6ad5e89ab4e3ee2421632b113d17cfe68ca088c45d033d"},
        {"be8635604556c00f7f4793f75c20af80", "87a1cadcd9371745e53f6266", "", "a5726ef44fd9d0dff70520086cb5c3e5cd", "b66334f8cfd11935cab498f77e3951a6b9d1230ebf4b73b1bb2b64d9dd121d23d0"},
        {"79f7967d001264eeededd387da77f8723fc81b39272685f8", "ae1bf1d3b8b3a5d8c3e57515", "8dc60a00c8203b91eb09a5b74d", "f620a04087a26fb2c31c19124c86f19531634239ca990002894dff7547f550a5d6e23e79863c8c3f07f569b4a64e0e05317fe2aca56b14413aaa6cec5e3a7e08", "5a82ff9b02da185f1ae5acbcdfe250893c725baad6b3c00286c262ec5c1073142907138143af307ea95a33e510801719f8ca1ea2beee214bd4f542866f27cd8fed6967d29ef1a4b6b1a7be6ee6ed61cb"},
        {"b256b76b5cae653201cc4abdd88111347ef8334fc4d1313b773843c2e34b1bf3", "9f7e9c2fe5397c6a", "", "e9aa0ef29825ec640d3606f998246a0db50f2f6473e5b6e250bb1cff14ee2a5430", "aa4503aff6a704cada491c44b3b3b6dfad273ec3b14e4d765f4b6e1bc47c0a2ae87c20a8ea0b73d60e9cf1f34e10c993c6"},
        {"2fa7ef86bf77084faab960d65ffc54712b1b00144714596bf4e21f8ff6c23561", "5bc4d24fd2cd6e160cb479325f8aeb7231525dbce57907a1693fcfa0c4670a60087610cdeb0f4131bf10e69b565c4555f5f49d0b43bfb7b051ec464c", "00b8c198eacea2f2f11006d33b1b79b7", "f477f4c662ca40e96ed07e21ed7f2e02cdeebd4dd2b1c5269b3c53dc51755cc8c89814833264c0283f6810a6087b8d8b5329fa6de21afc12439f1535186b7ffdb5f8722c3b226a759ee4ac3cbf89d8c6aac21fc7d74b4b4791445f41bc4232703f2f3e3c2748e2e8943053106540fe3e81863ba6ce19a776fd091a0179e2d13bd772ea5f0ae04b3b1e0c3099f9d39531ee135f83dd2d729a42c6c7aaf2011ba398b59e5937095e57240b34ff410999bba6e934d002d15368ad5f2f9e4f133408cb7e8c7b106819cb65a98c27a38817a72965b24568fc48aa4e6af40d4fbe91e25b6a6a04ddc4ffcd5da43264ba6734f1016fe6286c1dd2176793e25d75c52921030d8d24a4cee86516929fed5ebc812b25594829852bec111b627dc0cecaf7ce324d20d6f10bf9e97b500d9beda26316e7b69eb0d3e429a3c9db389e679dd832d4792e90370a66f08428625b1f263ff8b9d0e5310ae28fd7c1ac09aad6521e6399748cd9a0c74ea66b4e953f6c63a85e7280702d05009efc7d773c72c39ec7d175d62dcf79661b11205b6e5d17cd718182a80a0aa22115ecbb50c7b882140dc081e560a7f3c82206db10ff9dbbb1d01c3121fbe27d49f4cfeacb2aafc9b8ee3810d5599cc1402852e59d46e7d074244180f6eb7a3597439d813c515f09322e6729a2ef47ad53e5602bcac8431dc4870ca2db5cf7df738e8594b0e1e51a40fe89a1db64bccc5f4360fd5e93255c54c314713a2d9dbef50c4bd184404fa3f7fbde95eda9e550bb00bf0838264a9da06e6a835de50c217d3a9ca70b050d00915a4d1b855b883969954d9622345d9fd479282203efcd3eb526731810a325dfaac84566cf43f7020ea5d28fe45998a594719aef84bb7e3f2ae7000b0f8806672f3c280ee9c71a039c8da8f032246933849ba481a5a46ad09c2c824f104ca00cfee3b9c87ab7890160d86fbee97714bda7732c39ff1a423ba4091f55e4bfecb1f1d843b60d44a28dad6fafc9ea85f8434ba4edf7e43715e181032b42e73cd7be33f128bfea5331e16354993d61e8daa1ebb1fbaad7fa897878d687b201db066ff4b93b92e24eca36649f951390e92b2508061c1b9fed2958fa24b307070a23b1a4a20ab211bc0b10db97c35d33d1f4d188e4aa10e1dec1eab6f1621b3f34341c0808f3d9e9cfc0a216d3c0a1a1497a192119cac1a5344b51566c42055941ee480cb7c25ee952c4f69a8079d9499ebe07c969076f84c5195878b40c899037b6dcd31793d1492b6f00863349c3c0fa0d01597d187db1cbd32ff77e9758f5d4834293f12848d036f0b33b7f2a1cf0a2c4147dc9fdb28fc91aa0535b1866ed65e4e3be166ce3a5065f344d436de68b802b61fbe2a13bf175208898c1b0c09aa5085994538527ded773a98dbd52", "b8754e911cf56dc9e6a71998831be82c0ab252a4a7941f708f5c21f948b57ad75061f252e6495c081c1aa60f70e650671236bf0dcb4ecaa40c88415644e789e45301cbe16312f14a854dc9555c11fa45ed4d028fbd002f173806359424110f32dab455d1fa7f76392c8af459fc539f16d1284d4741b49baf7e13884ddcc800a74781377034ad10ff233054e402be2bd89d9f7b5171056d73671e24d366c4490cb93f45243d6989d46c22e6b8a10c68be054f3c7e25c9149e986efa83b03a96b1d91539d830604c88673ac0658de742153f791cee222ee0dbb37c44513812d87f419c19917a2afd928c9f6acbe623512f5a48a90aa78ea008b36b1fff1ead64c90efca0dc72e8ca1a0a700dfcc746ba3878e2337d07355b86920c8e176ad007bf0177f4c9b4d92bd7cae757c34baf7930942676f93dad0be1c0026589d0d9ceb136c17b664f14c77b18a83ab3f482c2856c8ee4ee343d001dfb45a6cd409c6a90e4422144036c013cbb0a2bb8ef45811a2f7199075a9f593f3744165a62cf1b62a238e0696af22d048a53fbf803be476dd8f160050b3187d7e5bddf4a4618f2ec43ae280871cfb5a897e7451e5758e99402e9f9af8fe7f56ba6dfad8be01bc077cd293be8eec5daefec8407a44fa785b381f5fcbf8eccc847d7e25416a7bbe9dcf51a2d0bc4e425798a95bb294840b6d6d7e801b48e919ea5a8c0e78bfea7dd0c2a91848354fa703b63e5937a14ef1c1fe4ec70db18454d8ba39e97a21e66b48a0272269e621f26ce90b92eb54258ad60083664f3582aa08f06ba837620b43852e24f536c76a130a3e63a5698b46e4dde3643d89ff26e46f9a7e7f371534871fb52073d5f83e0c63104651bafd5a6f981e5e37e809fe15995c60bdb054c679941e4e5f7f16c29296ca9ca281d73238f84460a987e4b11dac499af7a27ab8d963c60946f07e758f093344f2b20349be11bedb2362a8a785b3b132b7bbadfbf2751697339d37f5fee0ca9043e02c883bf94b3d145be5a4cf6448d8946f6fac56536bdc577d4639e55f4662bf75b8e7d8b3c7bbedd1a12b9970b453994d38ab39149f322178922cf4f991ee227d974f378a2b2440af5622d526c23ac885000eaa84dc713168e10ef3cd10b758c0d3481ce93f0fe5a43acacf974dc93898e9dffa2e6b98714010bf38fe01b3b0af3b5c766b657e83a5c3c6683bf7d3cf9be1aeb117e8311d024e03fe3607b6fee5fb96a44b113e611ea92b6bd8727270068430659fec24915e43baec6e57ab546f8af058160290ae65cb2c2e1cd28921e04a71cae98284644441560310552201d37a31623e0c7e15cbf077e7c1680d2fb7469f744da85db947027173884f1b87335684418fff21e14b54ff484c82c9842db975c6a9d8c91fe778e8e7a08073191f0e22288e8bf73cb4dc4887d34"}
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

    @Test
    void gcmMatchesTheSpecificationTestCases() {
        byte[] k = new byte[32];
        byte[] iv = new byte[12];
        assertEquals("530f8afbc74536b9a963b4f1c4cb738b", Hash.toHex(Aes.gcmEncrypt(k, iv, null, new byte[0])));
        assertEquals("cea7403d4d606b6e074ec5d3baf39d18d0d1c8a799996bf0265b98b5d48ab919",
                Hash.toHex(Aes.gcmEncrypt(k, iv, null, new byte[16])));
    }

    @Test
    void gcmMatchesOpenSsl() {
        for (String[] v : GCM) {
            byte[] key = hex(v[0]);
            byte[] iv = hex(v[1]);
            byte[] aad = v[2].length() == 0 ? null : hex(v[2]);
            byte[] pt = hex(v[3]);
            byte[] ct = hex(v[4]);
            assertArrayEquals(ct, Aes.gcmEncrypt(key, iv, aad, pt), v[1]);
            assertArrayEquals(pt, Aes.gcmDecrypt(key, iv, aad, ct), v[1]);
            ct[ct.length - 1] ^= 1;
            assertNull(Aes.gcmDecrypt(key, iv, aad, ct));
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
    // size; GCM took an empty IV, which SP 800-38D forbids, and a null one threw a bare
    // NullPointerException.
    @Test
    void outOfRangeParametersAreRefusedByName() {
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> Argon2.argon2id(new byte[1], new byte[8], 1, 1 << 24, 1, 32));
        final byte[] key = new byte[16];
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> Aes.gcmEncrypt(key, new byte[0], null, new byte[4]));
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> Aes.gcmEncrypt(key, null, null, new byte[4]));
    }
}
