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

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/// Every rule, in the order the report shows them.
public final class RuleCatalog {
    private static final Map<String, Rule> RULES = new LinkedHashMap<String, Rule>();

    static {
        add("BUILD-REFUSES", "Permissions", "The build accepts the configuration",
                "", Target.IOS, Target.ANDROID, Target.MAC);
        add("PURPOSE-MISSING", "Permissions", "Every permission prompt has its text",
                "Apple 5.1.1", Target.IOS);
        add("PURPOSE-VAGUE", "Permissions", "The prompts say what this application does with the access",
                "Apple 5.1.1", Target.IOS, Target.MAC);
        add("PURPOSE-UNUSED", "Permissions", "No prompt text for something the application never uses",
                "Apple 5.1.1", Target.IOS);
        add("HINT-INERT", "Permissions", "No permission hint that does nothing by itself",
                "", Target.IOS);
        add("LOCATION-ALWAYS", "Permissions", "No background location without a reason",
                "Apple 2.5.4", Target.IOS);
        add("PREPROMPT-ALLOW", "Permissions", "No button of the application says Allow",
                "Apple 5.1.1(iv)", Target.IOS);
        add("PHOTOS-MULTISELECT-UNUSED", "Permissions", "The multiple photo picker is on only when it is used",
                "Apple 5.1.1", Target.IOS);
        add("PHOTOS-MULTISELECT-OFF", "Permissions", "A multiple photo pick is turned on for iOS",
                "", Target.IOS);
        add("PHOTOS-FULL-ACCESS", "Permissions", "Photos are picked without reading the library",
                "Apple 5.1.1", Target.IOS);
        add("PHOTOS-BROAD-ANDROID", "Permissions", "Photos are picked without the media permissions",
                "https://support.google.com/googleplay/android-developer/answer/14115180", Target.ANDROID);
        add("PHOTOS-STORAGE-BLOCKED", "Permissions", "The gallery opens on Android 12 and older",
                "", Target.ANDROID);
        add("PLAY-SENSITIVE-PERMISSION", "Permissions", "No Android permission that Play wants a declaration for",
                "https://support.google.com/googleplay/android-developer/answer/9888170", Target.ANDROID);
        add("ANDROID-LIBRARY-PERMISSIONS", "Permissions", "The Gradle dependencies add no permission of their own",
                "https://support.google.com/googleplay/android-developer/answer/9888170", Target.ANDROID);
        add("APPLE-RESTRICTED", "Permissions", "No entitlement or background mode that Apple asks about",
                "Apple 2.5.4", Target.IOS, Target.WATCH, Target.TV, Target.MAC);
        add("UNUSED-ENTITLEMENT", "Permissions", "Every background mode has a feature that uses it",
                "Apple 2.5.4", Target.IOS);
        add("IAP-NO-RESTORE", "Payments", "Purchases can be restored",
                "Apple 3.1.1", Target.IOS, Target.MAC);
        add("SUB-NO-MANAGE", "Payments", "A subscription can be managed from the application",
                "Apple 3.1.2", Target.IOS, Target.ANDROID);
        add("SUB-NO-DISCLOSURE", "Payments", "The renewal of a subscription is disclosed",
                "Apple 3.1.2", Target.IOS, Target.ANDROID);
        add("EXTERNAL-PAYMENT", "Payments", "No link to a checkout outside the store",
                "Apple 3.1.1", Target.IOS, Target.ANDROID);
        add("LOOTBOX-ODDS", "Payments", "No random paid reward without its odds",
                "Apple 3.1.1", Target.IOS, Target.ANDROID);
        add("SIWA-MISSING", "Accounts", "Sign in with Apple stands beside the other providers",
                "Apple 4.8", Target.IOS, Target.MAC);
        add("NO-ACCOUNT-DELETION", "Accounts", "An account can be deleted in the application",
                "https://support.google.com/googleplay/android-developer/answer/13327111", Target.IOS,
                Target.ANDROID);
        add("AI-NO-CONSENT", "AI and user content", "The user agrees before data goes to an AI service",
                "Apple 5.1.2(i)", Target.IOS);
        add("AI-NO-REPORT", "AI and user content", "Generated content can be reported",
                "Apple 1.2", Target.IOS, Target.ANDROID);
        add("UGC-MODERATION", "AI and user content", "Users can report content and block each other",
                "Apple 1.2", Target.IOS, Target.ANDROID);
        add("MEDICAL-CLAIM", "AI and user content", "No medical claim",
                "Apple 1.4.1", Target.IOS, Target.ANDROID);
        add("RATING-INCENTIVE", "AI and user content", "Ratings are asked for only by the system prompt",
                "Apple 5.6.1", Target.IOS, Target.ANDROID);
        add("ATT-MISSING", "Privacy", "Tracking asks first",
                "Apple 5.1.2", Target.IOS);
        add("NO-PRIVACY-LINK", "Privacy", "The privacy policy can be read in the application",
                "https://support.google.com/googleplay/android-developer/answer/10144311", Target.IOS,
                Target.ANDROID);
        add("POLICY-OMITS", "Privacy", "The privacy policy names what the application uses",
                "https://support.google.com/googleplay/android-developer/answer/10144311", Target.IOS,
                Target.ANDROID);
        add("PLACEHOLDER", "Completeness", "No placeholder text",
                "Apple 2.1", Target.IOS, Target.ANDROID, Target.MAC, Target.WINDOWS, Target.LINUX, Target.WEB);
        add("LOCAL-BACKEND", "Completeness", "The server is not on the developer's machine",
                "Apple 2.1", Target.IOS, Target.ANDROID, Target.MAC, Target.WINDOWS, Target.LINUX, Target.WEB);
        add("STAGING-BACKEND", "Completeness", "The server is not a staging server",
                "Apple 2.1", Target.IOS, Target.ANDROID, Target.MAC, Target.WINDOWS, Target.LINUX, Target.WEB);
        add("NO-VERSION", "Completeness", "The version is set",
                "", Target.IOS, Target.ANDROID, Target.MAC, Target.WINDOWS, Target.LINUX, Target.WEB);
        add("REMOTE-FLAGS", "Completeness", "No feature is switched on after the review",
                "Apple 2.5.19", Target.IOS);
        add("WEB-WRAPPER", "Completeness", "The application is more than a web page",
                "Apple 4.2", Target.IOS);
        add("DYNAMIC-CODE", "Completeness", "The application runs only the code it ships with",
                "Apple 2.5.2", Target.IOS, Target.ANDROID);
        add("REVIEW-VIDEO", "Completeness", "A reviewer can see every feature",
                "Apple 2.1", Target.IOS, Target.ANDROID);
        add("IPV4-LITERAL", "Networking", "No IPv4 address in the code",
                "Apple 2.5.5", Target.IOS);
        add("CLEARTEXT", "Networking", "No unencrypted connection",
                "", Target.IOS, Target.ANDROID);
        add("URL-UNREACHABLE", "Networking", "The addresses in the listing answer",
                "Apple 1.5", Target.IOS, Target.ANDROID);
        add("HOST-UNRESOLVED", "Networking", "The servers exist",
                "Apple 2.1", Target.IOS, Target.ANDROID);
        add("NO-IPV6", "Networking", "The servers have an IPv6 address",
                "Apple 2.5.5", Target.IOS);
        add("SECRET-IN-CLIENT", "Security", "No key of a paid service in the code",
                "", Target.IOS, Target.ANDROID, Target.MAC, Target.WINDOWS, Target.LINUX, Target.WEB);
        add("INSECURE-TOKEN", "Security", "Credentials are kept in SecureStorage",
                "", Target.IOS, Target.ANDROID, Target.MAC, Target.WINDOWS, Target.LINUX, Target.WEB);
        add("LOGS-PII", "Security", "The log carries no personal data",
                "", Target.IOS, Target.ANDROID);
        add("DEEPLINK-VALIDATE", "Security", "A link cannot act without the user",
                "", Target.IOS, Target.ANDROID);
        add("ANDROID-DEBUGGABLE", "Security", "The Android build is not debuggable",
                "", Target.ANDROID);
        add("ANDROID-BACKUP", "Security", "Credentials stay out of the cloud backup",
                "", Target.ANDROID);
        add("HINT-UNKNOWN", "Build hints", "Every hint is one a build reads",
                "", Target.values());
        add("HINT-DEPRECATED", "Build hints", "No deprecated hint",
                "", Target.values());
        add("HINT-VALUE", "Build hints", "Every hint has a value the build understands",
                "", Target.values());
        add("HINT-CONFLICT", "Build hints", "No two settings contradict each other",
                "", Target.values());
        add("HINT-RISK", "Build hints", "No hint that is risky in a store build",
                "", Target.values());
        add("PLAY-TARGET-PINNED", "Build hints", "The Android target level is not pinned",
                "", Target.ANDROID);
        add("EXPORT-COMPLIANCE", "Build hints", "The encryption question is answered",
                "", Target.IOS);
        add("ORIENTATION-LOCK", "Build hints", "The screen can turn",
                "", Target.ANDROID);
        add("ICON-MISSING", "Listing", "There is an icon",
                "Apple 2.3.8", Target.IOS, Target.ANDROID, Target.MAC, Target.WINDOWS, Target.LINUX, Target.WEB);
        add("ICON-FORMAT", "Listing", "The icon is a PNG",
                "", Target.IOS, Target.ANDROID, Target.MAC, Target.WINDOWS, Target.LINUX, Target.WEB);
        add("ICON-SIZE", "Listing", "The icon has a size the builds take",
                "", Target.IOS, Target.ANDROID, Target.MAC, Target.WINDOWS, Target.LINUX, Target.WEB);
        add("ICON-ALPHA", "Listing", "The icon has no transparent pixels",
                "Apple 2.3.8", Target.IOS);
        add("DEFAULT-ICON", "Listing", "The icon is not the template's",
                "Apple 2.3.8", Target.IOS, Target.ANDROID, Target.MAC, Target.WINDOWS, Target.LINUX, Target.WEB);
        add("AGE-RATING-FILE", "Listing", "The age rating answers can be read",
                "Apple 2.3.6", Target.IOS);
        add("AGE-RATING-DECLARATIONS", "Listing", "The age rating declarations are answered",
                "Apple 2.3.6", Target.IOS);
        add("OTHER-PLATFORM", "Listing", "No text names the other store",
                "Apple 2.3.10", Target.IOS, Target.ANDROID);
        add("NEGATIVE-APPLE", "Listing", "No text criticises Apple",
                "Apple 2.3", Target.IOS);
        add("LISTING-INVALID", "Listing", "The store accepts the listing's text",
                "Apple 2.3", Target.IOS, Target.ANDROID);
        add("LISTING-IMAGES", "Listing", "The stores accept the listing's pictures",
                "Apple 2.3.3", Target.IOS, Target.ANDROID);
        add("LISTING-URLS", "Listing", "The listing has its privacy and support addresses",
                "Apple 5.1.1", Target.IOS);
        add("CAPABILITIES-MISSING", "Capabilities", "What the users' programs can reach is decided",
                "Apple 2.5.2", Target.IOS);
        add("CAPABILITY-SYNTAX", "Capabilities", "The capabilities file can be read",
                "", Target.IOS);
        add("CAPABILITY-UNKNOWN", "Capabilities", "The capabilities file names known areas",
                "", Target.IOS);
        add("CAPABILITY-UNDECIDED", "Capabilities", "Every area is decided",
                "", Target.IOS);
        add("CAPABILITY-UNDECLARED", "Capabilities", "A declared area has its hints",
                "", Target.IOS);
        add("CAPABILITY-PROMPT-UNUSED", "Capabilities", "A simulated area asks for nothing",
                "", Target.IOS);
        add("ACCEPT-NO-REASON", "Dismissed findings", "Every dismissed finding has a reason",
                "", Target.values());
        add("STALE-ACCEPT", "Dismissed findings", "Every dismissed finding still exists",
                "", Target.values());
    }

    private RuleCatalog() {
    }

    private static void add(String id, String area, String title, String policy, Target... targets) {
        RULES.put(id, new Rule(id, area, title, policy, targets));
    }

    /// The rule with this ID.
    static Rule get(String id) {
        Rule r = RULES.get(id);
        if (r == null) {
            throw new IllegalArgumentException("No rule " + id);
        }
        return r;
    }

    /// All of them.
    public static List<Rule> all() {
        return Collections.unmodifiableList(new ArrayList<Rule>(RULES.values()));
    }
}
