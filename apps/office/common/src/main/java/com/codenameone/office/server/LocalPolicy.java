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
package com.codenameone.office.server;

import com.codename1.io.FileSystemStorage;
import com.codename1.io.JSONParser;
import com.codename1.io.Util;
import com.codename1.security.HybridSignature;
import com.codename1.ui.Display;
import com.codename1.util.Base64;
import com.codenameone.office.api.PolicyDto;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Map;

/// The IT policy of an install with no Office server: a file an administrator puts
/// in a system directory, signed with the organization's key.
///
/// The file is `policy.json`, an object with the fields of [PolicyDto]; next to it,
/// `policy.json.sig` holds the Base64 [HybridSignature] of the file's exact bytes
/// (context `cn1-office-policy-v1`). The keys that may sign it are the build's
/// `office.policyKeys` property (Base64, one per line, compiled into a managed
/// build) and nothing else: IT must set that property when it builds the app it
/// deploys, or every policy file is refused. A key file beside the policy is never
/// read -- whoever can write the policy could write the key next to it, and a
/// signature checked against a key the attacker chose proves nothing. Where the
/// file lives:
///
/// - Windows: `C:\ProgramData\CodenameOneOffice\policy.json`
/// - macOS: `/Library/Application Support/CodenameOneOffice/policy.json`
/// - Linux: `/etc/codenameone-office/policy.json`
/// - iOS, Android and the web: `policy.json` in the app's home directory, written
///   there by the device management that installs the app
///
/// Those directories are writable only by an administrator. No file means no
/// restriction. A file that is unsigned, or whose signature does not verify, is
/// refused with a note the app shows, and the install stays unrestricted rather
/// than enforcing a policy nobody can vouch for.
public final class LocalPolicy {
    /// The policy file's name.
    public static final String FILE = "policy.json";
    private static final byte[] CONTEXT = "cn1-office-policy-v1".getBytes(StandardCharsets.UTF_8);

    private LocalPolicy() {
    }

    /// The outcome of reading a policy file: the policy, or the note saying why
    /// it was refused. Both are null when there is no file.
    public static final class Result {
        private final PolicyDto policy;
        private final String note;

        Result(PolicyDto policy, String note) {
            this.policy = policy;
            this.note = note;
        }

        /// The verified policy, or null.
        ///
        /// #### Returns
        ///
        /// the policy
        public PolicyDto getPolicy() {
            return policy;
        }

        /// Why the file was refused, or null.
        ///
        /// #### Returns
        ///
        /// the note to show
        public String getNote() {
            return note;
        }
    }

    /// The directory the policy file is read from on a platform.
    ///
    /// #### Parameters
    ///
    /// - `platform`: [Display#getPlatformName()]
    /// - `appHome`: the app's home directory, ending in a separator
    ///
    /// #### Returns
    ///
    /// the directory, ending in `/`
    public static String directory(String platform, String appHome) {
        if ("win".equals(platform)) {
            return "file:///C:/ProgramData/CodenameOneOffice/";
        }
        if ("mac".equals(platform)) {
            return "file:///Library/Application Support/CodenameOneOffice/";
        }
        if ("linux".equals(platform)) {
            return "file:///etc/codenameone-office/";
        }
        return appHome;
    }

    /// Signs a policy file's bytes, as an administrator's tool does.
    ///
    /// #### Parameters
    ///
    /// - `privateKey`: the organization's private key, Base64
    /// - `file`: the exact bytes of `policy.json`
    ///
    /// #### Returns
    ///
    /// the Base64 signature for `policy.json.sig`
    public static String sign(String privateKey, byte[] file) {
        return Base64.encodeNoNewline(HybridSignature.sign(Base64.decode(privateKey.getBytes(
                StandardCharsets.US_ASCII)), file, CONTEXT));
    }

