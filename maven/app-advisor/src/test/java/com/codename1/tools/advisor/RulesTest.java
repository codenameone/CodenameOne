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

import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Every rule with a project that breaks it, one that keeps it and one it does not concern.
class RulesTest {
    private static final String PAY = "call com/codename1/payment/Purchase#getInAppPurchase";
    private static final String SUBSCRIBE = "call com/codename1/payment/Purchase#subscribe";
    private static final String GOOGLE = "call com/codename1/social/GoogleConnect#getInstance";
    private static final String AI = "call com/codename1/ai/LlmClient#chat";
    private static final String GALLERY = "call com/codename1/ui/Display#openGallery";
    private static final String LOCATION = "call com/codename1/location/LocationManager#getLocationManager";
    private static final String INTERPRETS = "hint ios.interpHost=true";
    private static final String BASIC = "file store-capabilities.txt|";

    /// `{rule, outcome, step...}`.
    private static final String[][] CASES = {
        {"BUILD-REFUSES", "BLOCKER", "call com/codename1/health/HealthStore#readSamples"},
        {"BUILD-REFUSES", "PASS"},
        {"PURPOSE-MISSING", "BLOCKER", "call com/codename1/capture/Capture#capturePhoto"},
        {"PURPOSE-MISSING", "BLOCKER", "call com/codename1/camera/Camera#open"},
        {"PURPOSE-MISSING", "PASS", "call com/codename1/capture/Capture#capturePhoto",
            "hint ios.NSCameraUsageDescription=Scan a receipt to add an expense"},
        {"PURPOSE-MISSING", "BLOCKER", "call com/codename1/capture/Capture#captureVideo",
            "hint ios.NSMicrophoneUsageDescription=Record the sound of your clip"},
        {"PURPOSE-MISSING", "BLOCKER", "call com/codename1/capture/Capture#capturePhoto",
            "hint ios.NSCameraUsageDescription=false"},
        {"PURPOSE-UNUSED", "NOT_CHECKED", "hint ios.NSMotionUsageDescription=Counts the steps of your walk"},
        {"PURPOSE-UNUSED", "NOTE", "hint ios.NSLocationWhenInUseUsageDescription=Shows shops near you"},
        {"PURPOSE-VAGUE", "WARNING", "hint ios.NSCameraUsageDescription=This app needs access to the camera"},
        {"PURPOSE-VAGUE", "PASS", "hint ios.NSCameraUsageDescription=Scan a receipt to add an expense"},
        {"PURPOSE-VAGUE", "NOT_APPLICABLE"},
        {"PURPOSE-UNUSED", "NOTE", "hint ios.NSCameraUsageDescription=Scan a receipt to add an expense"},
        {"PURPOSE-UNUSED", "PASS", "call com/codename1/capture/Capture#capturePhoto",
            "hint ios.NSCameraUsageDescription=Scan a receipt to add an expense"},
        {"PURPOSE-UNUSED", "PASS", "call com/codename1/health/sensors/SensorScan#start",
            "hint ios.NSBluetoothAlwaysUsageDescription=Connects to your heart rate strap"},
        {"PURPOSE-UNUSED", "PASS", "call com/codename1/security/SecureStorage#get",
            "hint ios.NSFaceIDUsageDescription=Unlocks your saved sign-in"},
        {"PURPOSE-UNUSED", "PASS", "call com/codename1/io/oidc/SecureStorageTokenStore#requireBiometrics",
            "hint ios.NSFaceIDUsageDescription=Unlocks your saved sign-in"},
        {"PURPOSE-UNUSED", "NOTE", "call com/codename1/io/oidc/SecureStorageTokenStore#load",
            "hint ios.NSFaceIDUsageDescription=Unlocks your saved sign-in"},
        {"PURPOSE-MISSING", "BLOCKER", "call com/codename1/io/oidc/SecureStorageTokenStore#requireBiometrics"},
        {"PURPOSE-MISSING", "PASS", "call com/codename1/io/oidc/SecureStorageTokenStore#requireBiometrics(null)"},
        {"PURPOSE-MISSING", "BLOCKER", "call com/codename1/io/oidc/SecureStorageTokenStore#requireBiometrics(either)"},
        {"BUILD-REFUSES", "BLOCKER", "set codename1.watchMain=com.acme.fixture.Main", "hint watchNative.health=false",
            "hint watchNative.health.workoutProcessing=true", "hint ios.NSHealthUpdateUsageDescription=Save your runs"},
        {"BUILD-REFUSES", "PASS", "set codename1.watchMain=com.acme.fixture.Main", "hint watchNative.health=true"},
        {"PURPOSE-MISSING", "BLOCKER", "set codename1.watchMain=com.acme.fixture.Main", "hint watchNative.health=true"},
        {"PURPOSE-MISSING", "PASS", "set codename1.watchMain=com.acme.fixture.Main", "hint watchNative.health=true",
            "hint ios.NSHealthShareUsageDescription=Show your heart rate in class"},
        {"PURPOSE-MISSING", "PASS", "call com/codename1/health/sensors/SensorScan#start",
            "hint ios.NSBluetoothAlwaysUsageDescription=Connects to your heart rate strap"},
        {"PURPOSE-UNUSED", "NOT_APPLICABLE"},
        {"HINT-INERT", "NOTE", "hint ios.NSLocationAlwaysUsageDescription=Records your walk"},
        {"PURPOSE-MISSING", "BLOCKER", "call com/codename1/io/wifi/WiFi#getInstance",
            "hint ios.locationUsageDescription=false"},
        {"PURPOSE-MISSING", "NOTE", "hint maps.provider=apple", "hint ios.locationUsageDescription=false"},
        {"PURPOSE-MISSING", "PASS", "hint maps.provider=apple", "hint ios.locationUsageDescription=Shows shops near you"},
        {"PURPOSE-MISSING", "PASS", "hint ios.locationUsageDescription=false"},
        {"PURPOSE-MISSING", "PASS", "call com/codename1/bluetooth/Bluetooth#getInstance",
            "hint ios.NSBluetoothAlwaysUsageDescription=Connects to your heart rate strap",
            "hint ios.NSBluetoothPeripheralUsageDescription=false"},
        {"PURPOSE-MISSING", "PASS", "call com/codename1/calendar/LocalCalendarSource#getTasks",
            "hint ios.NSCalendarsFullAccessUsageDescription=Adds your classes",
            "hint ios.NSRemindersFullAccessUsageDescription=Adds your chores"},
        {"PURPOSE-MISSING", "PASS", "call com/codename1/calendar/LocalCalendarSource#getTasks",
            "hint ios.NSRemindersFullAccessUsageDescription=Adds your chores"},
        {"PURPOSE-MISSING", "BLOCKER", "call com/codename1/calendar/LocalCalendarSource#getTasks",
            "hint ios.NSCalendarsFullAccessUsageDescription=Adds your classes"},
        {"PURPOSE-MISSING", "BLOCKER", "call com/codename1/calendar/LocalCalendarSource#getEvents"},
        {"ICON-MISSING", "BLOCKER", "set codename1.icon=branding/app.png"},
        {"CAPABILITY-UNDECLARED", "BLOCKER", "file store-capabilities.txt|push declare -- news", "hint ios.includePush=false"},
        {"PLACEHOLDER", "BLOCKER", "file common/src/main/android/res/values/strings.xml|<r><string name='k'>Com&#105;ng so&#x6f;n</string></r>"},
        {"LOCAL-BACKEND", "BLOCKER", "src void callback() { log(\"a\\\"\"); request(\"http://localhost:8080/x\"); }"},
        {"UGC-MODERATION", "WARNING", "src CN.sendMessage(to, \"Help\", m); socket.sendMessage(text);"},
        {"HINT-INERT", "PASS", "hint ios.locationUsageDescription=Shows shops near you"},
        {"LOCATION-ALWAYS", "WARNING", LOCATION, "hint ios.NSLocationAlwaysUsageDescription=Records your run",
            "hint ios.background_modes=location"},
        {"LOCATION-ALWAYS", "WARNING", LOCATION, "hint ios.locationUsageDescription=Records your run",
            "hint ios.background_modes=location"},
        {"LOCATION-ALWAYS", "PASS", LOCATION, "hint ios.locationUsageDescription=Shows shops near you"},
        {"LOCATION-ALWAYS", "NOT_APPLICABLE"},
        {"PREPROMPT-ALLOW", "WARNING", "src String s = \"Allow\";"},
        {"PREPROMPT-ALLOW", "PASS", "src String s = \"Continue\";"},
        {"PREPROMPT-ALLOW", "PASS", "file common/src/main/android/res/values/strings.xml|"
            + "<resources><string name=\"a\">Tap <b>Allow</b> when asked</string></resources>"},
        {"PREPROMPT-ALLOW", "WARNING", "file common/src/main/android/res/values/strings.xml|"
            + "<resources><string name=\"a\"><b>Allow</b></string></resources>"},
        {"PREPROMPT-ALLOW", "PASS", "file common/src/main/android/res/values/strings.xml|"
            + "<resources><string name=\"a\">Tap\n<annotation font=\"b\">Allow</annotation>\nwhen asked</string></resources>"},
        {"PREPROMPT-ALLOW", "WARNING", "file common/src/main/android/res/values/strings.xml|"
            + "<?note don't ?><resources><string name='a'>Allow</string><string name='b'>it's</string></resources>"},
        {"PHOTOS-MULTISELECT-UNUSED", "NOTE", GALLERY, "hint ios.enableGalleryMultiselect=true"},
        {"PHOTOS-MULTISELECT-UNUSED", "PASS", GALLERY},
        {"PHOTOS-MULTISELECT-UNUSED", "NOT_APPLICABLE"},
        {"PHOTOS-MULTISELECT-OFF", "BLOCKER", GALLERY, "src int t = Display.GALLERY_IMAGE_MULTI;"},
        {"PHOTOS-MULTISELECT-OFF", "PASS", GALLERY, "src int t = Display.GALLERY_IMAGE_MULTI;",
            "hint ios.enableGalleryMultiselect=true"},
        {"PHOTOS-MULTISELECT-OFF", "PASS", GALLERY, "src int t = Display.GALLERY_IMAGE_MULTI;",
            "call com/codename1/ui/Display#isGalleryTypeSupported"},
        {"PHOTOS-MULTISELECT-OFF", "NOT_APPLICABLE"},
        {"PHOTOS-FULL-ACCESS", "NOTE", GALLERY, "src int t = Display.GALLERY_IMAGE_MULTI;"},
        {"PHOTOS-FULL-ACCESS", "PASS", GALLERY},
        {"PHOTOS-FULL-ACCESS", "NOT_APPLICABLE"},
        {"PHOTOS-BROAD-ANDROID", "WARNING", GALLERY, "hint android.requestReadMediaPermissions=true"},
        {"PHOTOS-BROAD-ANDROID", "PASS", GALLERY},
        {"PHOTOS-BROAD-ANDROID", "NOT_APPLICABLE"},
        {"PHOTOS-STORAGE-BLOCKED", "WARNING", GALLERY, "hint android.blockExternalStoragePermission=true"},
        {"PHOTOS-STORAGE-BLOCKED", "PASS", GALLERY},
        {"PHOTOS-STORAGE-BLOCKED", "NOT_APPLICABLE"},
        {"PLAY-SENSITIVE-PERMISSION", "WARNING", "call com/codename1/contacts/ContactsManager#getContacts"},
        {"PLAY-SENSITIVE-PERMISSION", "PASS"},
        {"ANDROID-LIBRARY-PERMISSIONS", "NOTE", "file m.xml|<manifest xmlns:android=\"http://schemas.android.com/apk/res/"
            + "android\"><uses-permission android:name=\"android.permission.READ_SMS\"/></manifest>",
            "arg --manifest @/m.xml"},
        {"ANDROID-LIBRARY-PERMISSIONS", "PASS", "file m.xml|<manifest xmlns:android=\"http://schemas.android.com/apk/res/"
            + "android\"><uses-permission android:name=\"android.permission.INTERNET\"/></manifest>",
            "arg --manifest @/m.xml"},
        {"ANDROID-LIBRARY-PERMISSIONS", "PASS", "file m.xml|<manifest xmlns:android=\"http://schemas.android.com/apk/res/"
            + "android\"><uses-permission android:name=\"com.acme.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION\"/></manifest>",
            "arg --manifest @/m.xml"},
        {"ANDROID-LIBRARY-PERMISSIONS", "NOT_CHECKED"},
        {"APPLE-RESTRICTED", "NOTE", "hint ios.background_modes=location"},
        {"APPLE-RESTRICTED", "PASS"},
        {"UNUSED-ENTITLEMENT", "WARNING", "hint ios.background_modes=remote-notification"},
        {"UNUSED-ENTITLEMENT", "PASS", "hint ios.background_modes=remote-notification",
            "call com/codename1/ui/Display#registerPush"},
        {"UNUSED-ENTITLEMENT", "NOT_APPLICABLE"},
        {"IAP-NO-RESTORE", "BLOCKER", PAY, SUBSCRIBE},
        {"IAP-NO-RESTORE", "BLOCKER", "call com/codename1/payment/CommerceManager#subscribe"},
        {"IAP-NO-RESTORE", "WARNING", PAY},
        {"IAP-NO-RESTORE", "WARNING", "call com/codename1/ui/Display#getInAppPurchase"},
        {"IAP-NO-RESTORE", "PASS", PAY, "call com/codename1/payment/Purchase#restore"},
        {"IAP-NO-RESTORE", "WARNING", PAY, "call com/acme/fixture/Main#restore"},
        {"IAP-NO-RESTORE", "PASS", PAY, "call com/acme/store/Shop#restorePurchases"},
        {"IAP-NO-RESTORE", "NOT_APPLICABLE"},
        {"SUB-NO-MANAGE", "WARNING", PAY, SUBSCRIBE},
        {"SUB-NO-MANAGE", "PASS", PAY, SUBSCRIBE, "call com/codename1/payment/Purchase#manageSubscriptions"},
        {"SUB-NO-MANAGE", "NOT_APPLICABLE", PAY},
        {"SUB-NO-MANAGE", "NOT_APPLICABLE", PAY, "call com/codename1/payment/Receipt#getSku",
            "call com/acme/bus/Topic#subscribe"},
        {"SUB-NO-MANAGE", "PASS", PAY, SUBSCRIBE, "call com/codename1/payment/center/CustomerCenter#show"},
        {"SUB-NO-DISCLOSURE", "WARNING", PAY, SUBSCRIBE},
        {"SUB-NO-DISCLOSURE", "PASS", PAY, SUBSCRIBE, "src String s = \"Renews automatically\";",
            "src String t = \"It auto-renews every month\";"},
        {"SUB-NO-DISCLOSURE", "NOT_APPLICABLE"},
        {"EXTERNAL-PAYMENT", "WARNING", PAY, "src String s = \"https://buy.stripe.com/x\";"},
        {"EXTERNAL-PAYMENT", "NOTE", "src String s = \"https://ko-fi.com/x\";"},
        {"EXTERNAL-PAYMENT", "PASS"},
        {"LOOTBOX-ODDS", "WARNING", "src String s = \"Open the mystery box\";"},
        {"LOOTBOX-ODDS", "PASS"},
        {"SIWA-MISSING", "BLOCKER", GOOGLE},
        {"SIWA-MISSING", "PASS", GOOGLE, "call com/codename1/social/AppleSignIn#signIn"},
        {"SIWA-MISSING", "NOT_APPLICABLE", "src String s = \"Sign in\";"},
        {"NO-ACCOUNT-DELETION", "BLOCKER", "src String s = \"Sign in\";"},
        {"NO-ACCOUNT-DELETION", "PASS", "src String s = \"Sign in\";", "src String d = \"Delete my account\";"},
        {"NO-ACCOUNT-DELETION", "NOT_APPLICABLE"},
        {"AI-NO-CONSENT", "BLOCKER", AI},
        {"AI-NO-CONSENT", "PASS", AI, "src String s = \"I agree that OpenAI receives my questions\";"},
        {"AI-NO-CONSENT", "NOT_APPLICABLE", "call com/codename1/ai/SystemLlmClient#open"},
        {"AI-NO-CONSENT", "NOT_APPLICABLE", "call com/codename1/ai/LlmClient#system", AI},
        {"AI-NO-CONSENT", "BLOCKER", "call com/codename1/ai/LlmClient#openai", "src @OptIn(X.class) void f(Object model) { }"},
        {"AI-NO-REPORT", "WARNING", "call com/codename1/ai/SystemLlmClient#open"},
        {"AI-NO-REPORT", "PASS", AI, "src String s = \"Report this answer\";"},
        {"AI-NO-REPORT", "NOT_APPLICABLE"},
        {"UGC-MODERATION", "WARNING", "src void createPost() { }"},
        {"UGC-MODERATION", "PASS", "src void createPost() { }", "src String r = \"Report post\";",
            "src String b = \"Block user\";"},
        {"UGC-MODERATION", "NOT_APPLICABLE"},
        {"MEDICAL-CLAIM", "WARNING", "src String s = \"Clinically proven results\";"},
        {"MEDICAL-CLAIM", "PASS"},
        {"RATING-INCENTIVE", "WARNING", "src String s = \"Rate us 5 stars\";"},
        {"RATING-INCENTIVE", "PASS"},
        {"ATT-MISSING", "WARNING", "call com/codename1/ads/BannerAd#load"},
        {"ATT-MISSING", "BLOCKER", "call com/appsflyer/AppsFlyerLib#start"},
        {"ATT-MISSING", "WARNING", "call com/codename1/ads/BannerAd#load", "hint ios.NSUserTrackingUsageDescription="},
        {"ATT-MISSING", "PASS", "call com/codename1/ads/BannerAd#load",
            "hint ios.NSUserTrackingUsageDescription=Show ads for things you like"},
        {"ATT-MISSING", "NOT_APPLICABLE"},
        {"NO-PRIVACY-LINK", "PASS"},
        {"PLACEHOLDER", "BLOCKER", "src String s = \"Lorem ipsum dolor\";"},
        {"PLACEHOLDER", "PASS", "src String s = \"todo\";"},
        {"PLACEHOLDER", "PASS", "src String s = \"Todo list\";"},
        {"PLACEHOLDER", "PASS", "src json.put(\"placeholder\", x);"},
        {"PLACEHOLDER", "BLOCKER", "src Label l = new Label(\"placeholder\");"},
        {"PLACEHOLDER", "BLOCKER", "file common/src/main/l10n/Messages.properties|banner=Coming soon"},
        {"PLACEHOLDER", "PASS", "file common/src/main/l10n/Messages.properties|! banner=Coming soon"},
        {"LOCAL-BACKEND", "BLOCKER", "src String s = \"http://localhost:8080/api\";"},
        {"LOCAL-BACKEND", "NOTE", "src String redirectUri =\n    \"http://localhost:8080/\";"},
        {"LOCAL-BACKEND", "NOTE", "src new Oauth2(AUTH, CLIENT, \"http://localhost:8080/\", \"email\");"},
        {"LOCAL-BACKEND", "NOTE", "src static final String RETURN_URL = \"http://localhost/\";"},
        {"LOCAL-BACKEND", "NOTE", "src if (url.startsWith(\"http://localhost:8080/\")) { finishLogin(url); }"},
        {"LOCAL-BACKEND", "NOTE", "src String getRedirectUri() { return \"http://localhost:8080/\"; }"},
        {"LOCAL-BACKEND", "NOTE", "src mapOf(\"redirect_uri\" to \"http://localhost:8080/\")"},
        {"LOCAL-BACKEND", "BLOCKER", "src Rest.get(\"http://localhost:8080/api\").fetchAsString(callback);"},
        {"LOCAL-BACKEND", "BLOCKER", "src signIn(callback);\n    \"http://localhost:8080/api\""},
        {"LOCAL-BACKEND", "BLOCKER", "src char q = '\"'; String s = \"http://localhost:8080/api\";"},
        {"LOCAL-BACKEND", "PASS", "src /*\n  String url = \"http://localhost:8080/\";\n*/"},
        {"LOCAL-BACKEND", "PASS", "src foo(); /* http://localhost:8080/ */"},
        {"LOCAL-BACKEND", "PASS", "src String url = PROD; /*\"http://localhost:8080/\"*/"},
        {"LOCAL-BACKEND", "PASS", "file common/src/main/python/a.py|def f():\n    \"\"\"Runs on http://localhost:8000\"\"\"\n    return 1\n"},
        {"LOCAL-BACKEND", "BLOCKER", "file common/src/main/python/a.py|get(\n    \"\"\"http://localhost:8000\"\"\")\n"},
        {"LOCAL-BACKEND", "NOTE", "src String redirectUri = debug\n    ? \"http://localhost:8080/\"\n    : \"https://x.com/r\";"},
        {"LOCAL-BACKEND", "NOTE", "src String redirectUri = scheme\n    + \"http://localhost/\";"},
        {"LOCAL-BACKEND", "NOTE", "src List<String> redirectUris = Arrays.asList(\n    \"https://x.com/r\",\n    \"http://localhost/\");"},
        {"LOCAL-BACKEND", "NOTE", "src String[] redirectUris = new String[] {\n    \"http://localhost/\"};"},
        {"LOCAL-BACKEND", "NOTE", "src new Oauth2(\"https://accounts.x.com/auth\",\n    CLIENT_ID,\n    \"http://localhost/\");"},
        {"LOCAL-BACKEND", "NOTE", "src boolean b = \"http://localhost/\".equals(url);"},
        {"LOCAL-BACKEND", "BLOCKER", "src String s = \"ws://localhost:8080/chat\";"},
        {"LOCAL-BACKEND", "BLOCKER", "src String s = \"http://[::1]:8080\";"},
        {"LOCAL-BACKEND", "BLOCKER", "src void callback() {\n    get(\n    \"http://localhost:8080/api\");"},
        {"LOCAL-BACKEND", "BLOCKER", "file common/src/main/kotlin/A.kt|val url = \"${System.getenv(\"API\") ?: \"http://localhost:8080\"}/v1\"\n"},
        {"LOCAL-BACKEND", "PASS", "file common/src/main/kotlin/A.kt|val t = \"${t ?: \"*/*\"}\"\n/* \"http://localhost:8080\" */\n"},
        {"LOCAL-BACKEND", "BLOCKER", "file common/src/main/unity/Assets/A.cs|var a = $\"{(b ? \"*/*\" : \"x\")}{{\";\nvar u = \"http://localhost:8081\"; /* x */\n"},
        {"LOCAL-BACKEND", "BLOCKER", "file common/src/main/resources/a.properties|server=http\\://localhost\\:8080/api\n"},
        {"LOCAL-BACKEND", "NOTE", "file common/src/main/resources/a.properties|oauth.redirect: http://localhost:8080/\n"},
        {"LOCAL-BACKEND", "PASS", "file common/src/main/resources/a.properties|# http://localhost:8080/\n"},
        {"PLACEHOLDER", "BLOCKER", "file common/src/main/resources/a.properties|title: Coming soon\n"},
        {"LOCAL-BACKEND", "NOTE", "src new Oauth2(AUTH_URL,\n    CLIENT_ID, \"http://localhost/\", SCOPE,\n    TOKEN_URL, SECRET);"},
        {"LOCAL-BACKEND", "NOTE", "src String redirect =\n    SCHEME + \"http://localhost/\";"},
        {"LOCAL-BACKEND", "NOTE", "file common/src/main/kotlin/A.kt|val login = OAuthConfig(\n    clientId = ID, uri = \"http://localhost/\",\n    scope = \"email\")\n"},
        {"LOCAL-BACKEND", "NOTE", "file common/src/main/kotlin/A.kt|if (url == \"http://localhost/\") done()\n"},
        {"LOCAL-BACKEND", "NOTE", "file common/src/main/python/a.py|OAuth2(\n    client_id=ID,\n    url=\"http://localhost/\",\n)\n"},
        {"LOCAL-BACKEND", "BLOCKER", "file common/src/main/kotlin/A.kt|val r = callback(1)\nval url = \"http://localhost:8080/api\"\n"},
        {"LOCAL-BACKEND", "BLOCKER", "file common/src/main/kotlin/A.kt|val r = callback(1)\nval api = base +\n    \"http://localhost:8080/api\"\n"},
        {"PLACEHOLDER", "PASS", "src new Form(\"TODO list\");"},
        {"PLACEHOLDER", "BLOCKER", "src new Label(\"TODO write this\");"},
        {"APPLE-RESTRICTED", "NOTE", "hint ios.background_modes=fetch,music"},
        {"HINT-VALUE", "WARNING", "hint ios.background_modes=audio fetch"},
        {"HINT-VALUE", "PASS", "hint ios.background_modes=audio, fetch"},
        {"LOCAL-BACKEND", "NOTE", "src public String getRedirectUri() {\n    return \"http://localhost:8080/\";\n}"},
        {"LOCAL-BACKEND", "NOTE", "src new Oauth2(\"https://a.com/auth\",\n    \"client\",\n    // where the page returns\n    \"http://localhost/\");"},
        {"LOCAL-BACKEND", "NOTE", "src boolean b = \"http://localhost/\"\n    .equals(url);"},
        {"LOCAL-BACKEND", "NOTE", "src String host = \"localhost:8080\";"},
        {"LOCAL-BACKEND", "NOTE", "file common/src/main/kotlin/A.kt|val redirectUri: String\n    get() = \"http://localhost/\"\n"},
        {"LOCAL-BACKEND", "NOTE", "file common/src/main/kotlin/A.kt|val redirectUri = if (dev) {\n    \"http://localhost/\"\n}\n"},
        {"LOCAL-BACKEND", "NOTE", "file common/src/main/kotlin/A.kt|OAuthConfig().apply {\n    uri = \"http://localhost/\"\n}\n"},
        {"LOCAL-BACKEND", "NOTE", "file common/src/main/python/a.py|def redirect_uri():\n    return \"http://localhost/\"\n"},
        {"LOCAL-BACKEND", "BLOCKER", "src startOAuth(new Callback() {\n  public void done() {\n    get(\"http://localhost:8080/api\");\n  }});"},
        {"LOCAL-BACKEND", "WARNING", "src String s = \"http://192.168.1.20:8080/api\";"},
        {"LOCAL-BACKEND", "PASS", "src String s = \"http://172.40.1.20:8080/api\";"},
        {"PLACEHOLDER", "WARNING", "src new Label(\"TODO\");"},
        {"HINT-VALUE", "WARNING", "hint ios.background_modes=audio;fetch"},
        {"HINT-VALUE", "PASS", "hint ios.background_modes=audio,bluetooth-central , fetch,"},
        {"PLACEHOLDER", "PASS", "src String[] c = {\"TODO\", \"DOING\", \"DONE\"};"},
        {"PLACEHOLDER", "PASS", "src boolean b = status.equals(\"TODO\");"},
        {"PLACEHOLDER", "PASS", "src return \"todo:\" + id;"},
        {"PLACEHOLDER", "BLOCKER", "src new Label(\"todo: write this\");"},
        {"INSECURE-TOKEN", "PASS", "src void t() { Preferences.set(\"sessionCount\", 1); }"},
        {"INSECURE-TOKEN", "PASS", "src void t() { Preferences.set(\"passwordHintShown\", true); }"},
        {"INSECURE-TOKEN", "PASS", "src void t() { Preferences.set(\"sessionStart\", now); }"},
        {"INSECURE-TOKEN", "WARNING", "src void t() { Preferences.set(\"tokenValue\", t); }"},
        {"IPV4-LITERAL", "WARNING", "src String s = d ? \"http://10.0.2.2/\" : \"http://52.1.2.3/\";"},
        {"IPV4-LITERAL", "PASS", "src String s = \"http://10.1.2.3/\";"},
        {"CAPABILITY-UNDECLARED", "PASS", "file store-capabilities.txt|location declare -- maps", "hint ios.locationUsageDescription=Shows shops near you"},
        {"CAPABILITY-UNDECLARED", "PASS", "file store-capabilities.txt|nfc declare -- tags", "hint ios.NFCReaderUsageDescription=Reads the tag of a tool"},
        {"CAPABILITY-UNDECLARED", "BLOCKER", "file store-capabilities.txt|nfc declare -- tags"},
        {"CAPABILITY-PROMPT-UNUSED", "WARNING", "file store-capabilities.txt|nfc simulate -- tags", "hint ios.NFCReaderUsageDescription=Reads the tag of a tool"},
        {"PURPOSE-MISSING", "NOTE", "hint maps.provider=apple", "hint ios.NSLocationWhenInUseUsageDescription=false"},
        {"SECRET-IN-CLIENT", "NOTE", "src String s = \"AIzabbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb\";", "call com/codename1/maps/providers/GoogleMapsProvider#create"},
        {"SECRET-IN-CLIENT", "BLOCKER", "src String s = \"AIzabbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb\";", "call com/codename1/ai/LlmClient#gemini"},
        {"WEB-WRAPPER", "NOT_APPLICABLE", "runtime com/codename1/ui/BrowserComponent#setURL"},
        {"WEB-WRAPPER", "WARNING", "runtime com/codename1/ui/BrowserComponent#setURL", "call com/codename1/androidcompat/android/Web#show"},
        {"PURPOSE-MISSING", "PASS", "runtime com/codename1/capture/Capture#capturePhoto"},
        {"HINT-INERT", "PASS", "hint ios.NSLocationAlwaysUsageDescription=false"},
        {"POLICY-OMITS", "PASS", "file p.md|We keep nothing.", "arg --policy @/p.md", "hint ios.NSCameraUsageDescription=false"},
        {"PLACEHOLDER", "WARNING", "src new Button(\"Coming soon to a cinema near you\");"},
        {"PLACEHOLDER", "BLOCKER", "src new Button(\"Coming soon...\");"},
        {"INSECURE-TOKEN", "WARNING", "src void t() { Preferences.set(\"authToken\", trueToken); }"},
        {"INSECURE-TOKEN", "PASS", "src void t() { Preferences.set(\"lastSessionDate\", d); }"},
        {"LOCATION-ALWAYS", "PASS", LOCATION, "hint ios.locationUsageDescription=Shows shops near you",
            "hint ios.NSLocationAlwaysUsageDescription=Records your run"},
        {"PURPOSE-MISSING", "BLOCKER", "call com/codename1/androidcompat/androidx/activity/result/contract/ActivityResultContracts$GetContent#<init>", "src pick.launch(\"image/*\");"},
        {"PURPOSE-MISSING", "PASS", "call com/codename1/androidcompat/androidx/activity/result/contract/ActivityResultContracts$GetContent#<init>", "src pick.launch(\"application/pdf\");"},
        {"PURPOSE-UNUSED", "PASS", "call com/codename1/androidcompat/androidx/activity/result/contract/ActivityResultContracts$GetContent#<init>", "src pick.launch(\"image/*\");", "hint ios.NSPhotoLibraryUsageDescription=Pick a cover for the trip"},
        {"WEB-WRAPPER", "WARNING", "runtime com/codename1/ui/BrowserComponent#setURL", "class Web2 com/codename1/androidcompat/android/Web com/codename1/androidcompat/android/Web#show"},
        {"WEB-WRAPPER", "PASS", "call com/codename1/ui/BrowserComponent#setURL", "class Base com/codename1/ui/Form", "class A com/acme/fixture/Base", "class B com/acme/fixture/Base"},
        {"WEB-WRAPPER", "PASS", "call com/codename1/ui/BrowserComponent#setURL", "class A com/codename1/androidcompat/android/app/Activity", "class B com/codename1/androidcompat/android/app/Activity", "class C com/codename1/androidcompat/android/app/Activity"},
        {"ORIENTATION-LOCK", "NOTE", "call com/acme/fixture/Main#setRequestedOrientation"},
        {"PURPOSE-UNUSED", "NOT_APPLICABLE", "hint ios.NSMotionUsageDescription=FALSE "},
        {"PURPOSE-MISSING", "BLOCKER", "call com/codename1/media/MediaRecorderBuilder#build"},
        {"PURPOSE-MISSING", "BLOCKER", "call com/codename1/components/AudioRecorderComponent#<init>"},
        {"PURPOSE-MISSING", "BLOCKER", "call com/codename1/location/LocationButton#<init>"},
        {"PURPOSE-MISSING", "BLOCKER", "call com/codename1/ai/vision/VisionCameraView#<init>"},
        {"PURPOSE-MISSING", "NOTE", "call com/codename1/androidcompat/androidx/activity/result/contract/ActivityResultContracts$GetContent#<init>", "src pick.launch(\"application/pdf\");", "src send(\"image/png\");"},
        {"PHOTOS-STORAGE-BLOCKED", "WARNING", "call com/codename1/androidcompat/androidx/activity/result/contract/ActivityResultContracts$GetContent#<init>", "src pick.launch(\"image/*\");", "hint android.blockExternalStoragePermission=true"},
        {"PURPOSE-MISSING", "PASS", "call com/codename1/androidcompat/androidx/activity/ComponentActivity#registerForActivityResult"},
        {"WEB-WRAPPER", "WARNING", "call com/codename1/components/WebBrowser#setURL"},
        {"WEB-WRAPPER", "PASS", "call com/codename1/ui/BrowserComponent#setURL", "class State com/codename1/ui/util/UIBuilder"},
        {"ORIENTATION-LOCK", "NOTE", "file common/src/main/android/AndroidManifest.xml|<manifest><activity android:screenOrientation=\"portrait\"/></manifest>"},
        {"ORIENTATION-LOCK", "PASS", "file common/src/main/android/AndroidManifest.xml|<manifest><activity android:screenOrientation=\"fullSensor\"/></manifest>"},
        {"PURPOSE-MISSING", "BLOCKER", "call com/codename1/messaging/support/SupportLauncher#create", "call com/codename1/messaging/support/SupportConfig#server"},
        {"PURPOSE-MISSING", "PASS", "call com/codename1/messaging/support/SupportChat#show"},
        {"PURPOSE-MISSING", "BLOCKER", "call com/codename1/messaging/support/SupportInbox#show"},
        {"PURPOSE-MISSING", "BLOCKER", "call com/codename1/maps/MapComponent#<init>"},
        {"LOCAL-BACKEND", "BLOCKER", "file shared/A.java|post(\"http://localhost:8080/api\");", "arg --sources @/shared"},
        {"POLICY-OMITS", "WARNING", "file p.md|We keep your notes.", "arg --policy @/p.md", "hint android.xpermissions=<uses-permission android:name=\"android.permission.READ_SMS\"/>"},
        {"POLICY-OMITS", "PASS", "file p.md|We read an SMS code.", "arg --policy @/p.md", "hint android.xpermissions=<uses-permission android:name=\"android.permission.READ_SMS\"/>"},
        {"POLICY-OMITS", "WARNING", "file p.md|We keep your notes.", "arg --policy @/p.md", "hint android.xpermissions=<uses-permission android:name=\"android.permission.ACCESS_FINE_LOCATION\"/>"},
        {"POLICY-OMITS", "PASS", "file p.md|We keep your notes.", "arg --policy @/p.md"},
        {"REVIEW-VIDEO", "NOT_APPLICABLE", "call com/codename1/io/oidc/OidcClient#authorize"},
        {"POLICY-OMITS", "WARNING", "file p.md|We keep your notes.", "arg --policy @/p.md", "hint android.xpermissions=<uses-permission android:name=\"android.permission.RECORD_AUDIO\"/>"},
        {"POLICY-OMITS", "WARNING", "file p.md|We keep your notes.", "arg --policy @/p.md", "hint android.xpermissions=<uses-permission android:name=\"android.permission.READ_MEDIA_IMAGES\"/>"},
        {"POLICY-OMITS", "WARNING", "file p.md|We keep your notes.", "arg --policy @/p.md", "hint android.xpermissions=<uses-permission android:name=\"android.permission.ACTIVITY_RECOGNITION\"/>"},
        {"POLICY-OMITS", "WARNING", "file p.md|We keep your notes.", "arg --policy @/p.md", "hint android.xpermissions=<uses-permission android:name=\"android.permission.BODY_SENSORS\"/>"},
        {"POLICY-OMITS", "WARNING", "file p.md|We keep your notes.", "arg --policy @/p.md", "hint android.xpermissions=<uses-permission android:name=\"android.permission.RECEIVE_WAP_PUSH\"/>"},
        {"POLICY-OMITS", "WARNING", "file p.md|We keep your notes.", "arg --policy @/p.md", "hint android.xpermissions=<uses-permission android:name=\"android.permission.READ_PHONE_STATE\"/>"},
        {"POLICY-OMITS", "WARNING", "file p.md|We keep your notes.", "arg --policy @/p.md", "hint android.xpermissions=<uses-permission android:name=\"android.permission.NEARBY_WIFI_DEVICES\"/>"},
        {"POLICY-OMITS", "WARNING", "file p.md|We use your location.", "arg --policy @/p.md", "hint android.xpermissions=<uses-permission android:name=\"android.permission.ACCESS_BACKGROUND_LOCATION\"/>"},
        {"POLICY-OMITS", "PASS", "file p.md|We use your location in the background.", "arg --policy @/p.md", "hint android.xpermissions=<uses-permission android:name=\"android.permission.ACCESS_BACKGROUND_LOCATION\"/>"},
        {"UGC-MODERATION", "NOT_APPLICABLE", "src Display.getInstance().sendMessage(to, \"Help\", m);", "call com/codename1/ui/Display#sendMessage"},
        {"UGC-MODERATION", "WARNING", "src server.sendMessage(text);"},
        {"UGC-MODERATION", "NOTE", "src ChatView v;", "call com/codename1/ai/LlmClient#openai"},
        {"UGC-MODERATION", "WARNING", "src ChatView v;"},
        {"POLICY-OMITS", "WARNING", "file p.md|We take reasonable steps to protect your data.", "arg --policy @/p.md", "hint ios.NSMotionUsageDescription=Counts your steps"},
        {"POLICY-OMITS", "PASS", "file p.md|This app collects location data to enable walk recording even when the app is closed or not in use.", "arg --policy @/p.md", "hint android.xpermissions=<uses-permission android:name=\"android.permission.ACCESS_BACKGROUND_LOCATION\"/>"},
        {"POLICY-OMITS", "PASS", "file p.md|In the background we record your location.", "arg --policy @/p.md", "hint android.xpermissions=<uses-permission android:name=\"android.permission.ACCESS_BACKGROUND_LOCATION\"/>"},
        {"POLICY-OMITS", "PASS", "file p.md|We read your calendar.", "arg --policy @/p.md", "call com/codename1/calendar/CalendarManager#getInstance", "hint ios.NSCalendarsFullAccessUsageDescription=Adds your classes"},
        {"POLICY-OMITS", "WARNING", "file p.md|We keep notes.", "arg --policy @/p.md", "hint android.xpermissions=<uses-permission android:name=\"android.permission.health.READ_STEPS\"/>"},
        {"POLICY-OMITS", "WARNING", "file p.md|We keep notes.", "arg --policy @/p.md", "hint ios.NSBluetoothPeripheralUsageDescription=Finds your scale"},
        {"UGC-MODERATION", "NOTE", "src Display.getInstance().sendMessage(to, \"Help\", m);\nsocket.sendMessage(text);", "call com/codename1/ui/Display#sendMessage"},
        {"UGC-MODERATION", "NOT_APPLICABLE", "src ChatView v;", "call com/codename1/ai/LlmChatBinding#bind"},
        {"UGC-MODERATION", "NOT_APPLICABLE", "src Display.getInstance()\n    .sendMessage(to, \"Help\", m);"},
        {"UGC-MODERATION", "NOTE", "src b.addActionListener(e -> sendMessage());\nprivate void sendMessage() { Display.getInstance().sendMessage(to, \"Help\", m); }", "call com/codename1/ui/Display#sendMessage"},
        {"UGC-MODERATION", "NOTE", "src d.sendMessage(to, \"Help\", m);", "call com/codename1/ui/Display#sendMessage"},
        {"UGC-MODERATION", "WARNING", "src Display.getInstance().sendMessage(to, \"Help\", m);", "file common/src/main/java/com/acme/fixture/Chat.java|class Chat { void x() { socket.sendMessage(text); } }", "call com/codename1/ui/Display#sendMessage"},
        {"UGC-MODERATION", "NOTE", "src ChatView v;", "class com/acme/Ai java/lang/Object com/codename1/ai/LlmClient#openai"},
        {"POLICY-OMITS", "PASS", "file p.md|We read your reminders and tasks.", "arg --policy @/p.md", "call com/codename1/calendar/CalendarSource#getTask", "hint ios.NSRemindersFullAccessUsageDescription=Shows your tasks"},
        {"UGC-MODERATION", "NOTE", "src Display.getInstance().sendMessage(to, \"Help\", m);\nChatForm.getInstance().sendMessage(\"hi\");", "call com/codename1/ui/Display#sendMessage"},
        {"UGC-MODERATION", "NOTE", "src private void sendMessage(String s) { }", "call com/codename1/ai/LlmClient#openai"},
        {"UGC-MODERATION", "NOTE", "src static void sendMessage() { Display.getInstance().sendMessage(to, \"Help\", m); }", "file common/src/main/java/com/acme/fixture/Other.java|class Other { void x() { Main.sendMessage(); } }", "call com/codename1/ui/Display#sendMessage"},
        {"UGC-MODERATION", "WARNING", "src static void sendMessage() { Display.getInstance().sendMessage(to, \"Help\", m); }", "file common/src/main/java/com/acme/fixture/Chat.java|class Chat { AsyncResource<String> sendMessage(String t) { return post(t); } }", "call com/codename1/ui/Display#sendMessage"},
        {"UGC-MODERATION", "WARNING", "src static void sendMessage() { Display.getInstance().sendMessage(to, \"Help\", m); }", "file common/src/main/java/com/acme/fixture/Chat.java|class Chat { void x() { socket.sendMessage(text); } }", "call com/codename1/ui/Display#sendMessage"},
        {"UGC-MODERATION", "WARNING", "src Message.sendMessage(chatId, text);"},
        {"UGC-MODERATION", "NOTE", "src static void sendMessage() { Display.getInstance().sendMessage(to, \"Help\", m); }", "file common/src/main/java/com/acme/fixture/Chat.java|class Chat { Main main; void x() { main.sendMessage(text); } }", "call com/codename1/ui/Display#sendMessage"},
        {"UGC-MODERATION", "NOTE", "src static void sendMessage() { Display.getInstance().sendMessage(to, \"Help\", m); }", "file common/src/main/java/com/acme/fixture/Chat.java|class Chat { void x() { new Main().sendMessage(text); } }", "call com/codename1/ui/Display#sendMessage"},
        {"LOCAL-BACKEND", "BLOCKER", "src post(\"http://localhost:8080\", callback);"},
        {"LOCAL-BACKEND", "NOTE", "src String redirect = \"http://localhost:8080/\";"},
        {"LOCAL-BACKEND", "NOTE", "src val redirectUri: String = \"http://localhost:8080/cb1\""},
        {"LOCAL-BACKEND", "NOTE", "src c.setRedirectUri(new URI(\"http://localhost:8080/\"));"},
        {"LOCAL-BACKEND", "NOTE", "src c.setRedirectUri(debug ? \"http://localhost:8080/\" : PROD);"},
        {"LOCAL-BACKEND", "BLOCKER", "src redirect(\"http://localhost:8080/\"); get(\"http://localhost:8080/api\");"},
        {"LOCAL-BACKEND", "NOTE", "src api.get(callback -> \"http://localhost:8080/api\");"},
        {"LOCAL-BACKEND", "NOTE", "src void callback() { request.setUrl(\"http://localhost:8080/api\"); }"},
        {"LOCAL-BACKEND", "BLOCKER", "src if (followRedirects) url = \"http://localhost:8080/api\";"},
        {"LOCAL-BACKEND", "BLOCKER", "src r.setFollowRedirects(true).setUrl(\"http://localhost:8080/api\");"},
        {"LOCAL-BACKEND", "NOTE", "src onCallback { load(\"http://localhost:8080/api\") }"},
        {"LOCAL-BACKEND", "NOTE", "src onCallback: () => http.get(\"http://localhost:8080/api\")"},
        {"LOCAL-BACKEND", "NOTE", "src request(callback, \"http://localhost:8080/api\");"},
        {"LOCAL-BACKEND", "BLOCKER", "src String LOGIN = \"http://localhost:8080/oauth/authorize?redirect_uri=myapp://cb\";"},
        {"LOCAL-BACKEND", "BLOCKER", "src String s = \"http://localhost:8080/api\"; // see \"x\""},
        {"LOCAL-BACKEND", "NOTE", "src String redirectUri = isIos() ? \"com.app:/x\" : \"http://localhost:8080/\";"},
        {"LOCAL-BACKEND", "NOTE", "src redirectUris = new String[] {\"http://localhost:1/\", \"http://localhost:2/\"};"},
        {"LOCAL-BACKEND", "NOTE", "src m.put(OAuth.REDIRECT_URI, \"http://localhost:8080/\");"},
        {"LOCAL-BACKEND", "NOTE", "src authorize(REDIRECT, \"http://localhost:8080/\");"},
        {"LOCAL-BACKEND", "NOTE", "src val redirectUri = if (debug) \"http://localhost:8080/\" else PROD"},
        {"LOCAL-BACKEND", "PASS", "src run(); // see http://localhost:8080 for the docs"},
        {"LOCAL-BACKEND", "PASS", "src String s = \"http://localhost.acme.org/\";"},
        {"LOCAL-BACKEND", "NOTE", "file common/src/main/android/res/values/strings.xml|<resources><string name=\"redirect_uri\" translatable=\"false\">http://localhost:8080/</string></resources>"},
        {"LOCAL-BACKEND", "BLOCKER", "file common/src/main/android/res/values/strings.xml|<resources><string name=\"api\" translatable=\"false\">http://localhost:8080/</string></resources>"},
        {"OTHER-PLATFORM", "WARNING", "file common/src/main/android/res/values/strings.xml|<resources><string name=\"a\">Get this app\n   from Google Play now\n   and enjoy</string></resources>"},
        {"PREPROMPT-ALLOW", "WARNING", "file common/src/main/android/res/values/strings.xml|<resources><string name=\"a\">Tap<br/>Allow</string></resources>"},
        {"PLACEHOLDER", "BLOCKER", "file common/src/main/android/res/values/strings.xml|<resources><string name=\"a\">First.<br/>Coming soon</string></resources>"},
        {"CLEARTEXT", "NOTE", "file common/src/main/android/res/values/strings.xml|<resources><string name=\"a\">Read <a href=\"http://acme.org/terms\">the terms</a></string></resources>"},
        {"LOCAL-BACKEND", "NOTE", "src c.setRedirectUri(\"http://localhost:8080/\");"},
        {"LOCAL-BACKEND", "NOTE", "src p.put(\"redirect_uri\", \"http://localhost:8080/\");"},
        {"LOCAL-BACKEND", "BLOCKER", "src String redirectNote = \"x\"; String api = \"http://localhost:8080/api\";"},
        {"LOCAL-BACKEND", "NOTE", "src String s = \"http://127.0.0.1:8080/callback\";"},
        {"LOCAL-BACKEND", "PASS", "src String s = \"https://api.acme.com\";"},
        {"STAGING-BACKEND", "WARNING", "src String s = \"https://staging.acme.com\";"},
        {"STAGING-BACKEND", "WARNING", "src String s = \"https://api-dev.acme.com/x\";"},
        {"STAGING-BACKEND", "WARNING", "src String s = \"https://ab12.ngrok.io\";"},
        {"STAGING-BACKEND", "WARNING", "src String s = \"https://acme.com/test/api\";"},
        {"STAGING-BACKEND", "PASS", "src String s = \"https://api.acme.com\";"},
        {"STAGING-BACKEND", "PASS", "src String s = \"https://acme.dev/latest\" + \"https://dev.to/acme\";"},
        {"NO-VERSION", "PASS"},
        {"REMOTE-FLAGS", "NOTE", "src boolean on = isFeatureEnabled(\"x\");"},
        {"REMOTE-FLAGS", "PASS"},
        {"WEB-WRAPPER", "WARNING", "call com/codename1/ui/BrowserComponent#setURL"},
        {"WEB-WRAPPER", "NOT_APPLICABLE"},
        {"WEB-WRAPPER", "PASS", "call com/codename1/ui/BrowserComponent#setURL", "src Object a = new Form();",
            "src Object b = new Form();", "src Object c = new Form();"},
        {"HINT-DEPRECATED", "NOTE", "hint and.captureRecord=enabled"},
        {"HINT-DEPRECATED", "PASS"},
        {"HINT-CONFLICT", "WARNING", "hint android.disableR8=true", "hint harden.level=standard"},
        {"HINT-CONFLICT", "PASS", "hint android.disableR8=true"},
        {"DYNAMIC-CODE", "WARNING", "call bsh/Interpreter#eval"},
        {"DYNAMIC-CODE", "PASS"},
        {"REVIEW-VIDEO", "WARNING", "call com/codename1/nfc/Nfc#getInstance"},
        {"REVIEW-VIDEO", "PASS", "call com/codename1/nfc/Nfc#getInstance",
            "file store/review-video-url.txt|https://acme.com/v"},
        {"REVIEW-VIDEO", "NOT_APPLICABLE"},
        {"IPV4-LITERAL", "WARNING", "src String s = \"https://203.0.113.7/api\";"},
        {"IPV4-LITERAL", "PASS"},
        {"CLEARTEXT", "NOTE", "src String s = \"http://api.acme.com\";"},
        {"CLEARTEXT", "PASS", "src String s = \"https://api.acme.com\";"},
        {"URL-UNREACHABLE", "NOT_CHECKED"},
        {"HOST-UNRESOLVED", "NOT_CHECKED"},
        {"NO-IPV6", "NOT_CHECKED"},
        {"SECRET-IN-CLIENT", "BLOCKER", "src String s = \"sk-abcdefghijklmnopqrst\";"},
        {"SECRET-IN-CLIENT", "PASS"},
        {"INSECURE-TOKEN", "WARNING", "src void t() { Preferences.set(\"token\", t); }"},
        {"INSECURE-TOKEN", "PASS", "src void t() { Preferences.set(\"theme\", t); }"},
        {"LOGS-PII", "NOTE", "src void t() { Log.p(\"\" + email); }"},
        {"LOGS-PII", "PASS"},
        {"DEEPLINK-VALIDATE", "NOTE", "src String a = CN.getProperty(\"AppArg\", null);", "src void t() { deleteAll(); }"},
        {"DEEPLINK-VALIDATE", "PASS", "src String a = CN.getProperty(\"AppArg\", null);"},
        {"DEEPLINK-VALIDATE", "NOT_APPLICABLE"},
        {"ANDROID-DEBUGGABLE", "BLOCKER", "hint android.onDeviceDebug=true"},
        {"ANDROID-DEBUGGABLE", "BLOCKER", "hint android.xapplication_attr=android:debuggable=\"true\""},
        {"ANDROID-DEBUGGABLE", "PASS"},
        {"ANDROID-BACKUP", "NOTE", "src String s = \"Sign in\";"},
        {"ANDROID-BACKUP", "PASS", "src String s = \"Sign in\";", "hint android.allowBackup=false"},
        {"ANDROID-BACKUP", "NOT_APPLICABLE"},
        {"HINT-UNKNOWN", "WARNING", "hint ios.noSuchHint=1"},
        {"HINT-UNKNOWN", "PASS"},
        {"HINT-VALUE", "WARNING", "hint android.disableR8=yes please"},
        {"HINT-VALUE", "PASS", "hint android.allowBackup=true"},
        {"HINT-RISK", "WARNING", "hint android.disableR8=true"},
        {"HINT-RISK", "PASS", "hint android.disableR8=false"},
        {"PLAY-TARGET-PINNED", "WARNING", "hint android.targetSDKVersion=33"},
        {"PLAY-TARGET-PINNED", "PASS"},
        {"EXPORT-COMPLIANCE", "PASS"},
        {"ORIENTATION-LOCK", "NOTE", "call com/codename1/ui/Display#lockOrientation"},
        {"ORIENTATION-LOCK", "PASS"},
        {"ICON-MISSING", "BLOCKER", "rm common/icon.png"},
        {"ICON-MISSING", "PASS"},
        {"ICON-FORMAT", "BLOCKER", "file common/icon.png|not a picture"},
        {"ICON-FORMAT", "BLOCKER", "jpg common/icon.png 512 512"},
        {"ICON-FORMAT", "PASS"},
        {"ICON-FORMAT", "NOT_APPLICABLE", "rm common/icon.png"},
        {"ICON-SIZE", "NOT_APPLICABLE", "file common/icon.png|not a picture"},
        {"ICON-SIZE", "BLOCKER", "png common/icon.png 256 256"},
        {"ICON-SIZE", "BLOCKER", "png common/icon.png 1024 512"},
        {"ICON-SIZE", "PASS", "png common/icon.png 1024 1024"},
        {"ICON-ALPHA", "BLOCKER", "clear common/icon.png 1024 1024"},
        {"ICON-ALPHA", "PASS"},
        {"ICON-ALPHA", "NOT_APPLICABLE", "rm common/icon.png"},
        {"LISTING-IMAGES", "NOT_CHECKED"},
        {"LISTING-IMAGES", "PASS", "png common/cn1-metadata/apple/en-US/screenshots/APP_IPHONE_67/1.png 1290 2796", "jpg common/cn1-metadata/apple/en-US/screenshots/APP_IPHONE_67/2.jpg 2868 1320"},
        {"LISTING-IMAGES", "WARNING", "png common/cn1-metadata/apple/en-US/screenshots/APP_IPHONE_67/1.png 1080 1920"},
        {"LISTING-IMAGES", "WARNING", "clear common/cn1-metadata/apple/en-US/screenshots/APP_IPHONE_67/1.png 1290 2796"},
        {"LISTING-IMAGES", "WARNING", "file common/cn1-metadata/apple/en-US/screenshots/APP_IPHONE_67/1.png|no picture"},
        {"LISTING-IMAGES", "WARNING", "png common/cn1-metadata/google/en-US/screenshots/phoneScreenshots/1.png 1080 1920"},
        {"LISTING-IMAGES", "WARNING", "png common/cn1-metadata/google/en-US/screenshots/phoneScreenshots/1.png 1080 2400", "png common/cn1-metadata/google/en-US/screenshots/phoneScreenshots/2.png 1080 1920"},
        {"LISTING-IMAGES", "PASS", "png common/cn1-metadata/google/en-US/screenshots/phoneScreenshots/1.png 1080 1920", "png common/cn1-metadata/google/en-US/screenshots/phoneScreenshots/2.png 1080 1920",
            "png common/cn1-metadata/google/en-US/screenshots/featureGraphic/1.png 1024 500"},
        {"LISTING-IMAGES", "WARNING", "png common/cn1-metadata/google/en-US/screenshots/featureGraphic/1.png 500 1024"},
        {"ICON-SIZE", "PASS"},
        {"ICON-SIZE", "NOT_APPLICABLE", "rm common/icon.png"},
        {"DEFAULT-ICON", "PASS"},
        {"DEFAULT-ICON", "NOT_APPLICABLE", "rm common/icon.png"},
        {"AGE-RATING-FILE", "WARNING", "file common/cn1-metadata/apple/age_rating.properties|sharedLocation=maybe"},
        {"AGE-RATING-FILE", "PASS"},
        {"AGE-RATING-FILE", "NOT_APPLICABLE", "rm common/cn1-metadata/apple/age_rating.properties"},
        {"AGE-RATING-DECLARATIONS", "WARNING", "rm common/cn1-metadata/apple/age_rating.properties"},
        {"AGE-RATING-DECLARATIONS", "PASS"},
        {"OTHER-PLATFORM", "WARNING", "src String s = \"Get it on Google Play\";"},
        {"OTHER-PLATFORM", "WARNING", "file common/cn1-metadata/apple/en-US/description.txt|Also for Android"},
        {"OTHER-PLATFORM", "WARNING", "file common/cn1-metadata/google/en-US/description.txt|As on your iPad."},
        {"OTHER-PLATFORM", "PASS", "file common/cn1-metadata/google/en-US/description.txt|See Tripadvisor in our in-app store"},
        {"OTHER-PLATFORM", "PASS"},
        {"NEGATIVE-APPLE", "WARNING", "src String s = \"Unlike Apple, we care\";"},
        {"NEGATIVE-APPLE", "PASS"},
        {"LISTING-INVALID", "WARNING",
            "file common/cn1-metadata/apple/en-US/name.txt|A name that is much longer than thirty characters"},
        {"LISTING-URLS", "WARNING", "file common/cn1-metadata/apple/en-US/name.txt|Fixture"},
        {"LISTING-INVALID", "PASS", "file common/cn1-metadata/apple/en-US/name.txt|Fixture"},
        {"LISTING-URLS", "PASS", "file common/cn1-metadata/apple/en-US/privacy_url.txt|https://acme.com/p",
            "file common/cn1-metadata/apple/en-US/support_url.txt|https://acme.com/s"},
        {"LISTING-URLS", "NOT_APPLICABLE"},
        {"POLICY-OMITS", "WARNING", "file p.md|We keep nothing.", "arg --policy @/p.md",
            "hint ios.NSCameraUsageDescription=Scan a receipt"},
        {"POLICY-OMITS", "PASS", "file p.md|The camera scans receipts.", "arg --policy @/p.md",
            "hint ios.NSCameraUsageDescription=Scan a receipt"},
        {"POLICY-OMITS", "NOT_CHECKED"},
        {"CAPABILITIES-MISSING", "BLOCKER", INTERPRETS},
        {"CAPABILITIES-MISSING", "PASS", BASIC},
        {"CAPABILITIES-MISSING", "NOT_APPLICABLE"},
        {"CAPABILITY-SYNTAX", "BLOCKER", BASIC + "camera maybe"},
        {"CAPABILITY-SYNTAX", "PASS", BASIC},
        {"CAPABILITY-SYNTAX", "NOT_APPLICABLE"},
        {"CAPABILITY-UNKNOWN", "WARNING", BASIC + "teleport declare -- why not"},
        {"CAPABILITY-UNKNOWN", "PASS", BASIC},
        {"CAPABILITY-UNKNOWN", "NOT_APPLICABLE"},
        {"CAPABILITY-UNDECIDED", "BLOCKER", BASIC},
        {"CAPABILITY-UNDECIDED", "NOT_APPLICABLE"},
        {"CAPABILITY-UNDECIDED", "PASS", BASIC + decided()},
        {"CAPABILITY-UNDECLARED", "BLOCKER", BASIC + "camera declare -- scans"},
        {"CAPABILITY-UNDECLARED", "PASS", BASIC + "camera simulate -- a picture"},
        {"CAPABILITY-UNDECLARED", "NOT_CHECKED", INTERPRETS},
        {"CAPABILITY-UNDECLARED", "NOT_APPLICABLE"},
        {"CAPABILITY-PROMPT-UNUSED", "WARNING", BASIC + "camera simulate -- a picture",
            "hint ios.NSCameraUsageDescription=Scan a receipt"},
        {"CAPABILITY-PROMPT-UNUSED", "PASS", BASIC + "camera simulate -- a picture"},
        {"CAPABILITY-PROMPT-UNUSED", "NOT_APPLICABLE"},
        {"ACCEPT-NO-REASON", "WARNING", "file store-audit-accepted.txt|LOGS-PII"},
        {"ACCEPT-NO-REASON", "PASS", "file store-audit-accepted.txt|LOGS-PII -- none"},
        {"ACCEPT-NO-REASON", "NOT_APPLICABLE"},
        {"STALE-ACCEPT", "NOTE", "file store-audit-accepted.txt|LOGS-PII -- none"},
        {"STALE-ACCEPT", "PASS", "file store-audit-accepted.txt|LOGS-PII -- none", "src void t() { Log.p(\"\" + email); }"},
        {"STALE-ACCEPT", "NOT_APPLICABLE"},
    };

