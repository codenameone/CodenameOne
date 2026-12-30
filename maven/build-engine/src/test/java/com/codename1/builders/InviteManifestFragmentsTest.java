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
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies the App Links intent filter injected for the
 * {@code com.codename1.analytics.invite} API, and in particular the
 * quote-delimited duplicate suppression that keeps a developer's own filter
 * for a DIFFERENT host from suppressing ours.
 */
class InviteManifestFragmentsTest {

    private static final String HOST = "cloud.codenameone.com";

    private static String receivingFilter(String data) {
        return "<intent-filter android:autoVerify=\"true\">"
                + "<action android:name=\"android.intent.action.VIEW\" />"
                + "<category android:name=\"android.intent.category.DEFAULT\" />"
                + "<category android:name=\"android.intent.category.BROWSABLE\" />"
                + data + "</intent-filter>";
    }

    @Test
    void filterCarriesAutoVerifyAndTheInvitePath() {
        String out = InviteManifestFragments.injectAppLinks("", HOST, null);
        // autoVerify is what makes Android open the app rather than showing a
        // disambiguation dialog, and it is the whole point of the filter.
        assertTrue(out.contains("android:autoVerify=\"true\""), out);
        assertTrue(out.contains("android:name=\"android.intent.action.VIEW\""), out);
        assertTrue(out.contains("android:name=\"android.intent.category.BROWSABLE\""), out);
        assertTrue(out.contains("android:scheme=\"https\""), out);
        assertTrue(out.contains("android:host=\"" + HOST + "\""), out);
        assertTrue(out.contains("android:pathPrefix=\"/i/\""), out);
    }

    @Test
    void aDevelopersOwnFilterIsPreservedAndOursIsAppended() {
        String existing = "<intent-filter>"
                + "<action android:name=\"android.intent.action.VIEW\" />"
                + "<data android:scheme=\"myapp\" />"
                + "</intent-filter>";
        String out = InviteManifestFragments.injectAppLinks(existing, HOST, null);
        assertTrue(out.startsWith(existing), "the developer's filter must survive verbatim");
        assertTrue(out.contains("android:host=\"" + HOST + "\""), out);
    }

    @Test
    void anAlreadyDeclaredHostIsNotDeclaredTwice() {
        String existing = InviteManifestFragments.injectAppLinks("", HOST, null);
        String out = InviteManifestFragments.injectAppLinks(existing, HOST, null);
        assertEquals(existing, out, "the host was declared a second time");
    }

    @Test
    void aDifferentHostThatContainsOursDoesNotSuppressIt() {
        // The trap this test exists for: a plain contains(host) check reads
        // android:host="staging.cloud.codenameone.com" as already declaring
        // cloud.codenameone.com, so a developer with a staging filter would
        // silently ship without the production one and every invite link would
        // open the browser.
        String existing = "<intent-filter android:autoVerify=\"true\">"
                + "<data android:scheme=\"https\" "
                + "android:host=\"staging.cloud.codenameone.com\" "
                + "android:pathPrefix=\"/i/\" />"
                + "</intent-filter>";
        assertFalse(InviteManifestFragments.declaresHost(existing, HOST),
                "a longer host must not read as ours");
        String out = InviteManifestFragments.injectAppLinks(existing, HOST, null);
        assertTrue(out.contains("android:host=\"" + HOST + "\""),
                "the production filter was suppressed by a staging one");
    }

    @Test
    void aHostThatIsAPrefixOfOursDoesNotSuppressItEither() {
        String existing = "<data android:host=\"codenameone.com\" />";
        assertFalse(InviteManifestFragments.declaresHost(existing, HOST));
    }

    @Test
    void anUnrelatedPathOnTheSameHostDoesNotSuppressTheInviteFilter() {
        // The host alone used to settle it, so an application that already
        // routed cloud.codenameone.com/account/ never got an invite filter and
        // every invite link opened the browser.
        String existing = "<intent-filter>"
                + "<data android:scheme=\"https\" "
                + "android:host=\"" + HOST + "\" "
                + "android:pathPrefix=\"/account/\" />"
                + "</intent-filter>";
        assertFalse(InviteManifestFragments.declaresInviteLinks(existing, HOST, "acme"),
                "an unrelated path must not read as covering the invite links");
        String out = InviteManifestFragments.injectAppLinks(existing, HOST, "acme");
        assertTrue(out.contains("android:pathPrefix=\"/i/acme/\""),
                "the invite filter was suppressed by an unrelated path");
    }

