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
package com.codename1.tools.advisor;

import com.codename1.builders.ApplePermissions;
import com.codename1.builders.PermissionTrace;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/// The rules on what the application asks the user and the platform for.
final class PermissionRules {
    /// The type of a picture or a video.
    private static final String MEDIA = "\"(image|video)/";
    /// The contracts an Android activity picks a file with.
    private static final String PICKERS = "com/codename1/androidcompat/androidx/activity/result/contract/"
            + "ActivityResultContracts\\$(GetContent|GetMultipleContents%s)#<init>";
    /// `{part of the key, text}`; the first match counts.
    private static final String[][] EXAMPLES = {
        {"LocationAlways", "Record your walk while the phone is in your pocket"},
        {"HealthClinical", "Show your lab results next to your notes"},
        {"Camera", "Scan a receipt to add an expense"},
        {"Contacts", "Find friends who already walk with us"},
        {"ocation", "Show the trails near you"},
        {"Microphone", "Record a voice note for the trip"},
        {"PhotoLibraryAdd", "Save the edited picture to your photos"},
        {"PhotoLibrary", "Choose a picture for your profile"},
        {"Calendar", "Add the classes you book to your calendar"},
        {"Bluetooth", "Connect to your heart rate strap"},
        {"FaceID", "Unlock your notes with Face ID"},
        {"Motion", "Count the steps of your walk"},
        {"LocalNetwork", "Find the speakers in your home"},
        {"Tracking", "Show ads for things you like instead of random ones"},
        {"NFC", "Read the member card held to the phone"},
        {"HealthUpdate", "Save the classes you record as workouts"},
        {"Health", "Show your recent workouts next to your classes"},
        {"Reminders", "Add the chores you pick to your reminders"},
        {"NearbyInteraction", "Point the way to the bike you rented"},
        {"SpeechRecognition", "Write down the note you dictate"},
        {"HomeKit", "Turn on the lights when you come home"},
        {"Siri", "Start a walk when you ask Siri"},
        {"AppleMusic", "Play your own songs during a run"},
        {"FallDetection", "Call your contact after a hard fall"},
        {"Folder", "Open the document you pick"},
        {"AppleEvents", "Send the finished invoice to your mail program"},
    };

    static final String SETTINGS = "codenameone_settings.properties";

    /// `{area, API that uses it, hint with the text, the text's Info.plist key}`.
    private static final String[][] PURPOSES = {
        {"camera", "com/codename1/(capture/Capture#capture(Photo|Video).*|camera/.*|ai/vision/(CodeScanner|BarcodeScanner|VisionCameraView)#.*"
                + "|ui/Display#capture(Photo|Video))|.*#(scanBarCode|scanQRCode)", "ios.NSCameraUsageDescription",
            "NSCameraUsageDescription"},
        {"microphone", "com/codename1/(capture/Capture#capture(Audio|Video).*|media/MediaManager#createMediaRecorder.*"
                + "|media/MediaRecorderBuilder#build|components/AudioRecorderComponent#"
                + "|ui/Display#(capture(Audio|Video)|createMediaRecorder)).*", "ios.NSMicrophoneUsageDescription",
            "NSMicrophoneUsageDescription"},
        {"location", "com/codename1/location/(LocationManager|GeofenceManager|LocationButton)#.*"
                + "|com/codename1/maps/MapComponent#<init>\\(here\\)", "ios.locationUsageDescription",
            "NSLocationWhenInUseUsageDescription"},
        {"contacts", "com/codename1/(contacts/Contacts(Manager|Model)|share/(EmailShare|SMSShare))#.*|com/codename1/ui/(Display|CN)#get(AllContacts|Contact.*)",
            "ios.NSContactsUsageDescription", "NSContactsUsageDescription"},
        // The sign-in store asks from within the framework, so its switch is all the application shows.
        {"biometrics", "com/codename1/security/Biometrics#.*|.*/FingerprintScanner#.*"
                + "|com/codename1/io/oidc/SecureStorageTokenStore#requireBiometrics", "ios.NSFaceIDUsageDescription",
            "NSFaceIDUsageDescription"},
        {"bluetooth", "com/codename1/(bluetooth|bluetoothle)/.*", "ios.NSBluetoothAlwaysUsageDescription",
            "NSBluetoothAlwaysUsageDescription"},
        {"calendar", "com/codename1/calendar/(CalendarManager|LocalCalendarSource)#.*",
            "ios.NSCalendarsFullAccessUsageDescription", "NSCalendarsFullAccessUsageDescription"},
        // The same classes: the build tells from the calls whether they read events, tasks or both.
        {"reminders", "com/codename1/calendar/(CalendarManager|LocalCalendarSource)#.*",
            "ios.NSRemindersFullAccessUsageDescription", "NSRemindersFullAccessUsageDescription"},
        // The single pick asks for nothing, but the iOS port leaves openGallery out
        // of the build without the text, so it is needed all the same.
        {"photo library", "com/codename1/(ui/(Display|CN)#(openGallery|openImageGallery)|messaging/support/SupportInbox#.*)",
            "ios.NSPhotoLibraryUsageDescription", "NSPhotoLibraryUsageDescription"},
    };

