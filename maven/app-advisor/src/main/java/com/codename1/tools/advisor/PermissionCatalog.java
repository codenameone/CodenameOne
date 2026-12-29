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

import java.util.regex.Pattern;

/// What each permission, purpose string, entitlement and background mode means to the user and
/// to the store. Rows are `{name (a regular expression), level, what it does, how to do without}`.
final class PermissionCatalog {
    private static final String[][] ANDROID = {
        {"ACCESS_BACKGROUND_LOCATION",
            "RESTRICTED",
            "Follows the user while the application is closed. Play wants a declaration, a video and "
                + "a core feature that needs it.",
            "Use location only while the application is open."},
        {"ACCESS_FINE_LOCATION",
            "PROMPT",
            "Knows where the user is to within a few metres.",
            "Approximate location is enough for a city, a region or the weather."},
        {"ACCESS_COARSE_LOCATION", "PROMPT", "Knows roughly where the user is.", "Let the user type a place."},
        {"ACCESS_MEDIA_LOCATION",
            "PROMPT",
            "Reads the place a photo was taken.",
            "Do without the location in photos."},
        {"CAMERA", "PROMPT", "Takes pictures and video.", "Ask when the user opens the feature, not at launch."},
        {"RECORD_AUDIO", "PROMPT", "Records sound.", "Ask when the user starts a recording, not at launch."},
        {"READ_CONTACTS",
            "PROMPT",
            "Reads the whole address book. Play asks why.",
            "Use the system contact picker, which hands over only what the user picks."},
        {"WRITE_CONTACTS",
            "PROMPT",
            "Changes and deletes contacts.",
            "Remove it unless the application edits the address book."},
        {"GET_ACCOUNTS", "PROMPT", "Lists the accounts on the device.", "Sign the user in with a provider instead."},
        {"READ_CALENDAR",
            "PROMPT",
            "Reads every event on the device.",
            "Ask when the user opens the calendar feature."},
        {"WRITE_CALENDAR", "PROMPT", "Changes and deletes events.", "Ask when the user saves an event."},
        {"READ_PHONE_STATE",
            "PROMPT",
            "Reads the phone number state and the network.",
            "Few applications need it; check which library asks."},
        {"READ_PHONE_NUMBERS",
            "PROMPT",
            "Reads the phone number.",
            "Let the user type the number and confirm it with a code."},
        {"CALL_PHONE",
            "PROMPT",
            "Places a call without the dialer.",
            "Open the dialer with the number, which needs no permission."},
        {"ANSWER_PHONE_CALLS", "PROMPT", "Answers calls.", "Remove it unless the application handles calls."},
        {"READ_CALL_LOG|WRITE_CALL_LOG|PROCESS_OUTGOING_CALLS",
            "RESTRICTED",
            "Reads who the user called. Play refuses it unless the application is the default phone "
                + "or assistant handler.",
            "Remove it."},
        {"READ_SMS|RECEIVE_SMS|SEND_SMS|RECEIVE_MMS|RECEIVE_WAP_PUSH",
            "RESTRICTED",
            "Reads or sends text messages, which can cost money and carry codes. Play refuses it "
                + "unless the application is the default SMS handler.",
            "Read a sign-in code with the SMS Retriever, which needs no permission."},
        {"READ_MEDIA_IMAGES|READ_MEDIA_VIDEO",
            "RESTRICTED",
            "Reads every photo or video. Play allows it only when that is the core purpose of the "
                + "application.",
            "Use Display.openGallery, the system picker."},
        {"READ_MEDIA_VISUAL_USER_SELECTED",
            "PROMPT",
            "Reads the photos the user selected.",
            "Use Display.openGallery, the system picker."},
        {"READ_MEDIA_AUDIO",
            "PROMPT",
            "Reads every sound file on the device.",
            "Remove it unless the application plays the user's own music."},
        {"READ_EXTERNAL_STORAGE",
            "PROMPT",
            "Reads shared storage on Android 12 and older.",
            "The system picker needs no permission."},
        {"WRITE_EXTERNAL_STORAGE",
            "PROMPT",
            "Writes to shared storage. The build limits it to Android 12 and older, where the "
                + "gallery needs it.",
            "Nothing to do; newer versions of Android never see it."},
        {"MANAGE_EXTERNAL_STORAGE",
            "RESTRICTED",
            "Reads and changes every file. Play refuses it unless the application is a file manager, "
                + "a backup or an antivirus tool.",
            "Use the system file picker."},
        {"QUERY_ALL_PACKAGES",
            "RESTRICTED",
            "Lists every application installed. Play wants a declaration.",
            "Name the packages the application talks to in <queries>."},
        {"REQUEST_INSTALL_PACKAGES", "RESTRICTED", "Installs other applications. Play restricts it.", "Remove it."},
        {"REQUEST_DELETE_PACKAGES", "RESTRICTED", "Removes other applications.", "Remove it."},
        {"SCHEDULE_EXACT_ALARM",
            "PROMPT",
            "Wakes the device at an exact time. From Android 14 the user has to allow it in the system "
                + "settings.",
            "An inexact alarm is enough for most reminders."},
        {"USE_EXACT_ALARM",
            "RESTRICTED",
            "Exact alarms without asking. Play allows it only for alarm clocks and calendars.",
            "Remove it unless the application is one."},
        {"SYSTEM_ALERT_WINDOW",
            "RESTRICTED",
            "Draws over other applications. Play restricts it, and the user must turn it on in "
                + "Settings.",
            "Show a notification instead."},
        {"BIND_ACCESSIBILITY_SERVICE",
            "RESTRICTED",
            "Reads and controls the whole screen. Play allows it only to help people with "
                + "disabilities.",
            "Remove it."},
        {"PACKAGE_USAGE_STATS", "RESTRICTED", "Reads which applications the user opens.", "Remove it."},
        {"WRITE_SETTINGS", "RESTRICTED", "Changes the system settings.", "Remove it."},
        {"USE_FULL_SCREEN_INTENT",
            "RESTRICTED",
            "Opens the application over the lock screen. Play grants it by default only to calling "
                + "and alarm applications.",
            "Use an ordinary notification."},
        {"FOREGROUND_SERVICE_[A-Z_]+",
            "RESTRICTED",
            "Keeps working while the application is not on screen. The Play Console asks what each "
                + "type is for, with a video.",
            "Remove the feature that needs it, or prepare the declaration."},
        {"POST_NOTIFICATIONS",
            "PROMPT",
            "Shows notifications. The user is asked on Android 13 and newer.",
            "Ask after the user turns on something that notifies."},
        {"BODY_SENSORS|BODY_SENSORS_BACKGROUND",
            "PROMPT",
            "Reads the heart rate and other body sensors. Play treats it as health data.",
            "Remove it unless the application is about health."},
        {"ACTIVITY_RECOGNITION",
            "PROMPT",
            "Knows when the user walks, runs or drives.",
            "Remove it unless the application counts steps or trips."},
        {"health\\.[A-Z_]+",
            "RESTRICTED",
            "Reads or writes health records. Play wants a declaration and a privacy policy that "
                + "covers it.",
            "Ask only for the types the application shows."},
        {"BLUETOOTH_SCAN",
            "PROMPT",
            "Finds Bluetooth devices nearby, which can reveal where the user is.",
            "Ask when the user connects a device."},
        {"BLUETOOTH_CONNECT|BLUETOOTH_ADVERTISE",
            "PROMPT",
            "Talks to Bluetooth devices nearby.",
            "Ask when the user connects a device."},
        {"NEARBY_WIFI_DEVICES|UWB_RANGING|RANGING",
            "PROMPT",
            "Finds devices nearby.",
            "Ask when the user connects a device."},
        {"BIND_VPN_SERVICE",
            "RESTRICTED",
            "Sees all network traffic. Play allows it only when a VPN is the core feature.",
            "Remove it."},
        {"USE_SIP", "PROMPT", "Places calls over the internet.", "Remove it unless the application is a phone."},
        {"REQUEST_IGNORE_BATTERY_OPTIMIZATIONS",
            "RESTRICTED",
            "Keeps running when the system would stop it. Play allows it only when the core feature "
                + "cannot work otherwise.",
            "Use background work, which the system schedules."},
        {"ACCESS_NOTIFICATION_POLICY",
            "RESTRICTED",
            "Changes Do Not Disturb. The user must turn it on in Settings.",
            "Remove it."},
        {"(ACCESS_MOCK_LOCATION|ACCOUNT_MANAGER|BATTERY_STATS|BIND_.*|BLUETOOTH_PRIVILEGED|"
                + "BROADCAST_(PACKAGE_REMOVED|SMS|WAP_PUSH)|CALL_PRIVILEGED|CAPTURE_.*|"
                + "CHANGE_(COMPONENT_ENABLED_STATE|CONFIGURATION)|CONTROL_LOCATION_UPDATES|"
                + "DELETE_(CACHE_FILES|PACKAGES)|DIAGNOSTIC|DUMP|FACTORY_TEST|INSTALL_.*|LOCATION_HARDWARE|"
                + "MANAGE_DOCUMENTS|MASTER_CLEAR|MEDIA_CONTENT_CONTROL|MODIFY_PHONE_STATE|MOUNT_.*|"
                + "READ_(FRAME_BUFFER|INPUT_STATE|LOGS)|REBOOT|SET_(ALWAYS_FINISH|ANIMATION_SCALE|"
                + "DEBUG_APP|PREFERRED_APPLICATIONS|PROCESS_LIMIT|TIME|TIME_ZONE)|STATUS_BAR|"
                + "UPDATE_DEVICE_STATS|WRITE_(APN_SETTINGS|GSERVICES|SECURE_SETTINGS))",
            "NORMAL",
            "The system gives it only to its own or to test applications, so it does nothing here.",
            ""},
        {"MANAGE_OWN_CALLS", "NORMAL", "Shows the application's own calls in the system.", ""},
        {"FOREGROUND_SERVICE", "NORMAL", "Runs a service with a notification.", ""},
        {"INTERNET", "NORMAL", "Uses the network. Every Codename One application has it.", ""},
        {"ACCESS_NETWORK_STATE|ACCESS_WIFI_STATE|CHANGE_WIFI_STATE|CHANGE_NETWORK_STATE|"
                + "CHANGE_WIFI_MULTICAST_STATE",
            "NORMAL",
            "Reads or changes the state of the network.",
            ""},
        {"VIBRATE|WAKE_LOCK|RECEIVE_BOOT_COMPLETED|NFC|BLUETOOTH|BLUETOOTH_ADMIN|USE_BIOMETRIC|"
                + "USE_FINGERPRINT|FLASHLIGHT|MODIFY_AUDIO_SETTINGS|EXPAND_STATUS_BAR|SET_ALARM|"
                + "USE_CREDENTIALS|MANAGE_ACCOUNTS|HIDE_OVERLAY_WINDOWS|POST_PROMOTED_NOTIFICATIONS|"
                + "HIGH_SAMPLING_RATE_SENSORS|REQUEST_COMPANION_[A-Z_]+|ACCESS_LOCATION_EXTRA_COMMANDS|"
                + "READ_BASIC_PHONE_STATE|CREDENTIAL_[A-Z_]+|DETECT_SCREEN_CAPTURE|NFC_[A-Z_]+|"
                + "READ_SYNC_SETTINGS|READ_SYNC_STATS|SET_WALLPAPER|SET_WALLPAPER_HINTS|TRANSMIT_IR|"
                + "USE_LOCATION_BUTTON|KILL_BACKGROUND_PROCESSES|REORDER_TASKS|GET_PACKAGE_SIZE|"
                + "WRITE_SYNC_SETTINGS|DISABLE_KEYGUARD",
            "NORMAL",
            "Granted at install without a question.",
            ""},
    };