    @Test
    void aBroaderPrefixOnTheSameHostDoesCoverTheInviteLinks() {
        String existing = receivingFilter("<data android:scheme=\"https\" android:host=\""
                + HOST + "\" android:pathPrefix=\"/i/\" />");
        assertTrue(InviteManifestFragments.declaresInviteLinks(existing, HOST, "acme"),
                "/i/ accepts /i/acme/<code> and needs no second filter");
        assertEquals(existing, InviteManifestFragments.injectAppLinks(existing, HOST, "acme"));
    }

    @Test
    void anotherAppsSlugDoesNotCoverOurs() {
        String existing = "<data android:scheme=\"https\" android:host=\"" + HOST + "\" "
                + "android:pathPrefix=\"/i/other/\" />";
        assertFalse(InviteManifestFragments.declaresInviteLinks(existing, HOST, "acme"));
    }

    @Test
    void aHostFilterWithNoPathAtAllCoversEveryPathOnIt() {
        String existing = receivingFilter("<data android:scheme=\"https\" android:host=\""
                + HOST + "\" />");
        assertTrue(InviteManifestFragments.declaresInviteLinks(existing, HOST, "acme"));
    }

    @Test
    void hostAndPathMustCoincideInOneFilter() {
        // Two filters, neither of which opens an invite link: ours on the right
        // host but a different path, and the right path on a different host.
        // Searched across the whole hint value they answered yes between them
        // and suppressed the filter that was actually needed.
        String existing = "<intent-filter>"
                + "<data android:scheme=\"https\" android:host=\"" + HOST + "\" "
                + "android:pathPrefix=\"/account/\" /></intent-filter>"
                + "<intent-filter>"
                + "<data android:scheme=\"https\" android:host=\"other.example.com\" "
                + "android:pathPrefix=\"/i/\" /></intent-filter>";
        assertFalse(InviteManifestFragments.declaresInviteLinks(existing, HOST, "acme"),
                "coverage was claimed by two filters that each fail on their own");
        String out = InviteManifestFragments.injectAppLinks(existing, HOST, "acme");
        assertTrue(out.contains("android:pathPrefix=\"/i/acme/\""),
                "the invite filter was suppressed across two unrelated filters");
    }

    @Test
    void oneFilterThatReallyCoversThemIsStillRecognized() {
        String existing = receivingFilter("<data android:scheme=\"https\" "
                + "android:host=\"other.example.com\" android:pathPrefix=\"/x/\" />")
                + receivingFilter("<data android:scheme=\"https\" android:host=\"" + HOST
                + "\" android:pathPrefix=\"/i/\" />");
        assertTrue(InviteManifestFragments.declaresInviteLinks(existing, HOST, "acme"));
        assertEquals(existing, InviteManifestFragments.injectAppLinks(existing, HOST, "acme"));
    }

    @Test
    void anEmptyHostInjectsNothing() {
        assertEquals("", InviteManifestFragments.injectAppLinks("", "", null));
        assertEquals("", InviteManifestFragments.injectAppLinks("", null, null));
        assertEquals("x", InviteManifestFragments.injectAppLinks("x", null, null));
    }

    @Test
    void aSlugScopesTheFilterToThisAppAlone() {
        // The link domain is shared by every invite-enabled app, so a bare /i/
        // prefix makes all of them eligible handlers for every invite url and
        // Android shows a chooser or opens the wrong one. This is the Android
        // twin of the apple-app-site-association collision.
        String out = InviteManifestFragments.injectAppLinks("", HOST, "acme");
        assertTrue(out.contains("android:pathPrefix=\"/i/acme/\""), out);
        assertFalse(out.contains("android:pathPrefix=\"/i/\""), out);
    }

    @Test
    void withoutASlugTheBroadFilterIsStillEmitted() {
        // A filter matching nothing would be worse than a broad one: the app
        // would never open its own links at all.
        String out = InviteManifestFragments.injectAppLinks("", HOST, "");
        assertTrue(out.contains("android:pathPrefix=\"/i/\""), out);
    }

