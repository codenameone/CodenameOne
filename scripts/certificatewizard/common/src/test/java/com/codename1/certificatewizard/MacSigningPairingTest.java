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
package com.codename1.certificatewizard;

import com.codename1.certificatewizard.api.SigningState;
import com.codename1.certificatewizard.api.WizardDecisions;
import com.codename1.certificatewizard.project.SigningAssetInstaller;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// A Mac build is signed by two certificates and the project has to name both. A project that
/// held one of them, or named an identity the PKCS#12 did not contain, looked configured and
/// failed on the build server.
class MacSigningPairingTest {
    private static final long DAY = 86400000L;

    @Test
    void eachApplicationCertificateHasItsInstallerType() {
        assertEquals("MAC_INSTALLER_DISTRIBUTION", WizardDecisions.installerCertificateType("MAC_APP_DISTRIBUTION"));
        assertEquals("MAC_INSTALLER_DISTRIBUTION", WizardDecisions.installerCertificateType("DISTRIBUTION"));
        assertEquals("DEVELOPER_ID_INSTALLER", WizardDecisions.installerCertificateType("DEVELOPER_ID_APPLICATION"));
        assertNull(WizardDecisions.installerCertificateType("IOS_DISTRIBUTION"));
        assertNull(WizardDecisions.installerCertificateType("MAC_INSTALLER_DISTRIBUTION"));
    }

    @Test
    void onlyTheAppStoreRequiresAPackage() {
        assertTrue(WizardDecisions.installerRequired("MAC_APP_STORE"));
        assertFalse(WizardDecisions.installerRequired("MAC_CATALYST_APP_STORE"));
        assertFalse(WizardDecisions.installerRequired("MAC_APP_DIRECT"));
        assertFalse(WizardDecisions.installerRequired("MAC_APP_DEVELOPMENT"));
        assertFalse(WizardDecisions.installerRequired("IOS_APP_STORE"));
    }

    @Test
    void theInstallerIsTheUsableOneOfTheRightType() {
        long now = System.currentTimeMillis();
        List<SigningState.Certificate> certs = new ArrayList<SigningState.Certificate>();
        SigningState.Certificate app = cert(1L, "MAC_APP_DISTRIBUTION", now + 300 * DAY, "ACTIVE", true);
        certs.add(app);
        certs.add(cert(2L, "MAC_INSTALLER_DISTRIBUTION", now + 300 * DAY, "ACTIVE", false));
        certs.add(cert(3L, "MAC_INSTALLER_DISTRIBUTION", now - DAY, "ACTIVE", true));
        certs.add(cert(4L, "MAC_INSTALLER_DISTRIBUTION", now + 100 * DAY, "REVOKED", true));
        certs.add(cert(5L, "DEVELOPER_ID_INSTALLER", now + 300 * DAY, "ACTIVE", true));
        assertNull(WizardDecisions.installerFor(state(certs), app),
                "no private key, expired, revoked and the other channel's are all unusable");
        certs.add(cert(6L, "MAC_INSTALLER_DISTRIBUTION", now + 100 * DAY, "ACTIVE", true));
        certs.add(cert(7L, "MAC_INSTALLER_DISTRIBUTION", now + 200 * DAY, "ACTIVE", true));
        assertEquals(Long.valueOf(7L), WizardDecisions.installerFor(state(certs), app).id());
        SigningState.Certificate direct = cert(8L, "DEVELOPER_ID_APPLICATION", now + 300 * DAY, "ACTIVE", true);
        assertEquals(Long.valueOf(5L), WizardDecisions.installerFor(state(certs), direct).id());
    }

    /// The identity hint has to be the name codesign finds in the keychain. The builder's
    /// default for the App Store is "Apple Distribution", which a Mac App Distribution
    /// certificate is not.
    @Test
    void identityNamesAreTheKeychainNames() {
        assertEquals("3rd Party Mac Developer Application", WizardDecisions.signingIdentityName("MAC_APP_DISTRIBUTION"));
        assertEquals("Apple Distribution", WizardDecisions.signingIdentityName("DISTRIBUTION"));
        assertEquals("3rd Party Mac Developer Installer", WizardDecisions.signingIdentityName("MAC_INSTALLER_DISTRIBUTION"));
        assertEquals("Developer ID Application", WizardDecisions.signingIdentityName("DEVELOPER_ID_APPLICATION"));
        assertEquals("Developer ID Installer", WizardDecisions.signingIdentityName("DEVELOPER_ID_INSTALLER"));
    }

