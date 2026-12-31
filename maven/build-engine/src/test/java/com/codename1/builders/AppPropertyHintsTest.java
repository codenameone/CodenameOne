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

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class AppPropertyHintsTest {

    private static final String BS = "\\";

    private static BuildRequest request(String... pairs) {
        BuildRequest r = new BuildRequest();
        for (int i = 0; i < pairs.length; i += 2) {
            r.putArgument(pairs[i], pairs[i + 1]);
        }
        return r;
    }

    private static String line(String name, String literalBody) {
        return "        Display.getInstance().setProperty(\"" + escaped(name) + "\", \""
                + literalBody.replace(".", BS + "u002e") + "\");\n";
    }

    // a name's dots and capitals, as the stub has them
    private static String escaped(String name) {
        StringBuilder sb = new StringBuilder();
        for (char c : name.toCharArray()) {
            sb.append(c == '.' || c >= 'A' && c <= 'Z' ? BS + "u00" + Integer.toHexString(c) : String.valueOf(c));
        }
        return sb.toString();
    }

    /// The Android builder renames classes, and looks for its own, in generated source as text.
    @Test
    public void aValueThatSpellsAClassNameIsNotOneToTheBuilders() {
        String out = AppPropertyHints.stubProperties(request("appProperties", "k",
                "k", "https://x.example/MainStub/android.support.v4.content.FileProvider"));
        assertFalse(out.contains("MainStub") || out.contains("android.support"), out);
        assertTrue(out.contains(BS + "u004dain" + BS + "u0053tub"), out);
    }

    @Test
    public void nothingListedEmitsNothing() {
        assertEquals("", AppPropertyHints.stubProperties(request("office.google.clientId", "abc")));
        assertEquals("", AppPropertyHints.stubProperties(request("appProperties", " , ")));
    }

    @Test
    public void listedHintsAreStampedInListOrderAndUnsetOnesSkipped() {
        assertEquals(line("office.microsoft.clientId", "m-1") + line("office.google.clientId", "g.apps"),
                AppPropertyHints.stubProperties(request(
                        "appProperties", "office.microsoft.clientId, office.google.clientSecret ,office.google.clientId",
                        "office.google.clientId", " g.apps ",
                        "office.google.clientSecret", "  ",
                        "office.microsoft.clientId", "m-1",
                        "ios.certificatePassword", "never")));
    }

    @Test
    public void onlyListedNamesAreCopied() {
        assertEquals("", AppPropertyHints.stubProperties(request(
                "appProperties", "a.b", "ios.certificatePassword", "secret")));
    }

    @Test
    public void aNameThatCouldBreakTheSourceFailsTheBuild() {
        String[] bad = {"a\"b", "a b", "a\\b", "a);x(", "caf" + (char) 0xe9};
        for (String name : bad) {
            assertThrows(IllegalArgumentException.class,
                    () -> AppPropertyHints.stubProperties(request("appProperties", name, name, "v")), name);
        }
    }

    @Test
    public void valuesAreEscapedIntoAnAsciiLiteral() {
        assertEquals(line("k", "a" + BS + "\"b"), AppPropertyHints.stubProperties(
                request("appProperties", "k", "k", "a\"b")));
        assertEquals(line("k", "a" + BS + BS + "b"), AppPropertyHints.stubProperties(
                request("appProperties", "k", "k", "a\\b")));
        // A value spelling backslash-u stays text: the backslash is doubled first.
        assertEquals(line("k", BS + BS + "u0041"), AppPropertyHints.stubProperties(
                request("appProperties", "k", "k", BS + "u0041")));
        assertEquals(line("k", "a" + BS + "nb"), AppPropertyHints.stubProperties(
                request("appProperties", "k", "k", "a\nb")));
        assertEquals(line("k", "caf" + BS + "u00e9"), AppPropertyHints.stubProperties(
                request("appProperties", "k", "k", "caf" + (char) 0xe9)));
    }

    /// An extension's background never has a display, and these names are handed to it at once.
    @Test
    public void whatNeedsTheDisplayCanBeWrittenApartFromTheRest() {
        BuildRequest r = request("appProperties", "a.url, platformHint.x,blockCopyPaste ,AppArg",
                "a.url", "u", "platformHint.x", "p", "blockCopyPaste", "true", "AppArg", "q");
        String early = AppPropertyHints.stubProperties(r, true, false);
        assertEquals(line("a.url", "u"), early);
        String late = AppPropertyHints.stubProperties(r, false, true);
        assertEquals(line("platformHint.x", "p") + line("blockCopyPaste", "true")
                + line("AppArg", "q"), late);
        assertEquals(early + late, AppPropertyHints.stubProperties(r));
    }

    /// A name that spells a class the AndroidX migration renames is not a class name either.
    @Test
    public void aNameIsNotRewrittenAsSource() {
        String name = "android.support.v4.content.FileProvider";
        assertFalse(AppPropertyHints.stubProperties(request("appProperties", name, name, "x")).contains(name));
    }
}