    @Test
    void aCustomHostIsHonoured() {
        String out = InviteManifestFragments.injectAppLinks("", "links.example.com", null);
        assertTrue(out.contains("android:host=\"links.example.com\""), out);
        assertFalse(out.contains(HOST), out);
    }

    @Test
    void anHttpOnlyFilterDoesNotCoverOurHttpsLinks() {
        // The links this builder generates are https. An http-only filter on
        // the same host and path claims nothing about them, and treating it as
        // coverage suppressed the generated filter -- so every invite link kept
        // opening the browser, which is the exact symptom the filter exists to
        // prevent.
        String existing = "<intent-filter>"
                + "<data android:scheme=\"http\" android:host=\"" + HOST + "\" "
                + "android:pathPrefix=\"/i/\" /></intent-filter>";
        assertFalse(InviteManifestFragments.declaresInviteLinks(existing, HOST, "acme"));
        String out = InviteManifestFragments.injectAppLinks(existing, HOST, "acme");
        assertTrue(out.contains("android:scheme=\"https\""),
                "the https filter was suppressed by an http-only one");
    }

    @Test
    void aFilterNamingNoSchemeAtAllCoversNothing() {
        // Android requires a scheme before a host is considered, so a data
        // element without one matches no url whatsoever.
        String existing = "<intent-filter>"
                + "<data android:host=\"" + HOST + "\" "
                + "android:pathPrefix=\"/i/\" /></intent-filter>";
        assertFalse(InviteManifestFragments.declaresInviteLinks(existing, HOST, "acme"));
    }
    @Test
    void aSlugWithStraySpaceStillMatchesTheLinksTheAppMints() {
        // The generated startup code stores invite.slug trimmed, so a hint
        // written with a space around it made the app mint /i/<trimmed>/<code>
        // while the manifest's pathPrefix kept the space. A link that does not
        // match the filter opens the browser instead of the app, and nothing
        // reports it: the build succeeds and the filter is right there.
        String out = InviteManifestFragments.injectAppLinks("", HOST, "  acme  ");
        assertTrue(out.contains("android:pathPrefix=\"/i/acme/\""),
                "the filter kept the whitespace the app trims: " + out);
        assertFalse(out.contains("/i/  acme"),
                "the untrimmed slug reached the manifest: " + out);
    }

    @Test
    void theShortFilterTakesInvitesAndLeavesTheInstallPageToTheBrowser() {
        String xml = InviteManifestFragments.injectShortLinks("", "cn1.co", "acme");
        assertTrue(xml.contains("android:host=\"cn1.co\""));
        String attr = "android:pathPattern=\"";
        int at = xml.indexOf(attr) + attr.length();
        String pattern = xml.substring(at, xml.indexOf('"', at));
        assertTrue("/acme/ABC123xxxxxxxxxxxxxxxx".matches(pattern));
        assertFalse("/acme".matches(pattern));
        assertFalse("/acme/qr.svg".matches(pattern));
        assertFalse("/other/ABC123xxxxxxxxxxxxxxxx".matches(pattern));
        assertFalse(xml.contains("pathPrefix"));
        assertEquals(xml, InviteManifestFragments.injectShortLinks(xml, "cn1.co", "acme"));
        String mine = "<intent-filter android:autoVerify=\"true\"><action android:name=\"android.intent.action.VIEW\" />"
                + "<category android:name=\"android.intent.category.DEFAULT\" />"
                + "<category android:name=\"android.intent.category.BROWSABLE\" />"
                + "<data android:scheme=\"https\" android:host=\"cn1.co\" "
                + "android:pathPrefix=\"/%s/\" /></intent-filter>";
        String other = String.format(mine, "account");
        assertEquals(other + xml, InviteManifestFragments.injectShortLinks(other, "cn1.co", "acme"));
        String same = String.format(mine, "acme");
        assertEquals(same, InviteManifestFragments.injectShortLinks(same, "cn1.co", "acme"));
        String http = same.replace("https", "http");
        String inert = same.replace(" android:autoVerify=\"true\"", "");
        assertEquals(inert + xml, InviteManifestFragments.injectShortLinks(inert, "cn1.co", "acme"));
        assertEquals(http + xml, InviteManifestFragments.injectShortLinks(http, "cn1.co", "acme"));
        assertEquals("", InviteManifestFragments.injectShortLinks("", "", "acme"));
    }
}
