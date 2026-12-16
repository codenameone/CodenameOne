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
package com.codenameone.office.crash;

import com.codename1.crash.PiiScrubber;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/// The crash scrubber Quantum Office registers with `CrashProtection`. Core's scrubber
/// shortens e-mail addresses and masks long digit runs; an office suite's exceptions carry
/// more than that -- a failed open names the file, a sync failure names the server and the
/// account -- so this one also masks, in messages, stack frames and the raw stack:
///
/// - absolute file paths (`/Users/...`, `~/...`, `C:\...`, UNC) and `file:` URLs, as `[path]`
/// - file names with a document or image extension, as `[file]`
/// - every URL with a scheme (`https:`, `wss:`, `content:`...), as `[url]`
/// - e-mail addresses, whole, as `[email]`, and a token holding an IPv4 address as `[host]`
/// - the strings `Secrets` names at the moment of the scrub: the open document's title,
///   the signed-in account, the system user name, as `[private]`, each as a whole word
///
/// Stack frames such as `OfficeApp.java:136` are left readable: `.java` and `.kt` are not
/// document extensions, and a frame never starts with a path separator.
public class OfficeCrashScrubber extends PiiScrubber {
    /// Names the private strings to mask, read again on every scrub so a document opened
    /// after the scrubber was registered is masked too.
    public interface Secrets {
        /// Adds each private string known now; nulls and blanks are ignored.
        ///
        /// #### Parameters
        ///
        /// - `out`: the list to add to
        void collect(List<String> out);
    }

    // what a file name ends with that makes it a person's file rather than a source frame
    private static final String[] EXTENSIONS = {
        ".docx", ".doc", ".dotx", ".odt", ".rtf", ".txt", ".md", ".pages", ".pdf", ".epub",
        ".xlsx", ".xlsm", ".xls", ".ods", ".csv", ".tsv", ".numbers",
        ".pptx", ".ppt", ".odp", ".key", ".odg", ".vsdx",
        ".png", ".jpg", ".jpeg", ".gif", ".svg", ".psd", ".sketch", ".fig", ".heic", ".webp",
        ".html", ".htm", ".json", ".xml", ".zip", ".tex", ".mp4", ".mov", ".mp3", ".m4a"
    };
    private static final String DELIMITERS = "\"'(),;<>=[]{}";

    private final Secrets secrets;

    /// A scrubber with no private strings beyond what it recognises by shape.
    public OfficeCrashScrubber() {
        this(null);
    }

    /// A scrubber that also masks what `secrets` names.
    ///
    /// #### Parameters
    ///
    /// - `secrets`: the private strings, or null
    public OfficeCrashScrubber(Secrets secrets) {
        this.secrets = secrets;
    }

    @Override
    public String scrubMessage(String message) {
        if (message == null) {
            return null;
        }
        return super.scrubMessage(mask(message));
    }

    @Override
    public String scrubFrame(String className, String methodName) {
        String m = super.scrubFrame(className, methodName);
        return m == null ? null : mask(m);
    }

    /// Masks the office-specific private data in one string; core's rules are applied after.
    ///
    /// #### Parameters
    ///
    /// - `s`: the text
    ///
    /// #### Returns
    ///
    /// the masked text
    public String mask(String s) {
        String out = maskQuoted(s, '"');
        out = maskQuoted(out, '\'');
        out = maskTokens(out);
        // last: a title with a space in it is not one token
        return maskSecrets(out);
    }

    private String maskSecrets(String s) {
        if (secrets == null) {
            return s;
        }
        List<String> all = new ArrayList<String>();
        try {
            secrets.collect(all);
        } catch (RuntimeException e) {
            // a scrub must never fail: mask what is recognised by shape alone
            return s;
        }
        // longest first, so "Board minutes (copy)" is masked before "Board minutes"
        List<String> sorted = new ArrayList<String>();
        for (String c : all) {
            if (c != null) {
                sorted.add(c.trim());
            }
        }
        Collections.sort(sorted, (x, y) -> y.length() - x.length());
        for (String t : sorted) {
            // a one- or two-letter title would mask every word that contains it
            if (t.length() >= 3) {
                s = replaceIgnoreCase(s, t, "[private]");
            }
        }
        return s;
    }

    /// The host name of a URL, for `Secrets` to mask where an error names a server without
    /// its scheme (`UnknownHostException: office.example.com`).
    ///
    /// #### Parameters
    ///
    /// - `url`: a URL, or null
    ///
    /// #### Returns
    ///
    /// the host, or null
    public static String hostOf(String url) {
        if (url == null) {
            return null;
        }
        int start = url.indexOf("://");
        start = start < 0 ? 0 : start + 3;
        int end = start;
        while (end < url.length() && "/:?#".indexOf(url.charAt(end)) < 0) {
            end++;
        }
        int at = url.lastIndexOf('@', end - 1);
        if (at >= start) {
            start = at + 1;
        }
        return end > start ? url.substring(start, end) : null;
    }

    private static String replaceIgnoreCase(String s, String what, String with) {
        StringBuilder b = null;
        int from = 0;
        int n = what.length();
        for (int i = 0; i + n <= s.length(); i++) {
            if (s.regionMatches(true, i, what, 0, n) && !wordChar(s, i - 1) && !wordChar(s, i + n)) {
                if (b == null) {
                    b = new StringBuilder(s.length());
                }
                b.append(s, from, i).append(with);
                i += n - 1;
                from = i + 1;
            }
        }
        if (b == null) {
            return s;
        }
        b.append(s, from, s.length());
        return b.toString();
    }