    /// Verifies and reads a policy file.
    ///
    /// #### Parameters
    ///
    /// - `file`: the file's bytes, or null when there is none
    /// - `signature`: the contents of `policy.json.sig`, or null
    /// - `keys`: the keys that may sign it, Base64, one per line, or null
    ///
    /// #### Returns
    ///
    /// the policy, or the reason it was refused
    public static Result read(byte[] file, String signature, String keys) {
        if (file == null) {
            return new Result(null, null);
        }
        if (signature == null || signature.trim().length() == 0) {
            return new Result(null, "The IT policy file is not signed, so it was ignored.");
        }
        if (!verify(file, signature.trim(), keys)) {
            return new Result(null, "The IT policy file's signature is not valid: it was changed after it "
                    + "was signed, or not signed by your organization. It was ignored.");
        }
        try {
            Map<String, Object> m = new JSONParser().parseJSON(new InputStreamReader(
                    new ByteArrayInputStream(file), "UTF-8"));
            return new Result(new PolicyDto(text(m, "orgName", ""), text(m, "logoUrl", ""),
                    text(m, "logoData", ""), text(m, "primaryColor", ""), text(m, "accentColor", ""),
                    text(m, "fontFamily", ""), text(m, "sharing", "open"), text(m, "allowedDomains", ""),
                    flag(m, "publicLinks", true), text(m, "macros", "allowed"), text(m, "ai", "any"),
                    text(m, "aiEndpoint", ""), flag(m, "endToEndDefault", false), 0, false, "",
                    text(m, "macroSigningKeys", "")), null);
        } catch (IOException ex) {
            return new Result(null, "The IT policy file could not be read: " + ex.getMessage());
        }
    }

    /// Reads the installed policy file, if any, and puts it in force. Call only
    /// when no server supplies a policy.
    ///
    /// #### Returns
    ///
    /// the note to show when a file was refused, else null
    public static String applyInstalled() {
        FileSystemStorage fs = FileSystemStorage.getInstance();
        return applyFrom(fs, directory(Display.getInstance().getPlatformName(), fs.getAppHomePath()),
                Display.getInstance().getProperty("office.policyKeys", null));
    }

    /// Reads the policy file in `dir` and puts it in force when one of
    /// `buildKeys` signed it. Only the build's keys count; nothing in `dir`
    /// is trusted as a key.
    static String applyFrom(FileSystemStorage fs, String dir, String buildKeys) {
        byte[] file = readFile(fs, dir + FILE);
        if (file.length == 0) {
            return null;
        }
        byte[] sig = readFile(fs, dir + FILE + ".sig");
        String keys = buildKeys == null || buildKeys.length() == 0 ? null : buildKeys;
        Result r = read(file, sig.length == 0 ? null : new String(sig, StandardCharsets.US_ASCII), keys);
        if (r.getPolicy() != null) {
            OrgPolicy.set(r.getPolicy());
        }
        return r.getNote();
    }

    private static byte[] readFile(FileSystemStorage fs, String path) {
        try {
            if (!fs.exists(path)) {
                return new byte[0];
            }
            try (InputStream in = fs.openInputStream(path)) {
                return Util.readInputStream(in);
            }
        } catch (IOException | RuntimeException ex) {
            // an unreadable system directory is the same as no file
            return new byte[0];
        }
    }

    static boolean verify(byte[] file, String signature, String keys) {
        if (keys == null) {
            return false;
        }
        byte[] sig = decode(signature);
        if (sig.length != HybridSignature.SIGNATURE_BYTES) {
            return false;
        }
        int at = 0;
        while (at < keys.length()) {
            int end = keys.indexOf('\n', at);
            if (end < 0) {
                end = keys.length();
            }
            byte[] key = decode(keys.substring(at, end).trim());
            if (key.length == HybridSignature.PUBLIC_KEY_BYTES && HybridSignature.verify(file, sig, key, CONTEXT)) {
                return true;
            }
            at = end + 1;
        }
        return false;
    }

    private static byte[] decode(String text) {
        if (text.length() == 0) {
            return new byte[0];
        }
        try {
            byte[] out = Base64.decode(text.getBytes(StandardCharsets.US_ASCII));
            return out == null ? new byte[0] : out;
        } catch (RuntimeException bad) {
            return new byte[0];
        }
    }

    private static String text(Map<String, Object> m, String key, String fallback) {
        Object v = m.get(key);
        return v instanceof String ? (String) v : fallback;
    }

    private static boolean flag(Map<String, Object> m, String key, boolean fallback) {
        Object v = m.get(key);
        if (v instanceof Boolean) {
            return ((Boolean) v).booleanValue();
        }
        if (v instanceof String) {
            return "true".equals(v);
        }
        return fallback;
    }
}