    private static final String[][] ANDROID_OTHER = {
        {"com\\.android\\.vending\\.BILLING", "NORMAL", "Sells through Google Play.", ""},
        {"com\\.google\\.android\\.gms\\.permission\\.AD_ID",
            "RESTRICTED",
            "Reads the advertising ID. The Play Console asks what it is for, and an application for "
                + "children may not have it.",
            "Remove the ads or analytics library that adds it, or answer the advertising ID "
                + "declaration."},
        {"com\\.google\\.android\\.gms\\.permission\\.ACTIVITY_RECOGNITION",
            "PROMPT",
            "Knows when the user walks, runs or drives.",
            "Remove it unless the application counts steps or trips."},
        {"androidx\\.car\\.app\\.[A-Z_]+",
            "NORMAL",
            "Shows screens in Android Auto. Google reviews the car screens separately.",
            ""},
        {"com\\.google\\.android\\.c2dm\\.permission\\.RECEIVE|.*\\.permission\\.C2D_MESSAGE",
            "NORMAL",
            "Receives push messages.",
            ""},
        {".*\\.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION",
            "NORMAL",
            "Keeps other applications from sending to this one.",
            ""},
    };

    private static final String[][] PURPOSE_STRINGS = {
        {"NSCameraUsageDescription",
            "PROMPT",
            "Takes pictures and video.",
            "Ask when the user opens the feature, not at launch."},
        {"NSMicrophoneUsageDescription", "PROMPT", "Records sound.", "Ask when the user starts a recording."},
        {"NSPhotoLibraryUsageDescription",
            "PROMPT",
            "Reads the photo library. A single pick uses the system picker and does not ask.",
            "Pick one item with GALLERY_IMAGE."},
        {"NSPhotoLibraryAddUsageDescription",
            "PROMPT",
            "Adds pictures to the photo library.",
            "Ask when the user saves a picture."},
        {"NSLocationWhenInUseUsageDescription|NSLocationUsageDescription",
            "PROMPT",
            "Knows where the user is while the application is open.",
            "Let the user type a place."},
        {"NSLocationAlways[A-Za-z]*UsageDescription",
            "PROMPT",
            "Follows the user while the application is closed. App Review asks for the feature that "
                + "needs it.",
            "Use location only while the application is open."},
        {"NSLocationTemporaryUsageDescriptionDictionary",
            "PROMPT",
            "Asks for the exact location once.",
            "Approximate location is enough for most features."},
        {"NSContactsUsageDescription", "PROMPT", "Reads the whole address book.", "Use the system contact picker."},
        {"NSCalendars[A-Za-z]*UsageDescription",
            "PROMPT",
            "Reads or adds calendar events.",
            "Ask when the user opens the calendar feature."},
        {"NSReminders[A-Za-z]*UsageDescription",
            "PROMPT",
            "Reads or adds reminders.",
            "Ask when the user opens the feature."},
        {"NSFaceIDUsageDescription",
            "PROMPT",
            "Signs the user in with Face ID.",
            "Offer it after the user has signed in once."},
        {"NSBluetooth[A-Za-z]*UsageDescription",
            "PROMPT",
            "Finds and talks to Bluetooth devices nearby.",
            "Ask when the user connects a device."},
        {"NSLocalNetworkUsageDescription",
            "PROMPT",
            "Finds devices on the local network.",
            "Ask when the user looks for a device."},
        {"NSNearbyInteraction[A-Za-z]*UsageDescription",
            "PROMPT",
            "Measures the distance to devices nearby.",
            "Ask when the user starts the feature."},
        {"NSMotionUsageDescription",
            "PROMPT",
            "Reads the motion sensors and the steps.",
            "Ask when the user starts the feature."},
        {"NSSpeechRecognitionUsageDescription",
            "PROMPT",
            "Turns speech into text, which may go to Apple.",
            "Ask when the user starts dictating."},
        {"NSUserTrackingUsageDescription",
            "PROMPT",
            "Follows the user across other companies' applications and sites.",
            "Without tracking, remove the SDK and the prompt."},
        {"NSHealth[A-Za-z]*UsageDescription",
            "PROMPT",
            "Reads or writes health records. They may not reach advertising, analytics or iCloud "
                + "(5.1.3).",
            "Ask only for the types the application shows."},
        {"NSHomeKitUsageDescription",
            "PROMPT",
            "Controls the devices in the home.",
            "Ask when the user opens the feature."},
        {"NSSiriUsageDescription", "PROMPT", "Lets Siri use the application.", "Ask when the user adds a shortcut."},
        {"NFCReaderUsageDescription", "PROMPT", "Reads NFC tags.", "Ask when the user scans a tag."},
        {"NSAppleMusicUsageDescription",
            "PROMPT",
            "Reads the music library.",
            "Remove it unless the application plays the user's own music."},
        {"NSFallDetectionUsageDescription",
            "PROMPT",
            "Learns when the user falls.",
            "Remove it unless the application is about safety."},
        {"NS(Desktop|Documents|Downloads)FolderUsageDescription",
            "PROMPT",
            "Reads a folder of the user.",
            "Let the user pick the file."},
        {"NSAppleEventsUsageDescription", "PROMPT", "Controls other applications.", "Remove it."},
    };

