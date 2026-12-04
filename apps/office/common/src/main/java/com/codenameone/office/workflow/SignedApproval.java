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

import com.codename1.security.Hash;
import com.codename1.util.Base64;
import com.codenameone.office.e2ee.DeviceIdentity;
import com.codenameone.office.e2ee.HybridSigner;
import com.codenameone.office.e2ee.Signer;

import java.io.UnsupportedEncodingException;
import java.util.ArrayList;
import java.util.List;

/// One approval decision, signed with the approver's device key over the [ContentDigest] of
/// the document version decided on, so a save through Word or Excel that changes only the
/// packaging still verifies. Records of the first version (`a1`) signed the SHA-256 of the
/// exact bytes and still verify that way. The record is a single tab separated line, so it
/// travels inside the file (the `.cn1office` manifest, or the custom XML part of a DOCX
/// or XLSX, see [ApprovalPart]) and verifies with no server: the public key is in the
/// record, and the caller compares it with the member's pinned key when it has one.
public final class SignedApproval {
    /// The record checks out and the document is the version that was approved.
    public static final int VERIFIED = 0;
    /// The signature is good but the document changed after the approval.
    public static final int MODIFIED = 1;
    /// The record is malformed, the signature fails, or the key is not the pinned one.
    public static final int INVALID = 2;

    private static final String VERSION_BYTES = "a1";
    private static final String VERSION = "a2";
    private static final String CONTEXT = "cn1office-approval\n";
    private static final String CONTEXT_CONTENT = "cn1office-approval-content\n";

    private final String version;

    private final String documentHash;
    private final String approver;
    private final String decision;
    private final int step;
    private final String at;
    private final int algorithm;
    private final byte[] publicKey;
    private final byte[] signature;

    private SignedApproval(String version, String documentHash, String approver, String decision, int step, String at,
            int algorithm, byte[] publicKey, byte[] signature) {
        this.version = version;
        this.documentHash = documentHash;
        this.approver = approver;
        this.decision = decision;
        this.step = step;
        this.at = at;
        this.algorithm = algorithm;
        this.publicKey = publicKey;
        this.signature = signature;
    }

    /// The SHA-256 of a document version as lower-case hexadecimal.
    ///
    /// #### Parameters
    ///
    /// - `document`: the exact bytes of the version
    ///
    /// #### Returns
    ///
    /// the hash
    public static String hash(byte[] document) {
        return Hash.toHex(Hash.sha256(document));
    }

    /// Signs a decision on a document version with this device's key.
    ///
    /// #### Parameters
    ///
    /// - `identity`: the approver's device identity
    /// - `document`: the exact bytes approved
    /// - `decision`: `approve`, `reject` or `changes`
    /// - `step`: the step of the chain decided
    /// - `at`: when, as ISO-8601 text
    ///
    /// #### Returns
    ///
    /// the signed record
    public static SignedApproval sign(DeviceIdentity identity, byte[] document, String decision, int step,
            String at) {
        Signer s = identity.getSigner();
        String h = ContentDigest.of(document);
        String who = clean(identity.getMember());
        String d = clean(decision);
        String when = clean(at);
        byte[] sig = s.sign(message(VERSION, h, who, d, step, when));
        return new SignedApproval(VERSION, h, who, d, step, when, s.algorithm(), s.publicKey(), sig);
    }

    /// Checks the record against the document as it is now.
    ///
    /// #### Parameters
    ///
    /// - `document`: the current bytes
    /// - `pinnedKey`: the approver's key as this device pinned it, or null to trust the
    ///   key in the record
    ///
    /// #### Returns
    ///
    /// [#VERIFIED], [#MODIFIED] or [#INVALID]
    public int verify(byte[] document, byte[] pinnedKey) {
        if (pinnedKey != null && !same(pinnedKey, publicKey)) {
            return INVALID;
        }
        if (!HybridSigner.verify(algorithm, publicKey, message(version, documentHash, approver, decision, step, at),
                signature)) {
            return INVALID;
        }
        String now = VERSION_BYTES.equals(version) ? hash(document) : ContentDigest.of(document);
        return now.equals(documentHash) ? VERIFIED : MODIFIED;
    }

