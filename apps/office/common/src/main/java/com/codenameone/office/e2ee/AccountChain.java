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
package com.codenameone.office.e2ee;

import com.codename1.security.Hash;
import com.codename1.util.Base64;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/// The device certificates of one account. A device's keys count only when an
/// already trusted device of the same account vouched for them: the first device
/// signs a `ROOT` certificate for itself and becomes the account root other
/// members pin; it may certify a [RecoveryKey] (`RK`), which can then vouch too;
/// every later device gets a `DEV` certificate signed with [HybridSigner] by a
/// trusted device or the recovery key; `REV` takes a device back. Revoking the root
/// device takes its vouching power too; `RR` then hands the root to another device,
/// signed by the recovery key, or by the root itself while it was not yet revoked.
/// An `RR` subject is the new root's signing key and digest, so members can pin it,
/// and see a changed root as a keys-changed prompt. The server only
/// stores and relays these lines and cannot sign one, so a device it injects has
/// no chain to the root members pinned.
///
/// A certificate is one line: `D1`, kind, account, subject, time, issuer algorithm,
/// issuer key and signature, tab separated. A device's subject is
/// `deviceId.keysDigest`: the device id is the SHA-256 of its signing key, the
/// digest covers all of its current keys. An `RK` subject is the recovery public
/// key. Validity does not depend on line order, so reordering the lines changes
/// nothing. A server that drops a revocation is not prevented; that is the rollback
/// any relay can do, and out of scope here.
public final class AccountChain {
    static final String ROOT = "ROOT";
    static final String DEV = "DEV";
    static final String RK = "RK";
    static final String REV = "REV";
    static final String RR = "RR";

    private final String account;
    private final List<String> lines = new ArrayList<String>();

    /// An empty chain for `account`.
    public AccountChain(String account) {
        this.account = account;
    }

    /// The account the chain belongs to.
    public String getAccount() {
        return account;
    }

    /// A chain rooted at the account's first device, which vouches for itself.
    public static AccountChain root(MemberKeys firstDevice, Signer signer) {
        AccountChain c = new AccountChain(firstDevice.getMember());
        c.add(ROOT, deviceSubject(firstDevice), signer);
        return c;
    }

    /// Certifies `recovery` as able to vouch for devices; signed by the root device.
    public void addRecovery(RecoveryKey recovery, Signer rootSigner) {
        add(RK, Base64.encodeNoNewline(recovery.signer().publicKey()), rootSigner);
    }

    /// Vouches for `device` with the signing key of a trusted device or the recovery key.
    public void vouch(MemberKeys device, Signer issuer) {
        add(DEV, deviceSubject(device), issuer);
    }

    /// Takes `device` back, signed by a trusted device or the recovery key. A device
    /// the revoked one vouched for loses that vouch too, and needs another.
    public void revoke(MemberKeys device, Signer issuer) {
        add(REV, deviceSubject(device), issuer);
    }

    /// Hands the account root to `newRoot`, signed by the recovery key or by the
    /// current root. Members see the new root as changed and confirm it.
    public void rotateRoot(MemberKeys newRoot, Signer issuer) {
        add(RR, Base64.encodeNoNewline(newRoot.signPublic) + "." + digest(newRoot), issuer);
    }

    /// The certificate lines, newline separated.
    public String serialize() {
        StringBuilder sb = new StringBuilder();
        for (String l : lines) {
            if (sb.length() > 0) {
                sb.append('\n');
            }
            sb.append(l);
        }
        return sb.toString();
    }

    /// Reads [#serialize()]; lines that are not certificates are skipped.
    public static AccountChain parse(String account, String text) {
        AccountChain c = new AccountChain(account);
        int at = 0;
        while (text != null && at < text.length()) {
            int end = text.indexOf('\n', at);
            if (end < 0) {
                end = text.length();
            }
            String l = text.substring(at, end);
            if (l.startsWith("D1\t")) {
                c.lines.add(l);
            }
            at = end + 1;
        }
        return c;
    }

    /// Adds the certificates of `text` (a newer copy, as the server holds it) this
    /// chain lacks, so a write from a stale copy cannot drop another device's
    /// certificate or revocation. Each line verifies by itself and order does not
    /// matter, so a union is safe; a `ROOT` line for another key is skipped, so an
    /// injected second root cannot invalidate the chain.
    public void merge(String text) {
        Trust t = verify();
        AccountChain other = parse(account, text);
        for (String l : other.lines) {
            if (lines.contains(l)) {
                continue;
            }
            String[] f = Envelope.fields(l, 8);
            if (f != null && ROOT.equals(f[1]) && t != null && !t.getRoot().equals(f[6])) {
                continue;
            }
            lines.add(l);
        }
    }

