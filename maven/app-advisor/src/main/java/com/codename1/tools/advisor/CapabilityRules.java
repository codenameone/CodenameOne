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

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/// The rules for an application that runs its users' programs, and for the privacy policy.
///
/// A scan cannot see what such programs call, so `store-capabilities.txt` decides each area:
/// `<area> declare|simulate -- <reason>`.
final class CapabilityRules {
    /// `{area, hints a real declaration needs, words the policy uses for it, what it is}`.
    private static final String[][] AREAS = {
        {"camera", "ios.NSCameraUsageDescription", "(?i)camera", "camera, capture, barcode scanning, AR"},
        {"microphone", "ios.NSMicrophoneUsageDescription",
            "(?i)microphone|record(s|ing)? (audio|sound|your voice)|audio record|voice (note|message|re"
                + "cord)",
            "audio and video recording"},
        {"photos", "ios.NSPhotoLibraryUsageDescription",
            "(?i)photo|picture|\\bimages|gallery",
            "picking from the photo library"},
        {"photos-add", "ios.NSPhotoLibraryAddUsageDescription",
            "(?i)photo|picture|\\bimages|gallery",
            "saving to the photo library"},
        {"location", "ios.locationUsageDescription|ios.NSLocationWhenInUseUsageDescription",
            "(?i)(\\b|geo-?)location(?!s outside)|\\bgps\\b|latitude|geographic position",
            "location while in use"},
        {"location-background", "ios.NSLocationAlwaysAndWhenInUseUsageDescription",
            "(?i)location[^.]{0,300}((?<!account )(?<!account is )(?<!account has been )closed or not i"
                + "n use|(?<!with the )(app|application|it|services?) (is|are|has|was)?( been)? ?(closed|mini"
                + "mi[sz]ed|not (in use|open|running|being used))|not in use|(isn|aren).t (open|running|in us"
                + "e)|(after|when) you (close|leave) the app|screen is (off|locked)|(not|n.t) (actively )?usi"
                + "ng (the|our|this) (app|application|service)|background|all the time|\\ballow[^.]{0,60}alway"
                + "s|always[^.]{0,20}(allow|\\bon\\b|access)|access always)|((?<!account )(?<!account is )(?<!a"
                + "ccount has been )closed or not in use|(?<!with the )(app|application|it|services?) (is|are"
                + "|has|was)?( been)? ?(closed|minimi[sz]ed|not (in use|open|running|being used))|not in use|"
                + "(isn|aren).t (open|running|in use)|(after|when) you (close|leave) the app|screen is (off|l"
                + "ocked)|(not|n.t) (actively )?using (the|our|this) (app|application|service)|background|all"
                + " the time|\\ballow[^.]{0,60}always|always[^.]{0,20}(allow|\\bon\\b|access)|access always)[^.]"
                + "{0,300}location",
            "background location and geofences"},
        {"contacts", "ios.NSContactsUsageDescription",
            "(?i)\\bcontacts\\b(?! are listed| us\\b)|(address|phone) ?book|contact list",
            "address book"},
        {"calendar", "ios.NSCalendarsFullAccessUsageDescription",
            "(?i)calendar(?![ -](years?|months?|quarters?|weeks?|days?)\\b)",
            "device calendar"},
        {"reminders", "ios.NSRemindersFullAccessUsageDescription", "(?i)reminder", "reminders"},
        {"biometrics", "ios.NSFaceIDUsageDescription",
            "(?i)(face|touch) ?id|biometric|fingerprint",
            "Face ID / Touch ID"},
        {"motion", "ios.NSMotionUsageDescription",
            "(?i)\\bmotion|physical activity|activity recognition|pedometer|acceleromet|gyroscope|\\bstep"
                + " (count|goal)|\\b(counts?|counting|tracks?|records?|reads?|number of|daily|your) (the |your"
                + " |daily )*steps\\b(?! (designed|to)\\b)|\\bsteps (you take|you walk|walked|taken)\\b(?! to\\b)|"
                + "\\bsteps,? (and |or )?(your )?(distance|sleep|calories|heart)",
            "motion sensors, VR head tracking"},
        {"bluetooth", "ios.NSBluetoothAlwaysUsageDescription", "(?i)bluetooth", "Bluetooth"},
        {"nfc", "ios.NFCReaderUsageDescription", "(?i)nfc", "NFC tag reading"},
        {"speech", "ios.NSSpeechRecognitionUsageDescription",
            "(?i)speech", "speech recognition (may use Apple's servers)"},
        {"local-network", "ios.NSLocalNetworkUsageDescription", "(?i)local network", "local network"},
        {"nearby", "ios.NSNearbyInteractionUsageDescription", "(?i)nearby", "Nearby Interaction, peer to peer"},
        {"health", "ios.NSHealthShareUsageDescription;ios.NSHealthUpdateUsageDescription",
            "(?i)\\bhealth(?! (and|or) safety)|heart rate|sleep|workout|exercise session|calories|fitnes"
                + "s(?! for (a|any) particular)|blood|\\bweight|body mass|\\bsteps you (take|walk)\\b(?! to\\b)|("
                + "your|daily|count) steps",
            "HealthKit and Health Connect"},
        {"home", "ios.NSHomeKitUsageDescription",
            "(?i)home ?kit|apple home|smart (home|device)|\\bhome (accessor|automation|devices? (?!setti"
                + "ngs))|\\bmatter (device|accessor)|(use|using|with|over|through|support|supports|control) (?"
                + "-i:Matter)\\b",
            "HomeKit and Matter"},
        {"siri", "ios.NSSiriUsageDescription", "(?i)\\bsiri\\b", "Siri and App Intents"},
        {"notifications", "", "(?i)notification", "local notifications"},
        {"push", "ios.includePush",
            "(?i)push", "remote push (tied to the app's identity, sends a device key to a server)"},
        {"background", "ios.background_modes", "(?i)background", "background modes and background work"},
        {"purchases", "", "(?i)purchase", "in-app purchase, wallet"},
        {"sign-in", "", "(?i)sign.?in|login", "Sign in with Apple, Facebook, Google and other identity providers"},
        {"ads", "", "(?i)\\bads?\\b|advertis", "ad networks (tracking)"},
        {"analytics", "", "(?i)analytics", "analytics providers"},
        {"crash-reporting", "", "(?i)crash", "crash reports sent to a server"},
        {"telemetry", "", "(?i)telemetry", "telemetry export"},
        {"cloud-ai", "",
            "(?i)(?<![.@])(\\b|open)AI\\b|\\bA\\.I\\.|language model|artificial intelligence|LLM|GPT|(?-i:Ge"
                + "mini|Claude|Anthropic|Mistral)",
            "cloud AI providers"},
        {"app-review", "", "(?i)review|rating", "store rating prompt (rates the host app)"},
        {"calls", "", "(?i)call", "CallKit and VoIP"},
        {"wifi", "", "(?i)wi-?fi", "Wi-Fi information and hotspot configuration"},
        {"vpn", "", "(?i)vpn", "VPN"},
        {"surfaces", "", "(?i)widget|live activit", "widgets and Live Activities"},
        {"wearable", "", "(?i)watch|wearable", "watch companion"},
        {"device-integrity", "", "(?i)attest|integrity", "App Attest"},
        {"game-services", "", "(?i)game center|game services", "Game Center"},
        {"continuity", "", "(?i)handoff|continuity", "Handoff"},
        {"webrtc", "", "(?i)webrtc|stun|turn", "WebRTC peers and relay servers"},
    };

