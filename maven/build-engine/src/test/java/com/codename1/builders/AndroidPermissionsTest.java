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

import com.codename1.build.Log;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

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

/// What an Android build declares, and the reason given for each entry.
class AndroidPermissionsTest {
    private static final Log SILENT = (Log) Proxy.newProxyInstance(Log.class.getClassLoader(),
            new Class<?>[] {Log.class}, (proxy, method, args) -> method.getReturnType() == boolean.class ? false : null);

    @TempDir
    Path classes;

    private final Map<String, String> hints = new HashMap<>();

    private void call(String from, String owner, String method) throws IOException {
        ClassWriter w = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        w.visit(Opcodes.V1_8, Opcodes.ACC_PUBLIC, from, null, "java/lang/Object", null);
        MethodVisitor m = w.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "go", "()V", null, null);
        m.visitCode();
        m.visitMethodInsn(Opcodes.INVOKESTATIC, owner, method, "()V", false);
        m.visitInsn(Opcodes.RETURN);
        m.visitMaxs(0, 0);
        m.visitEnd();
        w.visitEnd();
        File f = new File(classes.toFile(), from + ".class");
        f.getParentFile().mkdirs();
        Files.write(f.toPath(), w.toByteArray());
    }

    private AndroidPermissions.Result analyze() throws IOException {
        return AndroidPermissions.analyze(classes.toFile(), null, hints, "com.example", SILENT);
    }

    private static AndroidPermissions.Entry find(AndroidPermissions.Result r, String name) {
        for (AndroidPermissions.Entry e : r.entries()) {
            if (e.name().equals(name) || e.name().equals("android.permission." + name)) {
                return e;
            }
        }
        return null;
    }

    @Test
    void anApplicationThatUsesNothingDeclaresOnlyTheBase() throws IOException {
        call("com/example/Main", "com/codename1/ui/Form", "show");
        List<AndroidPermissions.Entry> all = analyze().entries();
        assertEquals(3, all.size());
        assertEquals("android.permission.INTERNET", all.get(1).name());
        assertEquals("android.permission.WRITE_EXTERNAL_STORAGE", all.get(2).name());
        assertEquals(32, all.get(2).maxSdkVersion());
        assertTrue(all.get(1).causes().isEmpty());
    }

    @Test
    void theRecordersOfTheFrameworkAskForTheMicrophone() throws IOException {
        call("com/example/Main", "com/codename1/media/MediaRecorderBuilder", "path");
        assertNull(find(analyze(), "RECORD_AUDIO"));
        call("com/example/Main", "com/codename1/media/MediaRecorderBuilder", "build");
        assertNotNull(find(analyze(), "RECORD_AUDIO"));
        call("com/example/Main", "com/codename1/components/AudioRecorderComponent", "<init>");
        assertNotNull(find(analyze(), "RECORD_AUDIO"));
    }

    @Test
    void aPermissionNamesTheClassAndTheApiThatAskedForIt() throws IOException {
        call("com/example/Main", "com/codename1/ui/Form", "show");
        call("com/example/Memo", "com/codename1/media/MediaManager", "createMediaRecorder");
        AndroidPermissions.Entry e = find(analyze(), "RECORD_AUDIO");
        assertNotNull(e);
        assertEquals(1, e.causes().size());
        assertEquals("com/codename1/media/MediaManager#createMediaRecorder", e.causes().get(0).api());
        assertEquals("com/example/Memo", e.causes().get(0).from());
    }

    @Test
    void everyCallerOfTheContactsIsACause() throws IOException {
        call("com/example/Friends", "com/codename1/contacts/ContactsManager", "getAllContacts");
        call("com/example/Invite", "com/codename1/ui/Display", "getAllContacts");
        String causes = "";
        for (PermissionTrace.Cause c : find(analyze(), "READ_CONTACTS").causes()) {
            causes += c.from() + ' ';
        }
        assertTrue(causes.contains("com/example/Friends") && causes.contains("com/example/Invite"), causes);
    }

    @Test
    void theCompileSdkIsTheOneTheBuildToolsArePinnedTo() throws IOException {
        call("com/example/Main", "com/codename1/location/LocationButton", "<init>");
        hints.put("android.locationButton.exclusive", "true");
        assertTrue(analyze().problems().toString().contains("37"), "the default compile SDK is older");
        hints.put("android.buildToolsVersion", "37.0.0");
        assertEquals(java.util.Collections.emptyList(), analyze().problems());
    }

    @Test
    void aPermissionTwoFeaturesNeedNamesBoth() throws IOException {
        call("com/example/Memo", "com/codename1/media/MediaManager", "createMediaRecorder");
        call("com/example/Shot", "com/codename1/capture/Capture", "capturePhoto");
        AndroidPermissions.Entry e = find(analyze(), "RECORD_AUDIO");
        assertEquals(2, e.causes().size());
    }

    @Test
    void aHintIsTheReasonForWhatItDeclares() throws IOException {
        hints.put("android.xpermissions", "<uses-permission android:name=\"android.permission.SEND_SMS\"/>");
        hints.put("android.permission.READ_CALL_LOG", "true");
        AndroidPermissions.Result r = analyze();
        assertEquals("android.xpermissions", find(r, "SEND_SMS").causes().get(0).hint());
        assertEquals("android.permission.READ_CALL_LOG", find(r, "READ_CALL_LOG").causes().get(0).hint());
    }

    @Test
    void contactsAndTheCatalogAreAttributed() throws IOException {
        call("com/example/People", "com/codename1/ui/Display", "getAllContacts");
        call("com/example/Scan", "com/codename1/ai/vision/BarcodeScanner", "scan");
        AndroidPermissions.Result r = analyze();
        assertEquals("com/example/People", find(r, "READ_CONTACTS").causes().get(0).from());
        assertNull(find(r, "WRITE_CONTACTS"));
        for (AndroidPermissions.Entry e : r.entries()) {
            boolean base = e.name().endsWith("INTERNET") || e.name().endsWith("WRITE_EXTERNAL_STORAGE")
                    || e.name().endsWith("telephony");
            assertEquals(base, e.causes().isEmpty(), e.name());
        }
    }

    @Test
    void whatTheBuildRefusesIsAProblemAndNotAnEnd() throws IOException {
        call("com/example/Steps", "com/codename1/health/HealthStore", "readSamples");
        call("com/example/Memo", "com/codename1/media/MediaManager", "createMediaRecorder");
        AndroidPermissions.Result r = analyze();
        assertEquals(1, r.problems().size());
        assertTrue(r.problems().get(0).contains("android.health.read"));
        assertNotNull(find(r, "RECORD_AUDIO"));
    }

    @Test
    void aFeatureIsRequiredOnlyWhenTheManifestSaysSo() throws IOException {
        hints.put("android.wear", "true");
        AndroidPermissions.Result r = analyze();
        assertTrue(find(r, "android.hardware.type.watch").isRequired());
        assertFalse(find(r, "android.hardware.telephony").isRequired());
        assertEquals("android.wear", find(r, "android.hardware.type.watch").causes().get(0).hint());
    }

    @Test
    void theForegroundServiceHelperBringsBothPermissions() throws IOException {
        call("com/example/Main", "com/codename1/background/ForegroundService", "start");
        AndroidPermissions.Result r = analyze();
        for (String p : new String[] {"FOREGROUND_SERVICE", "FOREGROUND_SERVICE_DATA_SYNC"}) {
            assertNotNull(find(r, p), p);
            assertFalse(find(r, p).causes().isEmpty(), p);
        }
    }

    @Test
    void liveActivitiesAskForNotifications() throws IOException {
        call("com/example/Main", "com/codename1/surfaces/Surfaces", "publish");
        assertTrue(analyze().problems().toString().contains("surfaces.json"));
        File json = new File(classes.toFile(), "surfaces.json");
        Files.write(json.toPath(), "{\"kinds\":[]}".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        assertNull(find(analyze(), "POST_NOTIFICATIONS"));
        Files.write(json.toPath(), "{\"liveActivities\":true}".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        assertTrue(analyze().problems().isEmpty());
        assertFalse(find(analyze(), "POST_NOTIFICATIONS").causes().isEmpty());
    }

    @Test
    void aFragmentIsReadAsXml() throws IOException {
        hints.put("android.xpermissions", "<!-- <uses-permission android:name=\"android.permission.SEND_SMS\"/> -->"
                + "<uses-permission android:name='android.permission.NFC'/>");
        assertNull(find(analyze(), "SEND_SMS"));
        assertNotNull(find(analyze(), "NFC"));
    }

    @Test
    void theHintThatHidesOverlaysIsTheOneNamed() throws IOException {
        hints.put("android.tapjackingGuard", "true");
        assertEquals("android.tapjackingGuard", find(analyze(), "HIDE_OVERLAY_WINDOWS").causes().get(0).hint());
        hints.put("android.tapjackingGuard.hideOverlays", "false");
        hints.put("android.hideOverlayWindows", "true");
        assertEquals("android.hideOverlayWindows", find(analyze(), "HIDE_OVERLAY_WINDOWS").causes().get(0).hint());
    }

    @Test
    void aForegroundServiceTypeNamesThePermissionAndroidHas() {
        assertEquals(java.util.Arrays.asList("android.permission.FOREGROUND_SERVICE_DATA_SYNC"),
                AndroidPermissionDecisions.foregroundServicePermissions("dataSync"));
        assertEquals(java.util.Arrays.asList("android.permission.FOREGROUND_SERVICE_LOCATION",
                "android.permission.FOREGROUND_SERVICE_CONNECTED_DEVICE"),
                AndroidPermissionDecisions.foregroundServicePermissions("location|connectedDevice"));
        assertTrue(AndroidPermissionDecisions.foregroundServicePermissions("shortService").isEmpty());
    }
}
