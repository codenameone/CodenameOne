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

import com.codename1.backend.Web;

/// Outbound HTTPS from a static binary built against Alpine, on a host that is
/// not Alpine. libcurl's compiled-in bundle (/etc/ssl/certs/ca-certificates.crt)
/// does not exist on Rocky or RHEL; the runtime must find the host's own bundle,
/// and must still REFUSE a server whose certificate does not verify.
public class CaCheck {
    public static void main(String[] args) throws Exception {
        int failures = 0;
        for (String url : new String[] {"https://example.com/", "https://fcm.googleapis.com/"}) {
            try {
                Web.Result r = Web.get(url);
                System.out.println("OK " + url + " -> " + r.getStatus());
            } catch (Exception e) {
                System.out.println("FAIL " + url + ": " + e.getMessage());
                failures++;
            }
        }
        try {
            Web.get("https://self-signed.badssl.com/");
            System.out.println("FAIL self-signed certificate was accepted");
            failures++;
        } catch (Exception e) {
            System.out.println("OK self-signed refused: " + e.getMessage());
        }
        System.out.println(failures == 0 ? "CACHECK PASS" : "CACHECK FAIL " + failures);
        System.exit(failures == 0 ? 0 : 1);
    }
}
