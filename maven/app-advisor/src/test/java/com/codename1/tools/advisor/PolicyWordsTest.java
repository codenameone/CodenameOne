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

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Sentences of the kind privacy policies contain, held against the words the advisor looks for. A
/// change to a pattern adds the sentence that asked for it, so that no later one takes it back.
class PolicyWordsTest {
    private static final String[][] MENTIONED = {
        {"location", "We collect geolocation data to show nearby stores."},
        {"location", "We use your location."},
        {"location", "GPS coordinates are stored on the device."},
        {"location-background", "This app collects location data to enable walk recording even when the app is closed or not in use."},
        {"location-background", "In the background we record your location."},
        {"location-background", "We read your location even when the app is not running."},
        {"location-background", "Location is recorded even when you are not actively using the app."},
        {"location-background", "We store your location when the app is minimized."},
        {"location-background", "You may allow location access always."},
        {"motion", "The app counts your steps during a walk."},
        {"motion", "We read the steps you take and your distance."},
        {"motion", "Your step count stays on the device."},
        {"motion", "We use motion data."},
        {"health", "We read your steps and sleep."},
        {"health", "We read your heart rate."},
        {"health", "Health data never leaves the device."},
        {"home", "We use Matter to control your lights and locks."},
        {"home", "We control your home accessories."},
        {"home", "HomeKit data is not shared."},
        {"cloud-ai", "We send your questions to OpenAI's GPT-4 model."},
        {"cloud-ai", "Texts are sent to an AI provider."},
        {"cloud-ai", "Your notes are read by Claude."},
        {"phone", "The app can call a store when you tap its number."},
        {"phone", "This permission is used for making calls."},
        {"phone", "We detect incoming and outgoing calls to pause playback."},
        {"phone", "It starts phone calls when you tap a number."},
        {"phone", "We read the call log."},
        {"calendar", "We read your calendar."},
        {"calendar", "Your calendar events stay on the device."},
        {"siri", "Siri may read the title of a note."},
    };
    private static final String[][] NOT_MENTIONED = {
        {"location", "The allocation of costs is ours."},
        {"location-background", "When your account is closed we delete your location history."},
        {"location-background", "We use your location while you use the app."},
        {"motion", "We take reasonable steps to protect your data."},
        {"motion", "We have taken steps to secure our servers."},
        {"motion", "Follow the following steps to delete your account."},
        {"motion", "We send promotional mails."},
        {"motion", "We take appropriate technical steps to keep it safe."},
        {"health", "We take reasonable steps to protect your data."},
        {"home", "No matter where you live, you may ask us."},
        {"home", "The home page has a contact form."},
        {"cloud-ai", "We store the device model."},
        {"cloud-ai", "Send us an email."},
        {"phone", "We store your phone number."},
        {"phone", "Call us with any question."},
        {"calendar", "We answer once in each calendar year."},
        {"siri", "Users desiring a copy may ask."},
    };

    @Test
    void whatAPolicySaysCounts() {
        for (String[] c : MENTIONED) {
            assertTrue(CapabilityRules.mentions(c[0], c[1]), c[0] + ": " + c[1]);
        }
    }

    @Test
    void boilerplateDoesNot() {
        for (String[] c : NOT_MENTIONED) {
            assertFalse(CapabilityRules.mentions(c[0], c[1]), c[0] + ": " + c[1]);
        }
    }
}