    // a secret is masked as a whole word: an account named "ann" leaves "Annotation" alone
    private static boolean wordChar(String s, int i) {
        return i >= 0 && i < s.length() && Character.isLetterOrDigit(s.charAt(i));
    }

    // a quoted span may hold a path or a file name with spaces in it: mask it whole
    private static String maskQuoted(String s, char q) {
        StringBuilder b = new StringBuilder(s.length());
        int i = 0;
        while (i < s.length()) {
            char c = s.charAt(i);
            int end = c == q ? s.indexOf(q, i + 1) : -1;
            if (end > i) {
                String inner = s.substring(i + 1, end);
                String tag = classifyQuoted(inner);
                b.append(q).append(tag == null ? inner : tag).append(q);
                i = end + 1;
            } else {
                b.append(c);
                i++;
            }
        }
        return b.toString();
    }

    private static String classifyQuoted(String inner) {
        String t = inner.trim();
        if (t.length() == 0) {
            return null;
        }
        String tag = classify(t);
        if (tag != null) {
            return tag;
        }
        if (t.indexOf('/') >= 0 || t.indexOf('\\') >= 0) {
            return "[path]";
        }
        return null;
    }

    private static String maskTokens(String s) {
        StringBuilder b = new StringBuilder(s.length());
        int i = 0;
        boolean inPath = false;
        while (i < s.length()) {
            char c = s.charAt(i);
            if (isDelimiter(c)) {
                b.append(c);
                if (!Character.isWhitespace(c)) {
                    inPath = false;
                }
                i++;
                continue;
            }
            int end = i;
            while (end < s.length() && !isDelimiter(s.charAt(end))) {
                end++;
            }
            // trailing punctuation belongs to the sentence, not the token
            int core = end;
            while (core > i && ".:!?".indexOf(s.charAt(core - 1)) >= 0) {
                core--;
            }
            String token = s.substring(i, core);
            String tag = classify(token);
            if (inPath && ("[file]".equals(tag) || tag == null && (token.indexOf('/') >= 0
                    || token.indexOf('\\') >= 0))) {
                // the rest of a path with a space in it: "/Users/jane doe/Documents"
                tag = "";
            }
            if (tag == null) {
                b.append(token);
                inPath = false;
            } else {
                // a path continued past a space is folded into the one tag already written
                if (tag.length() > 0) {
                    b.append(tag);
                } else if (b.length() > 0 && b.charAt(b.length() - 1) == ' ') {
                    b.setLength(b.length() - 1);
                }
                inPath = "[path]".equals(tag) || tag.length() == 0;
            }
            b.append(s, core, end);
            i = end;
        }
        return b.toString();
    }

    private static boolean isDelimiter(char c) {
        return Character.isWhitespace(c) || DELIMITERS.indexOf(c) >= 0;
    }

    // the tag for a token that is private by its shape, or null
    private static String classify(String t) {
        if (t.length() < 2) {
            return null;
        }
        if (t.regionMatches(true, 0, "file:", 0, 5)) {
            return "[path]";
        }
        if (t.regionMatches(true, 0, "mailto:", 0, 7)) {
            return "[email]";
        }
        if (isUrl(t)) {
            return "[url]";
        }
        int at = t.indexOf('@');
        if (at > 0 && t.indexOf('.', at) > at + 1) {
            return "[email]";
        }
        if (isAbsolutePath(t)) {
            return "[path]";
        }
        if (hasDocumentExtension(t)) {
            return "[file]";
        }
        if (hasIpv4(t)) {
            return "[host]";
        }
        return null;
    }

    // four dot-separated groups of digits anywhere in the token: "host/10.0.0.5:443"
    private static boolean hasIpv4(String t) {
        int groups = 0;
        int digits = 0;
        for (int i = 0; i <= t.length(); i++) {
            char c = i < t.length() ? t.charAt(i) : ' ';
            if (c >= '0' && c <= '9') {
                digits++;
                continue;
            }
            boolean group = digits > 0 && digits <= 3;
            if (group && c == '.') {
                groups++;
            } else if (group && groups == 3) {
                return true;
            } else {
                groups = 0;
            }
            digits = 0;
        }
        return false;
    }

    private static boolean isUrl(String t) {
        int sep = t.indexOf("://");
        if (sep <= 0) {
            return false;
        }
        for (int i = 0; i < sep; i++) {
            char c = t.charAt(i);
            boolean ok = c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z' || i > 0
                    && (c >= '0' && c <= '9' || c == '+' || c == '-' || c == '.');
            if (!ok) {
                return false;
            }
        }
        return true;
    }

    private static boolean isAbsolutePath(String t) {
        char c0 = t.charAt(0);
        char c1 = t.charAt(1);
        if (c0 == '/' && c1 != '/' || c0 == '~' && (c1 == '/' || c1 == '\\')) {
            return true;
        }
        if (c0 == '\\' && c1 == '\\') {
            return true;
        }
        boolean letter = c0 >= 'a' && c0 <= 'z' || c0 >= 'A' && c0 <= 'Z';
        return letter && c1 == ':' && t.length() > 2 && (t.charAt(2) == '\\' || t.charAt(2) == '/');
    }

    private static boolean hasDocumentExtension(String t) {
        for (String e : EXTENSIONS) {
            int at = t.length() - e.length();
            if (at > 0 && t.regionMatches(true, at, e, 0, e.length())) {
                return true;
            }
        }
        return false;
    }
}