    private static final String[][] ENTITLEMENTS = {
        {"aps-environment",
            "NORMAL",
            "Receives push notifications. The App ID needs the Push Notifications capability.",
            "Remove push, or turn it on for the App ID."},
        {"com\\.apple\\.developer\\.healthkit.*",
            "RESTRICTED",
            "Uses HealthKit. The App ID needs the capability.",
            "Turn it on for the App ID, or remove the health feature."},
        {"com\\.apple\\.developer\\.homekit",
            "RESTRICTED",
            "Uses HomeKit. The App ID needs the capability.",
            "Turn it on for the App ID, or remove the home feature."},
        {"com\\.apple\\.developer\\.matter\\..*",
            "RESTRICTED",
            "Adds Matter accessories. The App ID needs the capability.",
            "Turn it on for the App ID, or remove accessory setup."},
        {"com\\.apple\\.developer\\.networking\\.(networkextension|vpn\\.api)",
            "RESTRICTED",
            "Runs a VPN or a network filter. Apple asks for a company account.",
            "Turn it on for the App ID and submit from a company account, or remove the VPN."},
        {"com\\.apple\\.developer\\.networking\\..*",
            "NORMAL",
            "Changes or reads the network. The App ID needs the capability.",
            "Turn it on for the App ID, or remove the feature."},
        {"com\\.apple\\.developer\\.nfc\\..*",
            "NORMAL",
            "Reads NFC tags. The App ID needs the capability.",
            "Turn it on for the App ID, or remove the NFC feature."},
        {"com\\.apple\\.developer\\.applesignin",
            "NORMAL",
            "Signs in with Apple. The App ID needs the capability.",
            "Turn it on for the App ID, or remove the sign-in button."},
        {"com\\.apple\\.developer\\.associated-domains",
            "NORMAL",
            "Opens the links of a web site. The site has to name the application.",
            "Turn it on for the App ID, or remove the domains."},
        {"com\\.apple\\.developer\\.payment-pass-provisioning",
            "RESTRICTED",
            "Adds cards to Wallet. Apple grants it to card issuers.",
            "Ask Apple for it before you submit, or remove the feature."},
        {"com\\.apple\\.developer\\.in-app-payments",
            "NORMAL",
            "Takes Apple Pay. The App ID needs a merchant ID.",
            "Turn it on for the App ID, or remove Apple Pay."},
        {"com\\.apple\\.developer\\.usernotifications\\.(critical-alerts|filtering)",
            "RESTRICTED",
            "Special notifications. Apple grants it on request.",
            "Use ordinary notifications."},
        {"com\\.apple\\.developer\\.usernotifications\\..*",
            "NORMAL",
            "Special notifications. The App ID needs the capability.",
            "Use ordinary notifications."},
        {"com\\.apple\\.developer\\.family-controls",
            "RESTRICTED",
            "Controls what a child can use. Apple grants it on request.",
            "Ask Apple for it before you submit, or remove the feature."},
        {"com\\.apple\\.developer\\.(carplay.*|playable-content)",
            "RESTRICTED",
            "Shows screens in CarPlay. Apple grants it on request.",
            "Ask Apple for it before you submit, or remove CarPlay."},
        {"com\\.apple\\.developer\\.(devicecheck\\.appattest-environment|game-center|siri|icloud.*|"
                + "ubiquity.*|default-data-protection|weatherkit|kernel\\..*|declared-age-range|"
                + "pass-type-identifiers|authentication-services\\..*)",
            "NORMAL",
            "Uses an Apple service. The App ID needs the capability.",
            "Remove the feature that needs it."},
        {"com\\.apple\\.security\\.application-groups|keychain-access-groups",
            "NORMAL",
            "Shares data between the application and its extensions.",
            "Remove the extension that needs it."},
        {"com\\.apple\\.security\\.app-sandbox",
            "NORMAL",
            "Runs in the sandbox, which the Mac App Store requires.",
            ""},
        {"com\\.apple\\.security\\.network\\..*", "NORMAL", "Uses the network from the sandbox.", ""},
        {"com\\.apple\\.security\\.device\\.(camera|audio-input|microphone)",
            "PROMPT",
            "Uses the camera or the microphone. macOS asks the user.",
            "Remove the capture feature."},
        {"com\\.apple\\.security\\.(device|print|personal-information|assets)\\b.*",
            "PROMPT",
            "Reaches a device or personal data from the sandbox.",
            "Remove the feature that needs it."},
        {"com\\.apple\\.security\\.files\\..*", "NORMAL", "Opens the files the user picks.", ""},
        {"com\\.apple\\.security\\.cs\\..*",
            "RESTRICTED",
            "Loosens the hardened runtime. App Review asks why.",
            "Remove it unless a library cannot run without it."},
        {"com\\.apple\\.security\\.(get-task-allow)",
            "RESTRICTED",
            "Lets a debugger attach. Not for a release.",
            "Remove it."},
        {"com\\.apple\\.security\\.temporary-exception\\..*",
            "RESTRICTED",
            "An exception to the sandbox. App Review asks why.",
            "Remove it."},
    };