    /// True when the chain holds no certificate.
    public boolean isEmpty() {
        return lines.isEmpty();
    }

    /// The published bundle: `keys` on the first line, the chain below.
    public static String bundle(MemberKeys keys, AccountChain chain) {
        String c = chain == null ? "" : chain.serialize();
        return c.length() == 0 ? keys.serialize() : keys.serialize() + "\n" + c;
    }

    /// The keys line of a published bundle.
    public static String keysLine(String bundle) {
        int nl = bundle == null ? -1 : bundle.indexOf('\n');
        return nl < 0 ? bundle : bundle.substring(0, nl);
    }

    /// The keys lines of a published bundle: one for each device of the account the server
    /// keeps, in the order they first asked.
    ///
    /// #### Parameters
    ///
    /// - `bundle`: the bundle, or null
    ///
    /// #### Returns
    ///
    /// the lines, empty for none
    public static List<String> keysLines(String bundle) {
        List<String> out = new ArrayList<String>();
        int at = 0;
        while (bundle != null && at < bundle.length()) {
            int end = bundle.indexOf('\n', at);
            if (end < 0) {
                end = bundle.length();
            }
            String l = bundle.substring(at, end);
            if (l.length() > 0 && !l.startsWith("D1\t")) {
                out.add(l);
            }
            at = end + 1;
        }
        return out;
    }

    /// The chain lines of a published bundle, or "" when it carries none.
    public static String chainText(String bundle) {
        int nl = bundle == null ? -1 : bundle.indexOf('\n');
        return nl < 0 ? "" : bundle.substring(nl + 1);
    }

    /// The six digit code both devices show while one approves the other. It is
    /// derived from the new device's own keys, so a server substituting keys makes
    /// the two screens disagree.
    public static String approvalCode(MemberKeys device) {
        byte[] h = Hash.sha256(Envelope.utf8("A1\n" + device.serializeBase()));
        int v = ((h[0] & 0xff) << 16 | (h[1] & 0xff) << 8 | (h[2] & 0xff)) % 1000000;
        return String.valueOf(v + 1000000).substring(1);
    }

    /// The trust a valid chain establishes, or null when it has no single valid root.
    public Trust verify() {
        List<String[]> certs = new ArrayList<String[]>();
        String root = null;
        for (String l : lines) {
            String[] f = Envelope.fields(l, 8);
            if (f == null || !account.equals(f[2]) || !signatureValid(f)) {
                continue;
            }
            if (ROOT.equals(f[1])) {
                if (!f[3].startsWith(keyId(f[6]) + ".")) {
                    continue;
                }
                if (root != null && !root.equals(f[6])) {
                    return null;
                }
                root = f[6];
            }
            certs.add(f);
        }
        if (root == null) {
            return null;
        }
        Map<String, Long> revoked = new HashMap<String, Long>();
        Trust t = trusted(certs, root, revoked);
        for (int round = 0; round <= certs.size(); round++) {
            Map<String, Long> next = new HashMap<String, Long>();
            for (String[] f : certs) {
                // The root device answers only to itself and the recovery key: a device
                // it vouched for revoking it would undo its own vouch, and the result
                // would depend on which of the two counted first.
                boolean ofRoot = idOf(f[3]).equals(keyId(t.getRoot()));
                boolean issuer = ofRoot ? t.getRoot().equals(f[6]) || t.recovery.contains(f[6]) : t.canIssue(f[6]);
                if (REV.equals(f[1]) && issuer) {
                    String id = idOf(f[3]);
                    long when = time(f);
                    Long had = next.get(id);
                    next.put(id, had == null || when < had.longValue() ? Long.valueOf(when) : had);
                }
            }
            if (next.equals(revoked)) {
                break;
            }
            revoked = next;
            t = trusted(certs, root, revoked);
        }
        return t;
    }

