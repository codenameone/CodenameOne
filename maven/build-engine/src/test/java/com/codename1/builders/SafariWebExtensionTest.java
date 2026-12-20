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

import org.junit.Assume;
import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * The Safari web extension target, added to the macOS translator's own project template.
 * Whether Xcode builds the result is checked by a real macOS build; this holds the structure.
 */
public class SafariWebExtensionTest {

    private static String template() throws Exception {
        File f = new File("../../vm/ByteCodeTranslator/src/template-macos/template.xcodeproj/project.pbxproj");
        Assume.assumeTrue("macOS template not in this checkout", f.isFile());
        return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
    }

    private static String added() throws Exception {
        return SafariWebExtension.addTarget(template(), "template",
                Arrays.asList("app/", "background.js", "manifest.json"), "com.example.app.SafariExtension",
                "12.0", "");
    }

    @Test
    public void addsAnAppExtensionTarget() throws Exception {
        String pbx = added();
        assertTrue(pbx.contains("productType = \"com.apple.product-type.app-extension\";"));
        assertTrue(pbx.contains("PRODUCT_BUNDLE_IDENTIFIER = com.example.app.SafariExtension;"));
        assertTrue(pbx.contains("SafariServices"));
        assertTrue(pbx.contains("SKIP_INSTALL = YES;"));
        assertTrue(pbx.contains("CODE_SIGN_ENTITLEMENTS = \"template-safari/SafariExtension.entitlements\";"));
        // A provisioning profile of its own, so the project-wide one never reaches it.
        assertEquals(2, count(pbx, "PROVISIONING_PROFILE_SPECIFIER = \"\";") - count(template(),
                "PROVISIONING_PROFILE_SPECIFIER = \"\";"));
    }

    @Test
    public void appEmbedsAndDependsOnIt() throws Exception {
        String pbx = added();
        String host = SafariWebExtension.nativeTargetId(pbx, "template");
        String ext = SafariWebExtension.nativeTargetId(pbx, "templateSafariExtension");
        assertFalse(ext == null);
        String hostBody = between(pbx, host + " /* template */ = {", "productType");
        assertTrue(hostBody.contains("Embed Foundation Extensions"));
        assertTrue(hostBody.contains("PBXTargetDependency"));
        assertTrue(pbx.contains("dstSubfolderSpec = 13;"));
        assertTrue(pbx.contains("settings = {ATTRIBUTES = (RemoveHeadersOnCopy, ); };"));
        assertTrue(between(pbx, "targets = (", ");").contains(ext));
    }

    @Test
    public void resourcesSitAtTheRootOfTheExtension() throws Exception {
        String pbx = added();
        assertTrue(pbx.contains("lastKnownFileType = folder; path = app;"));
        assertTrue(pbx.contains("path = manifest.json;"));
        assertTrue(pbx.contains("manifest.json in Resources"));
    }

    @Test
    public void identifiersAreUniqueAndBracesBalance() throws Exception {
        String pbx = added();
        Matcher m = Pattern.compile("\\n\\t\\t([0-9A-F]{24}) (/\\*[^*]*\\*/ )?= \\{").matcher(pbx);
        java.util.Set<String> seen = new java.util.HashSet<String>();
        while (m.find()) {
            assertTrue("defined twice: " + m.group(1), seen.add(m.group(1)));
        }
        assertEquals(count(pbx, "{"), count(pbx, "}"));
        assertEquals(count(pbx, "("), count(pbx, ")"));
    }

    @Test
    public void targetSettingReachesOnlyThatTarget() throws Exception {
        String pbx = SafariWebExtension.setTargetSetting(added(), "template", "PRODUCT_BUNDLE_IDENTIFIER", "com.example.app");
        assertEquals(2, count(pbx, "PRODUCT_BUNDLE_IDENTIFIER = com.example.app;"));
        assertEquals(2, count(pbx, "PRODUCT_BUNDLE_IDENTIFIER = com.example.app.SafariExtension;"));
        String again = SafariWebExtension.setTargetSetting(pbx, "template", "PRODUCT_BUNDLE_IDENTIFIER", "com.example.other");
        assertEquals(0, count(again, "PRODUCT_BUNDLE_IDENTIFIER = com.example.app;"));
        assertEquals(2, count(again, "PRODUCT_BUNDLE_IDENTIFIER = com.example.other;"));
    }

    @Test
    public void principalClassIsTheObjectiveCHandler() {
        assertTrue(SafariWebExtension.infoPlist().contains("<string>com.apple.Safari.web-extension</string>"));
        assertTrue(SafariWebExtension.infoPlist().contains("<string>SafariWebExtensionHandler</string>"));
        assertTrue(SafariWebExtension.entitlements().contains("com.apple.security.app-sandbox"));
        assertTrue(SafariWebExtension.handlerSource().contains("completeRequestReturningItems"));
    }

    @Test
    public void iosRubyAddsFolderReferencesAndEmbedsTheExtension() {
        String rb = SafariWebExtension.iosRuby("App", Arrays.asList("app/", "manifest.json"),
                "com.example.app.SafariExtension", "15.0", "1.0", "7", "1,2", true);
        assertTrue(rb.contains("new_target(:app_extension, 'AppSafariExtension', :ios, '15.0')"));
        assertTrue(rb.contains("new_reference('app')\nref.last_known_file_type = 'folder'"));
        assertTrue(rb.contains("new_reference('manifest.json')\nsafari_target.add_resources"));
        assertTrue(rb.contains("embed_phase.dst_subfolder_spec = \"13\""));
        assertTrue(rb.contains("safari_embed.platform_filter = 'ios'"));
        assertTrue(rb.contains("e.build_settings['PRODUCT_BUNDLE_IDENTIFIER'] = \"com.example.app.SafariExtension\""));
        assertTrue(rb.contains("e.build_settings['CURRENT_PROJECT_VERSION'] = \"7\""));
        assertFalse(SafariWebExtension.iosRuby("App", Arrays.asList("a.js"), "x", "15.0", "1", "1", "1", false)
                .contains("platform_filter"));
        assertFalse(SafariWebExtension.emptyEntitlements().contains("app-sandbox"));
    }

    private static int count(String s, String what) {
        int n = 0;
        for (int i = s.indexOf(what); i >= 0; i = s.indexOf(what, i + what.length())) {
            n++;
        }
        return n;
    }

    private static String between(String s, String a, String b) {
        int i = s.indexOf(a);
        return s.substring(i, s.indexOf(b, i));
    }
}
