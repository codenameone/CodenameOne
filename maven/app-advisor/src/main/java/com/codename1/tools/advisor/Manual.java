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
import java.util.List;

/// What only the developer can confirm: answers in the store consoles, accounts, screenshots.
/// These are a list to walk through and never count as passed.
final class Manual {
    private Manual() {
    }

    static List<String> items(Findings f) {
        List<String> m = new ArrayList<String>();
        m.add("The privacy policy is linked in both listings and in the application, and names every company that gets data.");
        m.add("Apple's privacy labels and Google's Data safety form are answered from one list of the data collected.");
        m.add("Apple's age rating questions and Google's content rating are answered. Play removes an application without one.");
        m.add("If a US state with an App Store Accountability Act is among the countries, the application reads the store's "
                + "age signal only to restrict content, and handles a parent taking consent back.");
        m.add("The screenshots and the video show this version, with no device frames in the video and no Apple hardware.");
        m.add("Every screen of the release works against the production server, and no feature is hidden from the reviewer.");
        m.add("The version and build numbers are higher than in the last upload.");
        m.add("The layout was checked on an iPad, a tablet and a foldable.");
        m.add("Controls are read out by VoiceOver and TalkBack, text scales and contrast is enough. Apple's Accessibility "
                + "Nutrition Labels claim only that.");
        m.add("A native interface that calls an API Apple wants a reason for declares it with ios.privacy.<Category>, and "
                + "every pod and cn1lib has its own privacy manifest.");
        m.add("Play Console: the package name is registered for developer verification, and a finance, health or gambling "
                + "application belongs to an organization account.");
        m.add("Play Console, new personal account: a closed test with 12 testers ran for 14 days.");
        m.add("European Union: the trader status and contact details are filled in, in both consoles.");
        if (f.has("accounts")) {
            m.add("The review notes and Play's App access section have a demo account with sample data, and say what to try.");
            m.add("Deleting an account deletes its data on the server and revokes the Apple token, and Play has the address of "
                    + "the page that does it.");
            m.add("Sign in with Apple has Apple's button, does not ask again for the name or email, and the mail domain is "
                    + "registered for Apple's private relay.");
        }
        if (f.has("iap")) {
            m.add("The products are Ready to Submit in App Store Connect and active in the Play Console.");
            m.add("The buy screen shows the price, the period, what is included, the renewal, how to cancel, and links to the "
                    + "privacy policy and the terms.");
            m.add("A paid feature works when the user refuses an optional permission.");
        }
        if (f.has("subscriptions")) {
            m.add("Cancelling is as easy as subscribing, and users in the European Union can withdraw.");
        }
        if (f.has("ai")) {
            m.add("The consent screen names the AI service and the data. A generator of images or video has safeguards "
                    + "against intimate imagery, and the test account reaches it.");
        }
        if (f.has("ugc")) {
            m.add("Somebody acts on a report within 24 hours, and a contact is published.");
        }
        if (f.has("tracking")) {
            m.add("The tracking question comes before the SDK starts, nothing depends on Allow, and the labels say Data Used "
                    + "to Track You.");
        }
        if (f.has("health")) {
            m.add("Health data stays out of analytics, advertising and iCloud.");
        }
        if (f.has("gambling")) {
            m.add("There is a gambling licence for every country offered, and other countries are blocked.");
        }
        if (f.has("lootbox")) {
            m.add("The odds of a random reward are shown before it is bought.");
        }
        if (f.has("dynamic-code")) {
            m.add("The source of every program can be read and edited on the device, none comes from a server, and the review "
                    + "notes say so (2.5.2, 4.7.2).");
        }
        if (f.has("push")) {
            m.add("The application works without notifications, and they carry no advertising the user did not agree to.");
        }
        if (f.has("location") || f.has("camera") || f.has("contacts") || f.has("microphone")) {
            m.add("Each permission is asked for when its feature starts, after a line that says why, and the rest works when "
                    + "the user refuses.");
        }
        return m;
    }
}