    private static final Pattern VAGUE = Pattern.compile(
            "(?i)^\\s*$|^(camera|photos?|location|microphone|contacts|bluetooth|calendar|face ?id)( access)?\\.?$"
            + "|\\b(this|the) app(lication)? (needs|requires|wants|uses|would like)\\b"
            + "|\\b(needs|requires|need|require) (access|permission)\\b"
            + "|^\\s*(required|needed|for (app )?functionality|access)\\.?\\s*$");

    private final Findings out;
    private final Hints hints;
    private final ClassIndex index;
    private final Sources sources;
    private final Permissions permissions;

    PermissionRules(Findings out, Hints hints, ClassIndex index, Sources sources, Permissions permissions) {
        this.out = out;
        this.hints = hints;
        this.index = index;
        this.sources = sources;
        this.permissions = permissions;
    }

    void run() {
        build();
        purposes();
        location();
        photos();
        android();
        apple();
        List<Sources.Hit> allow = sources.grep("\"(Allow|Allow Access|Allow access)\"");
        for (Sources.Hit h : allow) {
            out.warning("PREPROMPT-ALLOW", h.where, "A button says \"Allow\". On a screen shown before the system's own "
                    + "question, that reads as steering the answer.",
                    "Say \"Continue\" or \"Next\". Only the system's question says Allow.");
        }
        out.settle("PREPROMPT-ALLOW", "Read " + sources.count() + " source files; no text is \"Allow\".");
    }

    /// What a finding about a refused build is accepted by: the lines after the first quote values.
    private static String first(String message) {
        return message.split("\\r?\\n", 2)[0];
    }

    private void build() {
        for (String m : permissions.androidProblems()) {
            out.blocker("BUILD-REFUSES", "Android build", m, "Fix it as the message says; the build stops there.").about(first(m));
        }
        for (String m : permissions.iosProblems()) {
            out.blocker("BUILD-REFUSES", "iOS build", m, "Fix it as the message says; the build stops there.").about(first(m));
        }
        for (String m : permissions.macProblems()) {
            if (!permissions.iosProblems().contains(m)) {
                out.warning("BUILD-REFUSES", "Mac build", m, "Fix it before building for the Mac.").about(first(m));
            }
        }
        for (String m : permissions.reported()) {
            out.blocker("BUILD-REFUSES", "iOS build", m, "Fix it as the message says. The build reports it and goes on, "
                    + "and the feature fails on the device.").about(first(m));
        }
        for (String m : permissions.macNotes()) {
            out.note("BUILD-REFUSES", "Mac build", m, "The build goes on without it.").about(first(m));
        }
        for (String m : hints.conflicts()) {
            out.blocker("BUILD-REFUSES", hints.settingsPath(), m, "Fix it as the message says; the build stops there.").about(first(m));
        }
        out.settle("BUILD-REFUSES", "Ran the permission decisions of the Android, iOS and Mac builds.");
    }