    /// Rules whose finding or pass has a test of its own, below or in another class.
    private static final Set<String> ELSEWHERE = new HashSet<String>(Arrays.asList("NO-PRIVACY-LINK BLOCKER",
            "NO-VERSION BLOCKER", "EXPORT-COMPLIANCE BLOCKER", "DEFAULT-ICON BLOCKER", "URL-UNREACHABLE BLOCKER",
            "URL-UNREACHABLE PASS", "HOST-UNRESOLVED BLOCKER", "HOST-UNRESOLVED PASS", "NO-IPV6 BLOCKER",
            "NO-IPV6 PASS"));

    /// A decision for every area.
    private static String decided() {
        StringBuilder sb = new StringBuilder();
        for (String n : CapabilityRules.names().split(", ")) {
            sb.append(n).append(" simulate -- not on this device\n");
        }
        return sb.toString();
    }

    @TempDir
    File dir;

    @TestFactory
    List<DynamicTest> cases() {
        List<DynamicTest> tests = new ArrayList<DynamicTest>();
        for (int i = 0; i < CASES.length; i++) {
            final String[] c = CASES[i];
            final File project = new File(dir, "case" + i);
            tests.add(DynamicTest.dynamicTest(c[0] + ' ' + c[1] + ' ' + i, () -> {
                Fixture f = new Fixture(project);
                for (int s = 2; s < c.length; s++) {
                    f.step(c[s]);
                }
                Report r = f.review();
                List<Outcome> got = Fixture.outcomes(r, c[0]);
                assertTrue(!got.isEmpty() && got.get(0) == Outcome.valueOf(c[1]),
                        "expected " + c[1] + " and got " + got + '\n' + r.toText());
                for (Check k : r.checks()) {
                    assertLeadsSomewhere(project, k);
                }
            }));
        }
        return tests;
    }