    /// As AREAS, for what only Android asks for. No hint has a text for it.
    private static final String[][] ANDROID_ONLY = {
        {"sms", "",
            "(?i)\\bsms\\b|(your|read|reads|receive|receives|incoming) text messages?",
            "text messages"},
        {"phone", "",
            "(?i)phone calls?|call (logs?|history)|caller id|\\bdial(s|ing|er)?\\b|\\bcan call (a|an|the|y"
                + "our) (?!number|toll)|(incoming|outgoing|making|makes?|placing|places?|answering|answers?|r"
                + "eceiving|receives?) ((and|or) \\w+ )?(a |the )?calls?\\b(?! to our)|\\bcalls (you|that)",
            "phone calls and the call log"},
        {"phone-state", "", "(?i)\\bphone\\b|device (id|information|data)", "the state and number of the phone"},
        {"accounts", "", "(?i)\\baccounts?\\b", "the accounts on the device"},
        {"wifi-devices", "", "(?i)wi-?fi|nearby", "devices found over Wi-Fi"},
        {"body-sensors", "", "(?i)health|heart|sensor", "heart rate and other body sensors"},
        {"photo-places", "", "(?i)location|photo", "where a picture was taken"},
    };
    /// `{permission of Android, question of a browser or key of Apple, area it belongs to}`.
    private static final String[][] NAMES = {
        {"NSBluetooth\\w*", "bluetooth"},
        {"NSCalendars\\w*", "calendar"},
        {"NSReminders\\w*", "reminders"},
        {"NSLocationAlways\\w*", "location-background"},
        {"NSLocation\\w*", "location"},
        {"NSNearbyInteraction\\w*", "nearby"},
        {"NSHealth\\w*|.*\\.permission\\.health\\..*", "health"},
        {"CAMERA|Camera", "camera"},
        {"RECORD_AUDIO|Microphone", "microphone"},
        {"READ_MEDIA_(IMAGES|VIDEO|VISUAL_USER_SELECTED)", "photos"},
        {"ACCESS_(FINE|COARSE)_LOCATION|Location", "location"},
        {"ACCESS_BACKGROUND_LOCATION", "location-background"},
        {"(READ|WRITE)_CONTACTS", "contacts"},
        {"(READ|WRITE)_CALENDAR", "calendar"},
        {"ACTIVITY_RECOGNITION", "motion"},
        {"BLUETOOTH_(SCAN|CONNECT|ADVERTISE)|Bluetooth", "bluetooth"},
        {"UWB_RANGING|RANGING", "nearby"},
        {"(READ|WRITE)_CALL_LOG|PROCESS_OUTGOING_CALLS|CALL_PHONE|ANSWER_PHONE_CALLS", "phone"},
        {"READ_PHONE_(STATE|NUMBERS)", "phone-state"},
        {"(READ|RECEIVE|SEND)_SMS|RECEIVE_(MMS|WAP_PUSH)", "sms"},
        {"GET_ACCOUNTS", "accounts"},
        {"NEARBY_WIFI_DEVICES", "wifi-devices"},
        {"BODY_SENSORS(_BACKGROUND)?", "body-sensors"},
        {"ACCESS_MEDIA_LOCATION", "photo-places"},
    };
    private static final Pattern LINE = Pattern.compile("([\\w-]+)\\s+(declare|simulate)\\s+--\\s*(\\S.*)");
    private static final Pattern PURPOSE = Pattern.compile("ios\\.((NS|NFC)\\w+|location)UsageDescription");
    private static final String[] IDS = {"CAPABILITIES-MISSING", "CAPABILITY-SYNTAX", "CAPABILITY-UNKNOWN",
        "CAPABILITY-UNDECIDED", "CAPABILITY-UNDECLARED", "CAPABILITY-PROMPT-UNUSED"};