    private List<ClassIndex.Use> uses(String[] purpose) {
        List<ClassIndex.Use> uses = index.find(purpose[1]);
        boolean tasks = "reminders".equals(purpose[0]);
        if (tasks || "calendar".equals(purpose[0])) {
            Map<String, ApplePermissions.PurposeString> asked = permissions.ios().purposeStrings();
            if (tasks ? !asked.containsKey(purpose[3])
                    : !asked.containsKey(purpose[3]) && asked.containsKey("NSRemindersFullAccessUsageDescription")) {
                return new ArrayList<ClassIndex.Use>();
            }
        }
        // An Android activity picks with a contract, which is handed the kind of file later. Only
        // pictures and videos come from the photo library.
        if (uses.isEmpty() && "photo library".equals(purpose[0]) && !sources.grep(MEDIA).isEmpty()) {
            boolean asked = !sources.grep("\\bACTION_GET_CONTENT\\b").isEmpty();
            return index.find(PICKERS.replace("%s", asked ? "|StartActivityForResult" : ""));
        }
        // The chat has a button for a file when it talks to a server, as the inbox always does.
        if ("photo library".equals(purpose[0]) && !index.find("com/codename1/messaging/support/SupportConfig#server").isEmpty()) {
            uses.addAll(index.find("com/codename1/messaging/support/Support(Chat|Launcher)#.*"));
        }
        return uses;
    }

    /// The classes and calls that reach `area`, the first column of the table.
    static String reaches(String area) {
        for (String[] p : PURPOSES) {
            if (p[0].equals(area)) {
                return p[1];
            }
        }
        throw new IllegalArgumentException(area);
    }

    /// Whether what `uses` found is certain: a picker, and a picture named somewhere else, is not.
    private boolean isSure(List<ClassIndex.Use> uses) {
        return !uses.get(0).api.matches(PICKERS.replace("%s", "|StartActivityForResult"))
                || !sources.grep("(\\blaunch\\s*\\(|\\bsetType\\s*\\(|\\btype\\s*=).*" + MEDIA).isEmpty();
    }