    /// A finding names a file that is there and a line it has, or one the developer is to make.
    private static void assertLeadsSomewhere(File project, Check c) throws java.io.IOException {
        Place p = c.change();
        String about = c.rule().id() + " leads to " + p;
        if (!c.outcome().isFinding()) {
            assertEquals(null, p, about);
            return;
        }
        if (p == null) {
            assertTrue(c.where().startsWith("com.acme.fixture."), about + " for " + c.where() + ' ' + c.message());
            return;
        }
        File f = new File(p.path()).isAbsolute() ? new File(p.path()) : new File(project, p.path());
        if (p.line() > 0) {
            List<String> lines = java.nio.file.Files.readAllLines(f.toPath());
            assertTrue(p.line() <= Math.max(1, lines.size()), about);
            if (lines.isEmpty()) {
                assertEquals("", p.text(), about);
            } else if (p.isThere()) {
                assertEquals(lines.get(p.line() - 1).trim(), p.text(), about);
            } else {
                assertTrue(p.text().startsWith("codename1.arg."), about);
            }
        } else {
            assertEquals(p.isThere(), f.exists(), about);
        }
    }

    @Test
    void everyRuleHasAProjectThatBreaksItAndOneThatKeepsIt() {
        Set<String> have = new HashSet<String>(ELSEWHERE);
        for (String[] c : CASES) {
            have.add(c[0] + ' ' + (Outcome.valueOf(c[1]).atLeast(Outcome.NOTE) ? "BLOCKER" : c[1]));
        }
        List<String> missing = new ArrayList<String>();
        for (Rule r : RuleCatalog.all()) {
            for (String o : new String[] {"BLOCKER", "PASS"}) {
                if (!have.contains(r.id() + ' ' + o)) {
                    missing.add(r.id() + ' ' + o);
                }
            }
        }
        assertEquals(new ArrayList<String>(), missing);
    }
}