    private static Trust trusted(List<String[]> certs, String firstRoot, Map<String, Long> revoked) {
        // Follow the root through RR handovers, each later than the last; recovery
        // keys certified by any root on the way stay able to vouch and hand over.
        String root = firstRoot;
        String rootDigest = null;
        long since = Long.MIN_VALUE;
        Set<String> lineage = new HashSet<String>();
        Set<String> recovery = new HashSet<String>();
        lineage.add(root);
        for (int step = 0; step <= certs.size(); step++) {
            for (String[] f : certs) {
                if (RK.equals(f[1]) && lineage.contains(f[6])) {
                    recovery.add(f[3]);
                }
            }
            String[] best = null;
            for (String[] f : certs) {
                if (!RR.equals(f[1]) || time(f) <= since || lineage.contains(idOf(f[3]))) {
                    continue;
                }
                Long rev = revoked.get(keyId(root));
                boolean byRoot = root.equals(f[6]) && (rev == null || time(f) < rev.longValue());
                if ((byRoot || recovery.contains(f[6])) && (best == null || time(f) < time(best))) {
                    best = f;
                }
            }
            if (best == null) {
                break;
            }
            root = idOf(best[3]);
            rootDigest = digestOf(best[3]);
            since = time(best);
            lineage.add(root);
        }
        Trust t = new Trust(root, recovery, revoked.containsKey(keyId(root)));
        if (rootDigest != null && !t.rootRevoked) {
            t.devices.put(keyId(root), rootDigest);
        }
        boolean grew = true;
        while (grew) {
            grew = false;
            for (String[] f : certs) {
                boolean device = ROOT.equals(f[1]) || DEV.equals(f[1]);
                String id = idOf(f[3]);
                if (device && !revoked.containsKey(id) && !t.devices.containsKey(id) && t.canIssue(f[6])) {
                    t.devices.put(id, digestOf(f[3]));
                    grew = true;
                }
            }
        }
        return t;
    }

    private static long time(String[] f) {
        try {
            return Long.parseLong(f[4]);
        } catch (NumberFormatException e) {
            return Long.MAX_VALUE;
        }
    }

    private void add(String kind, String subject, Signer issuer) {
        String time = String.valueOf(System.currentTimeMillis());
        String alg = String.valueOf(issuer.algorithm());
        String key = Base64.encodeNoNewline(issuer.publicKey());
        String sig = Base64.encodeNoNewline(issuer.sign(Envelope.utf8(
                statement(kind, account, subject, time, alg, key))));
        lines.add("D1\t" + kind + "\t" + account + "\t" + subject + "\t" + time + "\t" + alg + "\t" + key + "\t"
                + sig);
    }

    private static boolean signatureValid(String[] f) {
        int alg = Envelope.parseInt(f[5]);
        byte[] key = Envelope.b64(f[6]);
        byte[] sig = Envelope.b64(f[7]);
        return alg == HybridSigner.ALGORITHM && key != null && sig != null
                && HybridSigner.verify(alg, key, Envelope.utf8(statement(f[1], f[2], f[3], f[4], f[5], f[6])), sig);
    }

    private static String statement(String kind, String account, String subject, String time, String alg,
            String key) {
        return "D1\n" + kind + "\n" + account + "\n" + subject + "\n" + time + "\n" + alg + "\n" + key;
    }

    static String deviceSubject(MemberKeys k) {
        return hex(Hash.sha256(k.signPublic)) + "." + digest(k);
    }

    static String digest(MemberKeys k) {
        return hex(Hash.sha256(Envelope.utf8(k.serializeBase())));
    }

    static String keyId(String keyB64) {
        byte[] k = Envelope.b64(keyB64);
        return k == null ? "" : hex(Hash.sha256(k));
    }

    private static String idOf(String subject) {
        int dot = subject.indexOf('.');
        return dot < 0 ? subject : subject.substring(0, dot);
    }

    private static String digestOf(String subject) {
        int dot = subject.indexOf('.');
        return dot < 0 ? "" : subject.substring(dot + 1);
    }

    static String hex(byte[] h) {
        StringBuilder sb = new StringBuilder();
        for (byte x : h) {
            int b = x & 0xff;
            sb.append("0123456789abcdef".charAt(b >> 4)).append("0123456789abcdef".charAt(b & 15));
        }
        return sb.toString();
    }

    /// What a valid chain vouches for: the root key and the trusted devices.
    public static final class Trust {
        private final String root;
        private final Set<String> recovery;
        final boolean rootRevoked;
        final Map<String, String> devices = new HashMap<String, String>();

        Trust(String root, Set<String> recovery, boolean rootRevoked) {
            this.root = root;
            this.recovery = recovery;
            this.rootRevoked = rootRevoked;
        }

        /// The account root's public signing key, base64: what members pin.
        public String getRoot() {
            return root;
        }

        /// True when `keys` are the current keys of a trusted, unrevoked device.
        public boolean accepts(MemberKeys keys) {
            String d = devices.get(hex(Hash.sha256(keys.signPublic)));
            return d != null && d.equals(digest(keys));
        }

        /// True when the chain certifies a recovery key.
        public boolean hasRecovery() {
            return !recovery.isEmpty();
        }

        /// The number of trusted devices.
        public int deviceCount() {
            return devices.size();
        }

        boolean canIssue(String keyB64) {
            return root.equals(keyB64) && !rootRevoked || recovery.contains(keyB64) || devices.containsKey(keyId(keyB64));
        }
    }
}