    private void purposes() {
        int used = 0;
        List<String> compared = new ArrayList<String>();
        for (String[] p : PURPOSES) {
            List<ClassIndex.Use> uses = uses(p);
            String text = hints.text(p[2]);
            ApplePermissions.PurposeString written = permissions.ios().purposeStrings().get(p[3]);
            boolean own = text != null || written != null && !written.isBuilderDefault()
                    && !written.text().trim().isEmpty() && !"false".equalsIgnoreCase(written.text().trim());
            compared.add(p[2]);
            compared.add("ios." + p[3]);
            if (!uses.isEmpty()) {
                used++;
                out.feature(p[0]);
                if (!own && !isSure(uses)) {
                    out.note("PURPOSE-MISSING", permissions.where(Permissions.call(uses)), "A file is picked here, and " + p[2]
                            + " is not set. Pictures and videos come from the photo library, which needs it.",
                            "Set it when the user picks a picture or a video here.").with(Fix.write(p[2], example(p[2])));
                } else if (!own) {
                    out.blocker("PURPOSE-MISSING", permissions.where(Permissions.call(uses)),
                            "The application uses the " + p[0] + ", and " + p[2] + (hints.get(p[2]) == null
                            ? " is not set." : " has no text.")
                            + (written == null ? "" : " The build would write \"" + written.text() + "\""),
                            "Set it to what this application does with the " + p[0] + '.')
                            .with(Fix.write(p[2], example(p[2])));
                }
            } else if (!asked(p[0], p[3])) {
                for (String hint : new LinkedHashSet<String>(Arrays.asList(p[2], "ios." + p[3]))) {
                    if (hints.text(hint) != null) {
                        out.note("PURPOSE-UNUSED", hints.where(hint), hint + " is set, and no class uses the " + p[0] + '.',
                                "Remove it. A reviewer asks about a permission with no feature.").with(Fix.remove(hint));
                    }
                }
            }
        }
        used += defaults() + watch();
        int texts = 0;
        List<String> unknown = new ArrayList<String>();
        for (Map.Entry<String, String> h : hints.all().entrySet()) {
            if (h.getKey().matches("ios\\.(NS\\w+|NFC\\w+|location)UsageDescription")
                    && !"false".equalsIgnoreCase(h.getValue().trim())) {
                texts++;
                if (!compared.contains(h.getKey()) && !asked("", h.getKey().substring("ios.".length()))) {
                    unknown.add(h.getKey());
                }
                if (VAGUE.matcher(h.getValue()).find()) {
                    out.warning("PURPOSE-VAGUE", hints.where(h.getKey()),
                            h.getKey() + " says \"" + h.getValue() + "\", which fits any application.",
                            "Say what this application does with the access.")
                            .with(Fix.write(h.getKey(), example(h.getKey())));
                }
            }
        }
        if (used == 0) {
            out.settle("PURPOSE-MISSING", "Read " + index.applicationClasses()
                    + " classes and the libraries; none uses an API that asks the user.");
        } else {
            out.settle("PURPOSE-MISSING", "All " + used + " kinds of access the classes use have a text.");
        }
        if (texts == 0) {
            out.notApplicable("PURPOSE-VAGUE", "No prompt text is set.");
            out.notApplicable("PURPOSE-UNUSED", "No prompt text is set.");
        }
        out.settle("PURPOSE-VAGUE", "Read " + texts + (texts == 1 ? " prompt text." : " prompt texts."));
        if (unknown.isEmpty()) {
            out.settle("PURPOSE-UNUSED", "Every prompt text has a class that uses it.");
        } else {
            out.notChecked("PURPOSE-UNUSED", "The advisor cannot tell which class uses " + unknown + '.',
                    "Remove each that no feature needs.");
        }
    }

