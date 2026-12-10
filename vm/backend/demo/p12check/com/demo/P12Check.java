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
package com.demo;

import com.codename1.backend.security.pki.Pkcs12;

import java.io.ByteArrayOutputStream;
import java.io.FileInputStream;
import java.io.InputStream;

/// Reads each PKCS#12 file given -- DER, BER (indefinite lengths, chunked
/// strings) as Windows and old JDKs export, legacy RC2/3DES as macOS Keychain
/// exports -- with the password `test`, and checks a wrong password is refused.
public class P12Check {
    public static void main(String[] args) throws Exception {
        int failures = 0;
        for (String file : args) {
            byte[] data = read(file);
            try {
                Pkcs12 p = Pkcs12.decode(data, "test");
                boolean ok = p.getPrivateKey() != null && !p.getCertificates().isEmpty();
                System.out.println((ok ? "OK   " : "FAIL ") + file + ": "
                        + p.getCertificates().get(0).getSubject());
                if (!ok) {
                    failures++;
                }
            } catch (Exception e) {
                System.out.println("FAIL " + file + ": " + e);
                failures++;
            }
            try {
                Pkcs12.decode(data, "wrong");
                System.out.println("FAIL " + file + ": wrong password accepted");
                failures++;
            } catch (Exception expected) {
                // refused, as it must be
            }
        }
        System.out.println(failures == 0 ? "P12CHECK PASS" : "P12CHECK FAIL " + failures);
        System.exit(failures == 0 ? 0 : 1);
    }

    static byte[] read(String file) throws Exception {
        InputStream in = new FileInputStream(file);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) {
            out.write(buf, 0, n);
        }
        in.close();
        return out.toByteArray();
    }
}