    private final Findings out;
    private final Project project;
    private final Hints hints;

    private final Permissions permissions;

    CapabilityRules(Findings out, Project project, Hints hints, Permissions permissions) {
        this.permissions = permissions;
        this.out = out;
        this.project = project;
        this.hints = hints;
    }

    void run() throws IOException {
        String policy = project.policy() == null ? null
                : new String(Files.readAllBytes(project.policy().toPath()), StandardCharsets.UTF_8)
                        .replace("&nbsp;", " ").replaceAll("[\\s\\u00a0]+", " ").replace('\u2019', '\'');
        if (policy == null) {
            out.notChecked("POLICY-OMITS", "The advisor was not given the privacy policy.",
                    "Pass its text with -Dadvisor.policy=<file>.");
        }
        File file = project.capabilities();
        if (file.isFile()) {
            decide(file, policy);
        } else if (hints.on("ios.interpHost")) {
            out.blocker(IDS[0], project.path(file), "The application runs programs its users write (ios.interpHost=true), so "
                    + "no scan can tell what they reach.", "Write the file, with a line for each of the " + AREAS.length
                    + " areas: <area> declare|simulate -- <reason>.");
            for (int i = 1; i < IDS.length; i++) {
                out.notChecked(IDS[i], "There is no " + project.path(file) + '.', "Write the file.");
            }
        } else {
            for (String id : IDS) {
                out.notApplicable(id, "The application runs no programs of its users.");
            }
        }
        if (policy != null) {
            for (String[] c : AREAS) {
                for (String n : c[1].split("[;|]")) {
                    if (PURPOSE.matcher(n).matches() && isSet(n)) {
                        omits(c, policy);
                        break;
                    }
                }
            }
        }
        if (policy != null) {
            asked(policy);
            out.settle("POLICY-OMITS", "Compared " + project.path(project.policy())
                    + " with the texts of the prompts and with the permissions.");
        }
        for (String id : IDS) {
            out.settle(id, "Read " + project.path(file) + '.');
        }
    }

    /// Compares the policy with the permissions, which a hint need not have set.
    private void asked(String policy) {
        for (Permission p : permissions.all()) {
            // The Mac build writes the texts for the calendar and for reminders together: only the one
            // the phone asks for is used.
            if (p.target() == Target.MAC && (isSpare(p, "NSReminders", "NSCalendars") || isSpare(p, "NSCalendars", "NSReminders"))) {
                continue;
            }
            if (p.level() == Permission.Level.PROMPT || p.level() == Permission.Level.RESTRICTED) {
                String[] area = areaOf(p.name());
                if (area.length > 0) {
                    omits(area, policy);
                }
            }
        }
    }

    private boolean isSpare(Permission p, String key, String other) {
        return p.name().startsWith(key) && !asksOnPhone(key) && asksOnPhone(other);
    }

    private boolean asksOnPhone(String key) {
        for (Permission p : permissions.all()) {
            if (p.target() == Target.IOS && p.name().startsWith(key)) {
                return true;
            }
        }
        return false;
    }

