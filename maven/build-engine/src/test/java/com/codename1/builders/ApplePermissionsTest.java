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

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Properties;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// What [ApplePermissions] says an application declares, from a class that makes the reference.
class ApplePermissionsTest {

    private static final String APP = "com/acme/app/Main";
    private static final String DEV = "com.apple.developer.";

    @TempDir
    Path classes;

    /// Writes a class calling each `owner#method`, or naming the type for a bare `owner`.
    private void app(String name, String... uses) throws IOException {
        ClassWriter cw = new ClassWriter(0);
        cw.visit(Opcodes.V1_8, Opcodes.ACC_PUBLIC, name, null, "java/lang/Object", null);
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "run", "()V", null, null);
        mv.visitCode();
        for (String use : uses) {
            int hash = use.indexOf('#');
            if (hash < 0) {
                mv.visitTypeInsn(Opcodes.NEW, use);
                mv.visitInsn(Opcodes.POP);
            } else {
                mv.visitMethodInsn(Opcodes.INVOKESTATIC, use.substring(0, hash), use.substring(hash + 1),
                        "()V", false);
            }
        }
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(2, 0);
        mv.visitEnd();
        cw.visitEnd();
        File f = new File(classes.toFile(), name + ".class");
        assertTrue(f.getParentFile().isDirectory() || f.getParentFile().mkdirs());
        Files.write(f.toPath(), cw.toByteArray());
    }

    private static Properties hints(String... pairs) {
        Properties p = new Properties();
        for (int i = 0; i < pairs.length; i += 2) {
            p.setProperty(pairs[i], pairs[i + 1]);
        }
        return p;
    }

    private ApplePermissions.Result ios(String... hints) {
        return ApplePermissions.ios(classes.toFile(), null, hints(hints), "com.acme.app", null);
    }

    private ApplePermissions.Result macos(String... hints) {
        return ApplePermissions.macos(classes.toFile(), null, hints(hints), "com.acme.app", null);
    }

    private static void assertDefault(ApplePermissions.Result r, String key) {
        assertNotNull(r.purposeStrings().get(key), key + " in " + r.purposeStrings().keySet());
        assertTrue(r.purposeStrings().get(key).isBuilderDefault(), key);
        assertFalse(r.purposeStrings().get(key).text().trim().isEmpty(), key);
        assertFalse(r.trace().causesOfEntry(key).isEmpty(), key + " has a cause");
    }

    private static void assertSupplied(ApplePermissions.Result r, String key, String text) {
        assertNotNull(r.purposeStrings().get(key), key + " in " + r.purposeStrings().keySet());
        assertEquals(text, r.purposeStrings().get(key).text());
        assertFalse(r.purposeStrings().get(key).isBuilderDefault(), key);
    }

    private static void assertEntitled(ApplePermissions.Result r, String key, String value) {
        assertEquals(value, r.entitlements().get(key), key + " in " + r.entitlements());
        assertFalse(r.trace().causesOfEntry(key).isEmpty(), key + " has a cause");
    }

    private static void assertRefused(ApplePermissions.Result r, String part) {
        for (String m : r.messages()) {
            if (m.contains(part)) {
                return;
            }
        }
        throw new AssertionError(part + " not in " + r.messages());
    }

    private static boolean caused(ApplePermissions.Result r, String entry, String api, String from) {
        for (PermissionTrace.Cause c : r.trace().causesOfEntry(entry)) {
            if (api.equals(c.api()) && from.equals(c.from())) {
                return true;
            }
        }
        return false;
    }

    @Test
    void nothingUsedDeclaresNothing() throws IOException {
        app(APP, "com/codename1/ui/Form");
        ApplePermissions.Result r = ios();
        assertTrue(r.purposeStrings().isEmpty());
        assertTrue(r.entitlements().isEmpty(), r.entitlements().toString());
        assertTrue(r.backgroundModes().isEmpty());
        assertTrue(r.messages().isEmpty());
        assertTrue(r.notes().isEmpty());
        assertNull(r.watch());
        assertNull(r.tv());
        assertTrue(macos().purposeStrings().isEmpty());
        assertFalse(macos().entitlements().containsKey("com.apple.security.device.camera"));
    }

    @Test
    void missingDirectoriesAreAnEmptyApplication() {
        assertTrue(ApplePermissions.ios(null, null, null, "com.acme.app", null).purposeStrings().isEmpty());
        assertTrue(ApplePermissions.macos(null, null, null, "com.acme.app", null).purposeStrings().isEmpty());
    }

    @Test
    void aSuppliedStringIsKeptVerbatimAndTheCauseNamesTheClass() throws IOException {
        app("com/acme/app/Scan", "com/codename1/camera/Camera#open");
        assertDefault(ios(), "NSCameraUsageDescription");
        ApplePermissions.Result r = ios("ios.NSCameraUsageDescription", "Scan  the label's code");
        assertSupplied(r, "NSCameraUsageDescription", "Scan  the label's code");
        assertTrue(caused(r, "NSCameraUsageDescription", "com/codename1/camera/Camera", "com/acme/app/Scan"),
                r.trace().causesOfEntry("NSCameraUsageDescription").toString());
        boolean hinted = false;
        for (PermissionTrace.Cause c : r.trace().causesOfEntry("NSCameraUsageDescription")) {
            hinted |= "ios.NSCameraUsageDescription".equals(c.hint());
        }
        assertTrue(hinted);
    }

    @Test
    void plistInjectWinsAndIsTheProjectsOwn() throws IOException {
        app(APP, "com/codename1/camera/Camera#open");
        assertSupplied(ios("ios.plistInject",
                "<key>NSCameraUsageDescription</key><string>Mine</string>"), "NSCameraUsageDescription", "Mine");
        assertNull(ios("ios.NSCameraUsageDescription", "false").purposeStrings().get("NSCameraUsageDescription"));
    }

    @Test
    void personalData() throws IOException {
        app(APP, "com/codename1/calendar/LocalCalendarSource", "com/codename1/contacts/ContactsManager");
        ApplePermissions.Result r = ios();
        assertDefault(r, "NSCalendarsFullAccessUsageDescription");
        assertDefault(r, "NSCalendarsWriteOnlyAccessUsageDescription");
        assertDefault(r, "NSCalendarsUsageDescription");
        assertDefault(r, "NSContactsUsageDescription");
        assertNull(r.purposeStrings().get("NSRemindersUsageDescription"));
        assertTrue(caused(r, "NSContactsUsageDescription", "com/codename1/contacts/ContactsManager", APP));
        assertSupplied(ios("ios.NSRemindersUsageDescription", "Tasks"), "NSRemindersUsageDescription", "Tasks");
    }

    @Test
    void healthDemandsItsStringsAndHidesNothingElse() throws IOException {
        app(APP, "com/codename1/health/HealthStore#readSamples", "com/codename1/contacts/ContactsManager");
        ApplePermissions.Result r = ios();
        assertRefused(r, "ios.NSHealthShareUsageDescription");
        assertDefault(r, "NSContactsUsageDescription");
        assertEntitled(r, DEV + "healthkit", "true");
        assertRefused(ios("ios.NSHealthShareUsageDescription", "FALSE", "ios.NSHealthUpdateUsageDescription", "Runs"),
                "ios.NSHealthShareUsageDescription");
        assertTrue(ios("ios.NSHealthShareUsageDescription", "false", "ios.plistInject",
                "<key>NSHealthShareUsageDescription</key><string>Steps</string>").messages().isEmpty());
        assertRefused(ios("ios.NSHealthShareUsageDescription", "Steps", "ios.plistInject",
                "<key>NSHealthShareUsageDescription</key><false/>"), "ios.NSHealthShareUsageDescription");
        r = ios("ios.NSHealthShareUsageDescription", "Steps", "ios.health.backgroundDelivery", "true");
        assertTrue(r.messages().isEmpty(), r.messages().toString());
        assertSupplied(r, "NSHealthShareUsageDescription", "Steps");
        assertTrue(caused(r, "NSHealthShareUsageDescription",
                "com/codename1/health/HealthStore#readSamples", APP));
        assertEntitled(r, DEV + "healthkit.background-delivery", "true");
        assertTrue(ios("ios.NSHealthShareUsageDescription", "Steps",
                "ios.entitlements.com.apple.developer.healthkit", "false").errors().toString().contains("cannot be used without that"));
    }

    @Test
    void homeAndMatter() throws IOException {
        app(APP, "com/codename1/home/HomeAccessory");
        assertRefused(ios(), "ios.NSHomeKitUsageDescription");
        ApplePermissions.Result r = ios("ios.NSHomeKitUsageDescription", "Lights");
        assertSupplied(r, "NSHomeKitUsageDescription", "Lights");
        assertEntitled(r, DEV + "homekit", "true");
        assertFalse(r.entitlements().containsKey(DEV + "matter.allow-setup-payload"));

        app(APP, "com/codename1/home/commissioning/CommissioningRequest");
        r = ios("ios.NSHomeKitUsageDescription", "Lights");
        assertTrue(r.messages().isEmpty(), r.messages().toString());
        assertEntitled(r, DEV + "matter.allow-setup-payload", "true");
        assertEntitled(r, "com.apple.security.application-groups",
                com.codename1.util.MatterExtensionBuilder.defaultAppGroup("com.acme.app"));
        assertDefault(r, "NSBluetoothAlwaysUsageDescription");
        assertDefault(r, "NSLocalNetworkUsageDescription");
        assertEquals(Arrays.asList("bluetooth-central"), r.backgroundModes());
    }

    @Test
    void callsRingThroughPush() throws IOException {
        app(APP, "com/codename1/call/voip/VoipCalls");
        ApplePermissions.Result r = ios("ios.call.video", "true");
        assertDefault(r, "NSMicrophoneUsageDescription");
        assertDefault(r, "NSCameraUsageDescription");
        assertEquals(Arrays.asList("voip", "remote-notification"), r.backgroundModes());
        assertTrue(caused(r, "voip", "com/codename1/call/voip/VoipCalls", APP));
        assertTrue(caused(r, "remote-notification", "com/codename1/call/voip/VoipCalls", APP));
        assertEntitled(r, "aps-environment", "development");
        assertRefused(ios("ios.includePush", "false"), "ios.includePush");
        assertRefused(ios("ios.NSMicrophoneUsageDescription", "false"), "NSMicrophoneUsageDescription");
    }

    @Test
    void callDirectoryHasNoMedia() throws IOException {
        app(APP, "com/codename1/call/directory/CallDirectory");
        ApplePermissions.Result r = ios();
        assertNull(r.purposeStrings().get("NSMicrophoneUsageDescription"));
        assertEntitled(r, "com.apple.security.application-groups",
                com.codename1.util.IOSCallDirectoryExtensionBuilder.defaultAppGroup("com.acme.app"));
    }

    @Test
    void nfcAndCardEmulation() throws IOException {
        app(APP, "com/codename1/nfc/HostCardEmulationService");
        ApplePermissions.Result r = ios("ios.hceAids", "A0, B1");
        assertEntitled(r, DEV + "nfc.readersession.formats", "TAG\nNDEF");
        assertEntitled(r, DEV + "nfc.hce", "true");
        assertEntitled(r, DEV + "nfc.hce.iso7816.select-identifiers", "A0\nB1");
    }

    @Test
    void theNfcTextReachesThePlist() throws IOException {
        app(APP, "com/codename1/nfc/Nfc");
        assertDefault(ios(), "NFCReaderUsageDescription");
        assertSupplied(ios("ios.NFCReaderUsageDescription", "Tap your card"), "NFCReaderUsageDescription", "Tap your card");
        assertDefault(ios("ios.NFCReaderUsageDescription", " "), "NFCReaderUsageDescription");
        assertEquals("INCLUDE_NFCREADER_USAGE", ApplePermissionDecisions.usageDefine("NFCReaderUsageDescription"));
        assertEquals("INCLUDE_CAMERA_USAGE", ApplePermissionDecisions.usageDefine("NSCameraUsageDescription"));
    }

    @Test
    void theBackgroundTextIsNotTheOneForTheOpenApplication() throws IOException {
        ApplePermissions.Result r = ios("ios.locationUsageDescription", "Records your route",
                "ios.NSLocationWhenInUseUsageDescription", "Shows you on the map", "ios.background_modes", "location");
        assertSupplied(r, "NSLocationWhenInUseUsageDescription", "Shows you on the map");
        assertSupplied(r, "NSLocationAlwaysUsageDescription", "Records your route");
        assertSupplied(r, "NSLocationAlwaysAndWhenInUseUsageDescription", "Records your route");
    }

    @Test
    void aGeneralTextThatIsTurnedOffIsNotWrittenAsTheBackgroundOne() throws IOException {
        for (String off : new String[] {"false", " "}) {
            ApplePermissions.Result r = ios("ios.locationUsageDescription", off,
                    "ios.NSLocationWhenInUseUsageDescription", "Shows trails near you", "ios.background_modes", "location");
            assertSupplied(r, "NSLocationAlwaysUsageDescription", "Shows trails near you");
            assertSupplied(r, "NSLocationAlwaysAndWhenInUseUsageDescription", "Shows trails near you");
        }
    }

    @Test
    void theHintNamedAfterTheLocationKeyIsWritten() throws IOException {
        String key = "NSLocationWhenInUseUsageDescription";
        assertSupplied(ios("ios." + key, "Find shops"), key, "Find shops");
        assertSupplied(ios("ios." + key, "Find shops", "ios.locationUsageDescription", "Fallback"), key, "Find shops");
        assertDefault(ios("maps.provider", "apple"), key);
        // The map's default never replaces what the project says.
        assertSupplied(ios("maps.provider", "apple", "ios.locationUsageDescription", "Find shops"), key, "Find shops");
        assertNull(ios("maps.provider", "apple", "ios." + key, "false").purposeStrings().get(key), "it is turned off");
        assertNull(ios("maps.provider", "apple", "ios.locationUsageDescription", "false").purposeStrings().get(key),
                "the general text is turned off");
        assertNull(ios("ios.locationUsageDescription", "false ").purposeStrings().get(key));
        assertNull(ios("ios.NSCameraUsageDescription", "false ").purposeStrings().get("NSCameraUsageDescription"));
        ApplePermissions.Result r = ios("ios." + key, "Find shops", "ios.background_modes", "location",
                "ios.NSLocationAlwaysUsageDescription", "Record the walk");
        assertSupplied(r, "NSLocationAlwaysAndWhenInUseUsageDescription", "Record the walk");
    }

    @Test
    void whatIsSetAndNeverWrittenIsANoteNotAPurposeString() throws IOException {
        ApplePermissions.Result r = ios("ios.NSLocationAlwaysUsageDescription", "Record the walk");
        assertNull(r.purposeStrings().get("NSLocationAlwaysUsageDescription"));
        assertTrue(r.notes().toString().contains("NSLocationAlwaysUsageDescription"), r.notes().toString());
    }

    @Test
    void location() throws IOException {
        ApplePermissions.Result r = ios("ios.locationUsageDescription", "Find shops",
                "ios.background_modes", "location,music");
        assertSupplied(r, "NSLocationWhenInUseUsageDescription", "Find shops");
        assertSupplied(r, "NSLocationAlwaysAndWhenInUseUsageDescription", "Find shops");
        assertEquals(Arrays.asList("location", "audio"), r.backgroundModes());
        assertEquals("ios.background_modes", r.trace().causesOfEntry("audio").get(0).hint());
    }

    @Test
    void theMacTakesTheGeneralLocationTextAndNoneThatIsTurnedOff() throws IOException {
        app(APP, "com/codename1/location/LocationButton#<init>", "com/codename1/media/MediaRecorderBuilder#build");
        ApplePermissions.Result r = macos("ios.locationUsageDescription", "Find shops",
                "ios.NSMicrophoneUsageDescription", "FALSE");
        assertSupplied(r, "NSLocationWhenInUseUsageDescription", "Find shops");
        assertEntitled(r, "com.apple.security.device.audio-input", "true");
        assertFalse("FALSE".equals(r.purposeStrings().get("NSMicrophoneUsageDescription").text()));
        assertTrue(macos("ios.locationUsageDescription", "false").purposeStrings()
                .get("NSLocationWhenInUseUsageDescription").isBuilderDefault());
        app(APP, "com/codename1/components/AudioRecorderComponent#<init>");
        assertEntitled(macos(), "com.apple.security.device.audio-input", "true");
    }

    @Test
    void anEntryOfTheMacWithTwoCausesNamesBoth() throws IOException {
        app(APP, "com/codename1/capture/Capture#capturePhoto");
        ApplePermissions.Result r = macos("macos.entitlements.device.camera", "true", "macNative.enabled", "true",
                "ios.NSCameraUsageDescription", "Scan a receipt");
        for (String entry : new String[] {"com.apple.security.device.camera", "NSCameraUsageDescription"}) {
            boolean code = false;
            boolean hint = false;
            for (PermissionTrace.Cause c : r.trace().causesOfEntry(entry)) {
                code |= c.api() != null && c.api().contains("capturePhoto");
                hint |= c.hint() != null;
            }
            assertTrue(code && hint, entry + ": " + r.trace().causesOfEntry(entry));
        }
    }

    @Test
    void bluetoothAndNearby() throws IOException {
        app(APP, "com/codename1/bluetooth/Bluetooth", "com/codename1/nearby/ranging/Ranging",
                "com/codename1/nearby/transport/NearbyTransport");
        ApplePermissions.Result r = ios("ios.bluetooth.background", "central,peripheral",
                "ios.nearby.background", "true");
        assertDefault(r, "NSBluetoothAlwaysUsageDescription");
        assertDefault(r, "NSNearbyInteractionUsageDescription");
        assertDefault(r, "NSLocalNetworkUsageDescription");
        assertEntitled(r, DEV + "nearby-interaction", "true");
        assertEquals(Arrays.asList("bluetooth-central", "bluetooth-peripheral", "nearby-interaction"),
                r.backgroundModes());
        assertRefused(ios("ios.NSLocalNetworkUsageDescription", "false"), "com.codename1.nearby.transport");
    }

    @Test
    void networkEntitlements() throws IOException {
        app(APP, "com/codename1/vpn/profile/VpnProfile", "com/codename1/vpn/tunnel/VpnTunnel",
                "com/codename1/io/wifi/WiFi#connect", "com/codename1/io/bonjour/BonjourBrowser");
        ApplePermissions.Result r = ios();
        assertEntitled(r, DEV + "networking.vpn.api", "allow-vpn");
        assertEntitled(r, DEV + "networking.wifi-info", "true");
        assertEntitled(r, DEV + "networking.HotspotConfiguration", "true");
        assertDefault(r, "NSLocationWhenInUseUsageDescription");
        assertFalse(r.entitlements().containsKey(DEV + "networking.networkextension"));
        assertRefused(ios("ios.vpn.tunnel", "true"), "ios.vpn.tunnel.class");
        assertEntitled(ios("ios.vpn.tunnel", "true", "ios.vpn.tunnel.class", "com.acme.app.T"),
                DEV + "networking.networkextension", "packet-tunnel-provider");
        assertRefused(ios("ios.entitlements.com.apple.developer.networking.vpn.api", "false"), "allow-vpn");
    }

    @Test
    void accountsAndPayments() throws IOException {
        app(APP, "com/codename1/social/AppleSignIn", "com/codename1/payment/PlatformPay",
                "com/codename1/payment/terminal/tap/TapToPay", "com/codename1/car/CarApp",
                "com/codename1/continuity/sync/SyncedStore", "com/codename1/analytics/invite/Invites",
                "com/codename1/documents/DocumentProvider");
        ApplePermissions.Result r = ios("ios.applePayMerchantIds", "merchant.a,merchant.b",
                "ios.appAttest", "true", "ios.criticalAlerts", "true", "ios.timeSensitiveNotifications", "true");
        assertTrue(r.messages().isEmpty(), r.messages().toString());
        assertEntitled(r, DEV + "applesignin", "Default");
        assertEntitled(r, DEV + "in-app-payments", "merchant.a\nmerchant.b");
        assertEntitled(r, DEV + "proximity-reader.payment.acceptance", "true");
        assertEntitled(r, DEV + "carplay-audio", "true");
        assertEntitled(r, DEV + "ubiquity-kvstore-identifier", "$(TeamIdentifierPrefix)$(CFBundleIdentifier)");
        assertEntitled(r, DEV + "devicecheck.appattest-environment", "development");
        assertEntitled(r, DEV + "usernotifications.critical-alerts", "true");
        assertEntitled(r, DEV + "usernotifications.time-sensitive", "true");
        assertTrue(r.entitlements().get(DEV + "associated-domains").contains("applinks:"));
        assertTrue(r.entitlements().get("com.apple.security.application-groups").contains("group.com.acme.app"));
    }

    @Test
    void backgroundModesCannotComeFromTwoPlaces() {
        assertRefused(ios("ios.background_modes", "fetch", "ios.plistInject",
                "<key>UIBackgroundModes</key><array><string>audio</string></array>"), "UIBackgroundModes");
        assertEquals(Arrays.asList("processing"),
                ios("ios.usesBackgroundProcessing", "true").backgroundModes());
    }

    @Test
    void theWatchSaysWhatItIsBuiltWithout() {
        ApplePermissions.Result w = ios("watchMain", "com.acme.app.Watch", "watchNative.health", "true").watch();
        assertEquals(Arrays.asList("NSHealthShareUsageDescription"), w.missing());
        assertTrue(w.messages().isEmpty(), "the build goes on");
        w = ios("watchMain", "com.acme.app.Watch", "watchNative.health", "false",
                "watchNative.health.workoutProcessing", "true").watch();
        assertTrue(w.errors().toString().contains("contradicts"), w.errors().toString());
    }

    @Test
    void theWatchAndTheTvAreSignedOnTheirOwn() throws IOException {
        app(APP, "com/codename1/health/HealthStore#writeSample", "com/codename1/nearby/transport/NearbyTransport");
        ApplePermissions.Result r = ios("watchMain", "com.acme.app.Watch", "tvNative.enabled", "true",
                "ios.NSHealthUpdateUsageDescription", "Save runs", "watchNative.health.workoutProcessing", "true");
        assertSupplied(r.watch(), "NSHealthUpdateUsageDescription", "Save runs");
        assertEntitled(r.watch(), DEV + "healthkit", "true");
        assertEquals(Arrays.asList("workout-processing"), r.watch().backgroundModes());
        assertTrue(r.watch().messages().isEmpty(), r.watch().messages().toString());
        assertDefault(r.tv(), "NSLocalNetworkUsageDescription");
    }

    @Test
    void macosFollowsTheScanAndTheOverrides() throws IOException {
        app("com/acme/app/Shot", "com/codename1/capture/Capture#capturePhoto",
                "com/codename1/calendar/LocalCalendarSource");
        ApplePermissions.Result r = macos();
        assertDefault(r, "NSCameraUsageDescription");
        assertDefault(r, "NSCalendarsFullAccessUsageDescription");
        assertEntitled(r, "com.apple.security.device.camera", "true");
        assertTrue(caused(r, "com.apple.security.device.camera",
                "com/codename1/capture/Capture#capturePhoto", "com/acme/app/Shot"));
        assertEntitled(r, "com.apple.security.personal-information.calendars", "true");
        assertNull(r.purposeStrings().get("NSMicrophoneUsageDescription"));

        r = macos("macos.entitlements.device.camera", "false", "macos.entitlements.device.microphone", "true",
                "ios.NSMicrophoneUsageDescription", "Dictate");
        assertNull(r.purposeStrings().get("NSCameraUsageDescription"));
        assertFalse(r.entitlements().containsKey("com.apple.security.device.camera"));
        assertSupplied(r, "NSMicrophoneUsageDescription", "Dictate");
        assertEquals("macos.entitlements.device.microphone",
                r.trace().causesOfEntry("com.apple.security.device.audio-input").get(0).hint());
    }

    @Test
    void macosRefusesAnInvalidHintWithAMessage() {
        assertFalse(macos("macos.bundleId", "not a bundle id;").messages().isEmpty());
    }

    @Test
    void whatIsSeenFirstHidesNothingElse() throws IOException {
        app(APP, "com/codename1/nfc/Nfc", "com/codename1/nfc/HostCardEmulationService", "com/codename1/social/AppleSignIn");
        app("com/acme/app/Other", "com/codename1/nfc/HostCardEmulationService", "com/codename1/nfc/Nfc",
                "com/codename1/social/AppleSignIn");
        ApplePermissions.Result r = ios("ios.hceAids", "A0");
        assertEntitled(r, DEV + "nfc.hce", "true");
        assertTrue(caused(r, DEV + "applesignin", "com/codename1/social/AppleSignIn", APP));
        assertTrue(caused(r, DEV + "applesignin", "com/codename1/social/AppleSignIn", "com/acme/app/Other"));
    }
}