    private static final String[][] BACKGROUND_MODES = {
        {"audio",
            "RESTRICTED",
            "Plays or records in the background. Apple rejects it without sound the user can hear "
                + "(2.5.4).",
            "Tell the reviewer which feature needs it, or remove the mode."},
        {"location",
            "RESTRICTED",
            "Follows the user in the background. Apple asks for the feature that needs it (2.5.4).",
            "Tell the reviewer which feature needs it, or remove the mode."},
        {"voip", "RESTRICTED", "Takes calls in the background. Every push has to report a call.",
            "Tell the reviewer which feature needs it, or remove the mode."},
        {"fetch|processing|remote-notification",
            "NORMAL",
            "Refreshes in the background.",
            "Remove the mode if nothing uses it."},
        {"bluetooth-central|bluetooth-peripheral|external-accessory|nearby-interaction",
            "RESTRICTED",
            "Talks to accessories in the background. Apple asks which.",
            "Tell the reviewer which feature needs it, or remove the mode."},
        {".*",
            "RESTRICTED",
            "Works in the background. Apple asks for the feature that needs it (2.5.4).",
            "Tell the reviewer which feature needs it, or remove the mode."},
    };

    private static final String[] UNKNOWN = {"", "UNKNOWN", "Not one the advisor knows. Read what the platform says about "
            + "it before the upload.", "Remove it unless a feature needs it."};

    private PermissionCatalog() {
    }

    /// The row of an Android permission by its full name.
    static String[] android(String name) {
        String prefix = "android.permission.";
        return name.startsWith(prefix) ? find(ANDROID, name.substring(prefix.length())) : find(ANDROID_OTHER, name);
    }

    /// The row of an Info.plist purpose string.
    static String[] purposeString(String key) {
        return find(PURPOSE_STRINGS, key);
    }

    /// The row of an entitlement.
    static String[] entitlement(String key) {
        return find(ENTITLEMENTS, key);
    }

    /// The row of a background mode.
    static String[] backgroundMode(String mode) {
        return find(BACKGROUND_MODES, mode);
    }

    private static String[] find(String[][] table, String name) {
        for (String[] row : table) {
            if (Pattern.matches(row[0], name)) {
                return row;
            }
        }
        return UNKNOWN;
    }
}