    /// Whether something the table does not name asks for this access: a class the build found, or
    /// SecureStorage, whose methods with a reason show Face ID.
    private boolean asked(String area, String key) {
        if ("biometrics".equals(area) && !index.find("com/codename1/security/SecureStorage#(get|set|remove)").isEmpty()) {
            return true;
        }
        for (Permission p : permissions.all()) {
            // The Mac takes its texts from the same hints.
            if ((p.target() == Target.IOS || p.target() == Target.MAC) && p.name().equals(key)) {
                for (Permission.Reason r : p.reasons()) {
                    if (!r.text().startsWith("Build hint ")) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /// The prompts the build adds for classes the table above does not name, with a text of its own.
    private int defaults() {
        int used = turnedOff();
        for (ApplePermissions.PurposeString s : permissions.ios().purposeStrings().values()) {
            if (!s.isBuilderDefault() || inTable(s.key())
                    || isReplaced(s.key())) {
                continue;
            }
            for (Permission p : permissions.all()) {
                if (p.target() == Target.IOS && p.name().equals(s.key()) && !p.reasons().isEmpty()) {
                    used++;
                    out.blocker("PURPOSE-MISSING", place(p), p.reasons().get(0).text() + " makes the build ask the user, and ios."
                            + s.key() + " is not set. The build would write \"" + s.text() + "\"",
                            "Set it to what this application does with the access.")
                            .with(Fix.write("ios." + s.key(), example(s.key())));
                }
            }
        }
        return used;
    }

    /// The texts the watch application lacks. The phone's build stops for its own, which are the same hints.
    private int watch() {
        int used = 0;
        ApplePermissions.Result watch = permissions.ios().watch();
        if (watch != null) {
            for (String key : watch.missing()) {
                used++;
                if (!permissions.iosProblems().toString().contains(key)) {
                    out.blocker("PURPOSE-MISSING", hints.where("watchMain"), "The watch application uses health data, and "
                            + "ios." + key + " is not set. The build goes on, and watchOS refuses every request.",
                            "Set it to what the watch application does with the data.")
                            .with(Fix.write("ios." + key, example(key)));
                }
            }
        }
        return used;
    }

    /// Read by iOS 12 and older alone, when the text that replaced it is there.
    private boolean isReplaced(String key) {
        return "NSBluetoothPeripheralUsageDescription".equals(key)
                && hints.get("ios.NSBluetoothAlwaysUsageDescription") != null;
    }

    /// The texts a hint leaves out although something needs them.
    private int turnedOff() {
        Set<String> found = new LinkedHashSet<String>();
        for (Map.Entry<String, String> h : hints.all().entrySet()) {
            String name = h.getKey();
            if (!isPurposeHint(name) || hints.text(name) != null) {
                continue;
            }
            String key = "ios.locationUsageDescription".equals(name) ? "NSLocationWhenInUseUsageDescription"
                    : name.substring("ios.".length());
            // Two hints can hold the text for location, and one of them is enough.
            if (found.contains(key) || inTable(key) || isReplaced(key)
                    || permissions.ios().purposeStrings().get(key) != null) {
                continue;
            }
            String needs = null;
            for (PermissionTrace.Cause c : permissions.ios().trace().causesOfEntry(key)) {
                if ((needs == null || "maps.provider".equals(needs))
                        && (c.api() != null || c.hint() != null && !isPurposeHint(c.hint()))) {
                    needs = c.api() == null ? c.hint() : c.api().replace('/', '.');
                }
            }
            if (needs == null) {
                continue;
            }
            found.add(key);
            String advice = "Set it to what this application does with the access.";
            if ("maps.provider".equals(needs)) {
                // A map asks only when the application shows the user on it.
                out.note("PURPOSE-MISSING", hints.where(name), name + " leaves the text out, so a map cannot show where the "
                        + "user is.", advice).with(Fix.write(name, example(key)));
            } else {
                out.blocker("PURPOSE-MISSING", hints.where(name), name + " leaves the text out, and " + needs + " needs it. "
                        + (key.startsWith("NSLocation") ? "iOS never asks without one, and location does not work."
                        : "iOS ends an application that asks without one."), advice).with(Fix.write(name, example(key)));
            }
        }
        return found.size();
    }

    private static boolean isPurposeHint(String name) {
        return name.matches("ios\\.((NS|NFC)\\w+|location)UsageDescription");
    }

    /// Whether a row of the table answers for this text. The calendar has one for each kind of access.
    private boolean inTable(String key) {
        for (String[] p : PURPOSES) {
            boolean family = key.equals(p[3]) || key.startsWith("NSCalendars") && p[3].startsWith("NSCalendars")
                    || key.startsWith("NSReminders") && p[3].startsWith("NSReminders");
            if (family && !uses(p).isEmpty()) {
                return true;
            }
        }
        return false;
    }

    private void location() {
        for (String h : new String[] {"ios.NSLocationAlwaysUsageDescription",
            "ios.NSLocationAlwaysAndWhenInUseUsageDescription"}) {
            if (hints.text(h) != null && !hints.get("ios.background_modes", "").contains("location")) {
                out.note("HINT-INERT", hints.where(h), h + " is set, and the build writes it only with location among "
                        + "ios.background_modes.", "Remove it if the application uses location only while it is open.")
                        .with(Fix.remove(h));
            }
        }
        out.settle("HINT-INERT", "Compared the location hints.");
        if (!out.has("location")) {
            out.notApplicable("LOCATION-ALWAYS", "No class uses location.");
            return;
        }
        for (String h : new String[] {"ios.NSLocationAlwaysUsageDescription",
            "ios.NSLocationAlwaysAndWhenInUseUsageDescription"}) {
            if (hints.text(h) != null && permissions.ios().purposeStrings().get(h.substring("ios.".length())) != null) {
                out.warning("LOCATION-ALWAYS", hints.where(h), h + " asks to follow the user in the background.",
                        "Remove it unless a feature works in the background, and then name that feature in the text.")
                        .with(Fix.remove(h));
            }
        }
        if (!out.hasRow("LOCATION-ALWAYS") && hints.get("ios.background_modes", "").contains("location")) {
            out.warning("LOCATION-ALWAYS", hints.where("ios.background_modes"), "The location mode is on, so the build adds "
                    + "the question that lets the application follow the user in the background.",
                    "Remove the mode unless a feature works in the background, and then name that feature in "
                    + "ios.NSLocationAlwaysAndWhenInUseUsageDescription.").about("ios.background_modes");
        }
        out.settle("LOCATION-ALWAYS", "Location is used only while the application is open.");
    }

    private void photos() {
        List<ClassIndex.Use> gallery = uses(PURPOSES[PURPOSES.length - 1]);
        // Constants are copied into the class file as numbers, so only the source names them.
        List<Sources.Hit> multi = sources.grep("\\bGALLERY_(IMAGE|VIDEO|ALL)_MULTI\\b");
        boolean on = hints.on("ios.enableGalleryMultiselect");
        String hint = "ios.enableGalleryMultiselect";
        if (gallery.isEmpty() && !on) {
            for (String id : new String[] {"PHOTOS-MULTISELECT-UNUSED", "PHOTOS-MULTISELECT-OFF", "PHOTOS-FULL-ACCESS",
                "PHOTOS-BROAD-ANDROID", "PHOTOS-STORAGE-BLOCKED"}) {
                out.notApplicable(id, "No class opens the gallery.");
            }
            return;
        }
        if (on && multi.isEmpty()) {
            out.note("PHOTOS-MULTISELECT-UNUSED", hints.where(hint), hint + " is on, and no source names a "
                    + "GALLERY_*_MULTI constant, so a picker may be linked that is never shown.",
                    "Remove the hint if the application picks one item.").with(Fix.remove(hint));
        }
        // A pick behind isGalleryTypeSupported() falls back; only one without it throws.
        if (!multi.isEmpty() && !on && index.find(".*#isGalleryTypeSupported").isEmpty()) {
            out.blocker("PHOTOS-MULTISELECT-OFF", multi.get(0).where, "A GALLERY_*_MULTI pick throws on iOS without " + hint
                    + "=true.", "Pick one item with GALLERY_IMAGE, or turn the hint on.").with(Fix.set(hint, "true"));
        }
        if (!multi.isEmpty()) {
            out.note("PHOTOS-FULL-ACCESS", multi.get(0).where, "Picking several items reads the photo library on iOS, so "
                    + "the user is asked. Picking one does not ask.",
                    "Use GALLERY_IMAGE if one is enough; otherwise say in the prompt why several are needed.");
        }
        String media = "android.requestReadMediaPermissions";
        if (hints.on(media)) {
            out.warning("PHOTOS-BROAD-ANDROID", hints.where(media), media + " asks for every photo and video, and the "
                    + "gallery needs neither.", "Remove the hint unless the application reads the media library itself.")
                    .with(Fix.remove(media));
        }
        String extra = "android.xpermissions";
        if (hints.get(extra, "").contains("android.permission.READ_EXTERNAL_STORAGE")) {
            out.warning("PHOTOS-BROAD-ANDROID", hints.where(extra), "READ_EXTERNAL_STORAGE is declared, and the gallery "
                    + "does not need it.", "Take it out of " + extra + " unless the application reads shared storage itself.")
                    .about(extra);
        }
        String blocked = "android.blockExternalStoragePermission";
        if (hints.on(blocked)) {
            out.warning("PHOTOS-STORAGE-BLOCKED", hints.where(blocked), blocked + " removes the permission the gallery asks "
                    + "for on Android 12 and older, so it cannot open there.",
                    "Remove the hint; the build already limits the permission to those versions.").with(Fix.remove(blocked));
        }
        out.settle("PHOTOS-MULTISELECT-UNUSED", "The hint and the sources agree.");
        out.settle("PHOTOS-MULTISELECT-OFF", "The hint and the sources agree.");
        out.settle("PHOTOS-FULL-ACCESS", "The sources pick one item at a time.");
        out.settle("PHOTOS-BROAD-ANDROID", "Read the permission hints.");
        out.settle("PHOTOS-STORAGE-BLOCKED", "Read the permission hints.");
    }

    private void android() {
        int asked = 0;
        for (Permission p : permissions.all()) {
            if (p.target() != Target.ANDROID || !"Permission".equals(p.kind())) {
                continue;
            }
            asked++;
            if (p.level() == Permission.Level.RESTRICTED || p.name().endsWith(".READ_CONTACTS")) {
                out.warning("PLAY-SENSITIVE-PERMISSION", place(p), p.name() + ": " + p.danger(),
                        p.advice() + " Otherwise fill in the Play Console declaration before the upload.").about(p.name());
            } else if (p.level() == Permission.Level.UNKNOWN) {
                out.note("PLAY-SENSITIVE-PERMISSION", place(p), p.name() + " is not one the advisor knows.",
                        "Read what Android says about it, and whether Play wants a declaration.").about(p.name());
            }
        }
        out.settle("PLAY-SENSITIVE-PERMISSION", "The build declares " + asked + " permissions; Play reviews none of them.");
    }

    private static String place(Permission p) {
        for (Permission.Reason r : p.reasons()) {
            if (r.where().matches(".*:\\d+")) {
                return r.where();
            }
        }
        return p.reasons().isEmpty() ? "" : p.reasons().get(0).where();
    }

    private void apple() {
        int seen = 0;
        for (Permission p : permissions.all()) {
            boolean mode = "Background mode".equals(p.kind());
            if (!mode && !"Entitlement".equals(p.kind())) {
                continue;
            }
            seen++;
            // One without a reason is in every build for that platform, and nobody can drop it.
            if (p.level() == Permission.Level.RESTRICTED && !p.reasons().isEmpty()) {
                out.note("APPLE-RESTRICTED", place(p), p.target().label() + ", " + p.kind().toLowerCase(java.util.Locale.ROOT)
                        + ' ' + p.name() + ": " + p.danger(), p.advice()).about(p.name());
            }
        }
        out.settle("APPLE-RESTRICTED", "The builds declare " + seen + " entitlements and background modes.");
        String modes = hints.get("ios.background_modes", "");
        boolean push = !index.find("com/codename1/push/(PushCallback|PushClient|PushListener)(#.*)?"
                + "|com/codename1/ui/(Display|CN)#registerPush|com/codename1/push/Push#.*").isEmpty();
        if (push) {
            out.feature("push");
        }
        if (modes.trim().isEmpty()) {
            out.notApplicable("UNUSED-ENTITLEMENT", "ios.background_modes is not set.");
            return;
        }
        if (modes.contains("remote-notification") && !push) {
            out.warning("UNUSED-ENTITLEMENT", hints.where("ios.background_modes"),
                    "The remote-notification mode is on, and no class registers for push.", "Remove the mode.")
                    .about("remote-notification");
        }
        if (modes.contains("location") && !out.has("location")) {
            out.warning("UNUSED-ENTITLEMENT", hints.where("ios.background_modes"),
                    "The location mode is on, and no class uses location.", "Remove the mode.").about("location");
        }
        out.settle("UNUSED-ENTITLEMENT", "Compared ios.background_modes (" + modes + ") with the classes.");
    }

    /// A text of the kind that passes a review, or null for a prompt this knows none for.
    static String example(String key) {
        for (String[] e : EXAMPLES) {
            if (key.contains(e[0])) {
                return e[1];
            }
        }
        return null;
    }
}