    /// The row a permission belongs to, or none when a policy need not name it.
    private static String[] areaOf(String permission) {
        String name = permission.substring(permission.lastIndexOf('.') + 1);
        for (String[] c : AREAS) {
            if (Arrays.asList(c[1].split("[;|]")).contains("ios." + name)) {
                return c;
            }
        }
        for (String[] n : NAMES) {
            if ((name.matches(n[0]) || permission.matches(n[0]))) {
                for (String[][] table : new String[][][] {AREAS, ANDROID_ONLY}) {
                    for (String[] c : table) {
                        if (c[0].equals(n[1])) {
                            return c;
                        }
                    }
                }
            }
        }
        return new String[0];
    }

    /// Whether a policy, on one line, mentions an area.
    static boolean mentions(String area, String policy) {
        for (String[][] table : new String[][][] {AREAS, ANDROID_ONLY}) {
            for (String[] c : table) {
                if (c[0].equals(area)) {
                    return Pattern.compile(c[2]).matcher(policy).find();
                }
            }
        }
        throw new IllegalArgumentException(area);
    }

    private void omits(String[] area, String policy) {
        if (!mentions(area[0], policy)) {
            for (Check c : out.all()) {
                if ("POLICY-OMITS".equals(c.rule().id()) && c.message().startsWith("It never mentions " + area[0] + ' ')) {
                    return;
                }
            }
            out.warning("POLICY-OMITS", project.path(project.policy()), "It never mentions " + area[0] + " (" + area[3]
                    + "), which the application declares.", "Say when it is used and where the data goes.").about(area[0]);
        }
    }

    private void decide(File file, String policy) throws IOException {
        String path = project.path(file);
        Map<String, String> decided = new LinkedHashMap<String, String>();
        List<String> lines = Files.readAllLines(file.toPath(), StandardCharsets.UTF_8);
        for (int i = 0; i < lines.size(); i++) {
            String l = lines.get(i).trim();
            if (l.isEmpty() || l.charAt(0) == '#') {
                continue;
            }
            Matcher m = LINE.matcher(l);
            if (!m.matches()) {
                out.blocker("CAPABILITY-SYNTAX", path + ':' + (i + 1), "Not <area> declare|simulate -- <reason>: " + l,
                        "Fix the line. The reason is required.");
                continue;
            }
            if (!isArea(m.group(1))) {
                out.warning("CAPABILITY-UNKNOWN", path + ':' + (i + 1), "There is no area " + m.group(1) + '.',
                        "Use one of " + names() + '.');
            }
            decided.put(m.group(1), m.group(2));
        }
        for (String[] c : AREAS) {
            String d = decided.get(c[0]);
            if (d == null) {
                out.blocker("CAPABILITY-UNDECIDED", path, "Nothing is decided for " + c[0] + " (" + c[3] + ").",
                        "Add \"" + c[0] + " declare -- ...\" or \"" + c[0] + " simulate -- ...\".").about(c[0]);
                continue;
            }
            boolean declared = "declare".equals(d);
            if (!c[1].isEmpty()) {
                for (String n : c[1].split(";")) {
                    area(path, c[0], n, declared);
                }
            }
            if (declared && policy != null) {
                omits(c, policy);
            }
        }
    }

    /// A text that is turned off is not set.
    private boolean isSet(String hint) {
        return (PURPOSE.matcher(hint).matches() ? hints.text(hint) : hints.get(hint)) != null;
    }

    /// `either` holds the hints of which one is enough, separated by a bar.
    private void area(String path, String area, String either, boolean declared) {
        String[] names = either.split("\\|");
        boolean set = false;
        for (String hint : names) {
            set |= isSet(hint);
            if (!declared) {
                unused(path, area, hint);
            }
        }
        if (declared && !set) {
            String hint = names[names.length - 1];
            out.blocker("CAPABILITY-UNDECLARED", path, area + " is marked declare, and " + hint + " is not set, so it is left "
                    + "out of the build or refused.", "Set the hint, or mark the area simulate and simulate it.").about(area);
        }
    }

    private void unused(String path, String area, String hint) {
        if (PURPOSE.matcher(hint).matches() && isSet(hint)) {
            out.warning("CAPABILITY-PROMPT-UNUSED", path, area + " is marked simulate, and " + hint + " is set, so the "
                    + "application asks for something the simulation never uses.", "Remove the hint, or mark the area "
                    + "declare.").with(Fix.remove(hint));
        }
    }

    private static boolean isArea(String name) {
        for (String[] c : AREAS) {
            if (c[0].equals(name)) {
                return true;
            }
        }
        return false;
    }

    static String names() {
        StringBuilder sb = new StringBuilder();
        for (String[] c : AREAS) {
            sb.append(sb.length() == 0 ? "" : ", ").append(c[0]);
        }
        return sb.toString();
    }
}