    @Test
    void anAppStoreInstallWritesEverythingTheBuildReads() throws IOException {
        File settings = settings("codename1.packageName=com.example.notes\n");
        SigningAssetInstaller.applyMacCertificate(settings.getAbsolutePath(), "/c/mac.p12", "pw", "/c/mac.provisionprofile",
                "appStore", "com.example.notes", "3rd Party Mac Developer Application",
                "3rd Party Mac Developer Installer");
        Properties p = load(settings);
        assertEquals("/c/mac.p12", p.getProperty("codename1.mac.certificate"));
        assertEquals("pw", p.getProperty("codename1.mac.certificatePassword"));
        assertEquals("/c/mac.provisionprofile", p.getProperty("codename1.mac.provision"));
        assertEquals("appStore", p.getProperty("codename1.arg.macos.distribution"));
        assertEquals("manual", p.getProperty("codename1.arg.macos.signing.style"));
        assertEquals("com.example.notes", p.getProperty("codename1.arg.macos.bundleId"));
        assertEquals("3rd Party Mac Developer Application",
                p.getProperty("codename1.arg.macos.signingIdentity.appStore"));
        assertEquals("3rd Party Mac Developer Installer",
                p.getProperty("codename1.arg.macos.signingIdentity.installer.appStore"));
        assertNull(p.getProperty("codename1.arg.macNative.enabled"),
                "the Catalyst switch is not this install's to turn on");
    }

    /// A second install without an installer must not leave the first one's name behind, and
    /// must not touch the other channel or a Catalyst switch the project already had.
    @Test
    void aLaterInstallClearsAStaleInstallerAndKeepsTheOtherChannel() throws IOException {
        File settings = settings("codename1.arg.macNative.enabled=true\n"
                + "codename1.arg.macos.signingIdentity.installer.developerID=Developer ID Installer\n"
                + "codename1.arg.macos.signingIdentity.appStore=Apple Distribution\n");
        SigningAssetInstaller.applyMacCertificate(settings.getAbsolutePath(), "/c/d.p12", "pw", "/c/d.provisionprofile",
                "developerID", "com.example.notes", "Developer ID Application", null);
        Properties p = load(settings);
        assertEquals("", p.getProperty("codename1.arg.macos.signingIdentity.installer.developerID"));
        assertEquals("Developer ID Application", p.getProperty("codename1.arg.macos.signingIdentity.developerID"));
        assertEquals("Apple Distribution", p.getProperty("codename1.arg.macos.signingIdentity.appStore"));
        assertEquals("true", p.getProperty("codename1.arg.macNative.enabled"));
    }

    /// The Catalyst slice is built by the iOS build, which reads the macNative names and has
    /// no fallback to the macos ones.
    @Test
    void aCatalystInstallWritesTheHintsTheCatalystSliceReads() throws IOException {
        File settings = settings("codename1.packageName=com.example.notes\n");
        SigningAssetInstaller.applyMacCatalystCertificate(settings.getAbsolutePath(), "/c/c.p12", "pw",
                "/c/c.provisionprofile", "developerID", "Developer ID Application");
        Properties p = load(settings);
        assertEquals("/c/c.p12", p.getProperty("codename1.mac.certificate"));
        assertEquals("true", p.getProperty("codename1.arg.macNative.enabled"));
        assertEquals("developerID", p.getProperty("codename1.arg.macNative.distribution"));
        assertEquals("Developer ID Application",
                p.getProperty("codename1.arg.macNative.signingIdentity.developerID"));
        assertNull(p.getProperty("codename1.arg.macos.distribution"));
        assertNull(p.getProperty("codename1.arg.macos.bundleId"));
    }

    /// The signing service pairs an installer with three application types and refuses any
    /// other, so asking for one beside a G2 certificate would fail the whole install.
    @Test
    void noInstallerIsPairedWithATypeTheServiceRefuses() {
        assertNull(WizardDecisions.installerCertificateType("DEVELOPER_ID_APPLICATION_G2"));
        assertEquals("DEVELOPER_ID_INSTALLER", WizardDecisions.installerCertificateType("DEVELOPER_ID_APPLICATION"));
    }

    private static SigningState.Certificate cert(long id, String type, long expires, String status, boolean key) {
        return new SigningState.Certificate(id, "CERT" + id, type, type, "SER" + id, expires, status, key);
    }

    private static SigningState state(List<SigningState.Certificate> certs) {
        return new SigningState(new SigningState.Credential(true, "KEY", "ISSUER"), certs, null, null, null, null, null);
    }

    private static File settings(String content) throws IOException {
        File f = File.createTempFile("cw-mac-pairing", ".properties");
        f.deleteOnExit();
        FileOutputStream out = new FileOutputStream(f);
        try {
            out.write(content.getBytes("UTF-8"));
        } finally {
            out.close();
        }
        return f;
    }

    private static Properties load(File f) throws IOException {
        Properties p = new Properties();
        FileInputStream in = new FileInputStream(f);
        try {
            p.load(in);
        } finally {
            in.close();
        }
        return p;
    }
}