    /// The record as one line.
    ///
    /// #### Returns
    ///
    /// the line
    public String serialize() {
        return version + '\t' + documentHash + '\t' + approver + '\t' + decision + '\t' + step + '\t' + at
                + '\t' + algorithm + '\t' + Base64.encodeNoNewline(publicKey) + '\t'
                + Base64.encodeNoNewline(signature);
    }

    /// Reads a line [#serialize] wrote.
    ///
    /// #### Parameters
    ///
    /// - `line`: the record
    ///
    /// #### Returns
    ///
    /// the record, or null when it is not one
    public static SignedApproval parse(String line) {
        if (line == null) {
            return null;
        }
        List<String> f = new ArrayList<String>();
        int from = 0;
        while (true) {
            int tab = line.indexOf('\t', from);
            if (tab < 0) {
                f.add(line.substring(from));
                break;
            }
            f.add(line.substring(from, tab));
            from = tab + 1;
        }
        if (f.size() != 9 || !VERSION.equals(f.get(0)) && !VERSION_BYTES.equals(f.get(0))) {
            return null;
        }
        try {
            byte[] pk = Base64.decode(f.get(7).getBytes("UTF-8"));
            byte[] sig = Base64.decode(f.get(8).getBytes("UTF-8"));
            if (pk == null || sig == null) {
                return null;
            }
            return new SignedApproval(f.get(0), f.get(1), f.get(2), f.get(3), Integer.parseInt(f.get(4)), f.get(5),
                    Integer.parseInt(f.get(6)), pk, sig);
        } catch (NumberFormatException | UnsupportedEncodingException bad) {
            return null;
        }
    }

    /// A banner line for the records against the current document: "Approved by X, Y -
    /// verified", or "modified after approval" when any good signature names another
    /// version, or "approval signature invalid".
    ///
    /// #### Parameters
    ///
    /// - `records`: serialized records, as the file carries them
    /// - `document`: the current bytes
    ///
    /// #### Returns
    ///
    /// the banner text, or null when there is no approval
    public static String banner(List<String> records, byte[] document) {
        StringBuilder names = new StringBuilder();
        boolean modified = false;
        boolean invalid = false;
        for (String r : records) {
            SignedApproval a = parse(r);
            if (a == null) {
                invalid = true;
                continue;
            }
            int v = a.verify(document, null);
            invalid |= v == INVALID;
            modified |= v == MODIFIED;
            if (v != INVALID && "approve".equals(a.decision)) {
                if (names.length() > 0) {
                    names.append(", ");
                }
                names.append(a.approver);
            }
        }
        if (names.length() == 0 && !invalid) {
            return null;
        }
        if (invalid) {
            return "Approval signature invalid";
        }
        return "Approved by " + names + (modified ? " - modified after approval" : " - verified");
    }

    /// Who signed.
    ///
    /// #### Returns
    ///
    /// the approver's member name
    public String getApprover() {
        return approver;
    }

    /// The decision signed.
    ///
    /// #### Returns
    ///
    /// the decision
    public String getDecision() {
        return decision;
    }

    /// The digest of the version signed: the [ContentDigest], or for an `a1` record the
    /// SHA-256 of the bytes.
    ///
    /// #### Returns
    ///
    /// the hexadecimal digest
    public String getDocumentHash() {
        return documentHash;
    }

    private static byte[] message(String version, String hash, String who, String decision, int step,
            String at) {
        try {
            return ((VERSION_BYTES.equals(version) ? CONTEXT : CONTEXT_CONTENT) + hash + '\n' + who + '\n' + decision + '\n' + step + '\n' + at).getBytes("UTF-8");
        } catch (UnsupportedEncodingException impossible) {
            throw new IllegalStateException(impossible.getMessage()); //NOPMD PreserveStackTrace - UTF-8 is always present
        }
    }

    private static boolean same(byte[] a, byte[] b) {
        if (a.length != b.length) {
            return false;
        }
        int diff = 0;
        for (int i = 0; i < a.length; i++) {
            diff |= a[i] ^ b[i];
        }
        return diff == 0;
    }

    private static String clean(String s) {
        if (s == null) {
            return "";
        }
        StringBuilder out = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            out.append(c == '\t' || c == '\n' || c == '\r' ? ' ' : c);
        }
        return out.toString();
    }
}
