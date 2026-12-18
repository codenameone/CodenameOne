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

import java.util.HashMap;
import java.util.Map;

/// Trust on first use for members' published keys, and the safety number two
/// people compare to verify each other. The first keys seen for a member are
/// pinned; a later fetch with different keys is reported as [#CHANGED] and is
/// not re-pinned until the user accepts it with [#accept]. The pins persist as
/// the text of [#serialize()], which the app keeps in local storage.
public final class KeyPins {
    /// Keys seen for the first time, now pinned.
    public static final int NEW = 0;
    /// The pinned keys.
    public static final int SAME = 1;
    /// Keys that differ from the pinned ones: a new device, or a server
    /// substituting keys of its own.
    public static final int CHANGED = 2;

    private final Map<String, String> pins = new HashMap<String, String>();

    /// Checks `keys` against the pin for its member, pinning first sightings.
    public int check(MemberKeys keys) {
        String fp = digest(keys);
        String pinned = pins.get(keys.getMember());
        if (pinned == null) {
            pins.put(keys.getMember(), fp);
            return NEW;
        }
        return pinned.equals(fp) ? SAME : CHANGED;
    }

    /// Whether keys were ever pinned for `member`.
    ///
    /// #### Parameters
    ///
    /// - `member`: the account
    ///
    /// #### Returns
    ///
    /// true once this device has seen their keys
    public boolean knows(String member) {
        return pins.containsKey(member);
    }

    /// Drops the pin for `member`, as when the person declined to trust keys seen for
    /// the first time: the next sighting is a first one again.
    ///
    /// #### Parameters
    ///
    /// - `member`: the account
    public void forget(String member) {
        pins.remove(member);
    }

    /// True when `keys` differ from the pin only because the member replaced a device:
    /// the pinned keys are in their signed history, so continuity is proven by the old
    /// key itself rather than by the server.
    public boolean continues(MemberKeys keys) {
        String pinned = pins.get(keys.getMember());
        if (pinned == null || !keys.verifyHistory()) {
            return false;
        }
        for (MemberKeys r : keys.retired) {
            if (pinned.equals(digest(r))) {
                return true;
            }
        }
        return false;
    }

    /// Checks an account root (see [AccountChain.Trust#getRoot()]) against the root
    /// pinned for `account`, pinning a first sighting. A different root is a
    /// safety-number change: a new account identity, or the server's own. Root pins
    /// are kept under a key starting with TAB, which older pin text never has.
    public int checkRoot(String account, String root) {
        String fp = digestText(root);
        String pinned = pins.get("\t" + account);
        if (pinned == null) {
            pins.put("\t" + account, fp);
            return NEW;
        }
        return pinned.equals(fp) ? SAME : CHANGED;
    }

    /// Whether a root is pinned for `account`.
    public boolean hasRoot(String account) {
        return pins.containsKey("\t" + account);
    }

    /// Pins `root` for `account` after the user accepted the change.
    public void acceptRoot(String account, String root) {
        pins.put("\t" + account, digestText(root));
    }

    /// The safety number of two account roots. Unlike the per-device number it
    /// stays the same when either account approves another device.
    public static String safetyNumber(String rootA, String rootB) {
        return number(rootA.compareTo(rootB) <= 0 ? rootA + "\n" + rootB : rootB + "\n" + rootA);
    }

    /// True when the user accepted exactly `keys` by hand ([#accept]) after
    /// comparing the safety number; a pin taken on trust does not count. Pins nothing.
    public boolean matches(MemberKeys keys) {
        return digest(keys).equals(pins.get("!" + keys.getMember()));
    }

    /// Pins `keys` on the strength of a chain or a signed history, not a person.
    void pin(MemberKeys keys) {
        pins.put(keys.getMember(), digest(keys));
    }

    /// Pins `keys` after the user accepted a change.
    public void accept(MemberKeys keys) {
        pins.put("!" + keys.getMember(), digest(keys));
        pins.put(keys.getMember(), digest(keys));
    }

    /// One `member TAB digest` line per pin.
    public String serialize() {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> e : pins.entrySet()) {
            sb.append(e.getKey()).append('\t').append(e.getValue()).append('\n');
        }
        return sb.toString();
    }

    /// Pins read back from [#serialize()]; malformed lines are skipped.
    public static KeyPins parse(String text) {
        KeyPins p = new KeyPins();
        if (text == null) {
            return p;
        }
        int at = 0;
        while (at < text.length()) {
            int end = text.indexOf('\n', at);
            if (end < 0) {
                end = text.length();
            }
            int tab = text.indexOf('\t', at < end && text.charAt(at) == '\t' ? at + 1 : at);
            if (tab > at && tab < end) {
                p.pins.put(text.substring(at, tab), text.substring(tab + 1, end));
            }
            at = end + 1;
        }
        return p;
    }

    /// The safety number of two members: 60 digits in groups of five, the
    /// same whichever side computes it, that changes when either side's keys
    /// change.
    public static String safetyNumber(MemberKeys a, MemberKeys b) {
        String x = a.serializeBase();
        String y = b.serializeBase();
        return number(x.compareTo(y) <= 0 ? x + "\n" + y : y + "\n" + x);
    }

    private static String number(String joined) {
        byte[] h = Hash.sha256(Envelope.utf8(joined));
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 12; i++) {
            int v = ((h[i * 2] & 0xff) << 8 | (h[i * 2 + 1] & 0xff)) % 100000;
            if (i > 0) {
                sb.append(' ');
            }
            String s = String.valueOf(v + 100000);
            sb.append(s.substring(1));
        }
        return sb.toString();
    }

    private static String digest(MemberKeys keys) {
        return digestText(keys.serializeBase());
    }

    private static String digestText(String text) {
        byte[] h = Hash.sha256(Envelope.utf8(text));
        StringBuilder sb = new StringBuilder();
        for (byte x : h) {
            int b = x & 0xff;
            sb.append(Character.forDigit(b >> 4, 16)).append(Character.forDigit(b & 15, 16));
        }
        return sb.toString();
    }
}
