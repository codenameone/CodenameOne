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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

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
        {"motion", "We count your steps."},
        {"motion", "We collect the number of steps, distance and calories."},
        {"motion", "We read your daily steps, distance and floors climbed."},
        {"motion", "The app tracks steps."},
        {"motion", "Steps, distance and active minutes are stored on the device."},
        {"motion", "We use the accelerometer and gyroscope of your device."},
        {"motion", "We use the activity recognition permission to detect walking."},
        {"motion", "We use the pedometer."},
        {"phone", "The app makes calls for you."},
        {"phone", "The app places a call when you tap a number."},
        {"phone", "The app answers calls for you."},
        {"phone", "The app can make and manage phone calls."},
        {"phone", "We read your call logs."},
        {"phone", "The app makes or receives calls."},
        {"phone", "We identify the caller ID of unknown callers."},
        {"location-background", "We collect your location when the app is open and all the time if you allow it."},
        {"location-background", "You can allow access to your location all the time."},
        {"location-background", "This app collects location data to enable run tracking even when MyRun is closed or not in use."},
        {"location-background", "We collect your location both while in use and when not in use."},
        {"location-background", "We collect location data even when the app isn't running."},
        {"location-background", "We collect location data even when the app isn't open."},
        {"location-background", "We collect precise location when the Services are not in use."},
        {"location-background", "We collect your location even after you close the app."},
        {"location-background", "We collect your location when you're not using the app."},
        {"location-background", "We collect location while the app runs in the background."},
        {"location-background", "We collect your location even when the screen is off."},
        {"location-background", "We collect location even when the app has been closed."},
        {"location", "We collect your latitude and longitude."},
        {"location", "We collect your geo-location."},
        {"location", "We determine your geographic position."},
        {"health", "We read your weight, height and body mass index."},
        {"health", "We read your steps."},
        {"health", "We read calories burned and your exercise sessions."},
        {"home", "We control the smart devices in your home."},
        {"home", "We control Matter lights and locks."},
        {"home", "We read the devices of your Apple Home."},
        {"cloud-ai", "We use generative A.I. features."},
        {"cloud-ai", "Your prompts are sent to ChatGPT."},
        {"cloud-ai", "Your prompts are sent to Mistral."},
        {"contacts", "We read your address book."},
        {"contacts", "We upload your contact list."},
        {"contacts", "We read your phone book."},
        {"photos", "We read the images and videos you pick from your gallery."},
        {"photos", "We read your pictures."},
        {"biometrics", "You may unlock the app with Touch ID."},
        {"biometrics", "You may unlock the app with your fingerprint."},
        {"microphone", "We record audio when you make a voice note."},
        {"sms", "We read your SMS messages."},
        {"contacts", "Contacts are read from your device to find friends."},
        {"contacts", "We access your contacts."},
        {"home", "We control your home devices."},
        {"home", "We read your home devices, locks and lights."},
        {"location-background", "We collect your location if the location permission is set to \"Always\"."},
        {"location-background", "If you select \"Always\" we use your location to find friends."},
        {"location-background", "With Always location permission we record your route."},
        {"location-background", "Location (Always and When In Use)"},
        {"location-background", "We read your location when you are not using our mobile app."},
        {"location-background", "We read your location even when you are not using MyRun."},
        {"location-background", "We read your location even if you are not using it."},
        {"location-background", "We read your location when the app is fully closed."},
        {"location-background", "We read your location even if you close the app."},
        {"location-background", "We read your location when the app is not currently in use."},
        {"location-background", "We read your location when your phone is locked."},
        {"location-background", "We read your location even when the app isn&rsquo;t running."},
        {"sms", "The app sends text messages on your behalf."},
        {"sms", "We need permission to read and send text messages."},
        {"sms", "We read the text messages on your device."},
        {"sms", "We access text messages to verify your number."},
        {"phone", "We use this permission to call the number you tap."},
        {"phone", "The app lets you call your contacts."},
        {"phone", "This app needs permission to call the restaurant directly."},
        {"phone", "The app can make voice calls."},
        {"phone", "We read your call records."},
        {"microphone", "We record video and audio."},
        {"microphone", "Audio and video recordings stay on the device."},
        {"microphone", "We use speech recognition."},
        {"photos", "We read the image you choose."},
        {"photos", "We read media files on your device."},
        {"photos-add", "We save the image to your device."},
        {"biometrics", "We use face recognition to unlock the app."},
        {"health", "We read your exercise data."},
        {"motion", "We read your step data."},
        {"location", "We use the location of your device."},
        {"location", "We ask for the location permission."},
        {"location", "Results are based on the location data you share."},
        {"location", "We contact you with offers based on your location."},
        {"location", "We use your number to contact you by phone and your location to find stores near you."},
        {"camera", "<li>contact you by email</li><li>read codes with your camera</li>"},
        {"calendar", "We contact you with reminders from your calendar."},
        {"contacts", "We read the contacts you choose."},
        {"contacts", "Only the contacts you select are sent to our server."},
        {"contacts", "We upload your business contacts to our server."},
        {"health", "We collect your age, height and weight."},
        {"health", "We store weight and other measurements."},
        {"photos", "You may upload a profile picture."},
        {"photos", "You can take a picture with the camera or pick one."},
        {"home", "We control your smart devices, such as lights and locks."},
        {"phone", "The app can place telephone calls."},
        {"phone", "We use this permission to make telephone calls."},
        {"biometrics", "You can sign in with the device fingerprint sensor."},
        {"cloud-ai", "We use generative-AI services."},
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
        {"motion", "We may process your data in order to take steps at your request prior to entering into a contract."},
        {"motion", "We will take all steps reasonably necessary to ensure that your data is treated securely."},
        {"motion", "To delete your account, follow the steps below."},
        {"motion", "The steps we take to protect your data are described here."},
        {"motion", "We take certain steps designed to protect your information."},
        {"motion", "We take commercially reasonable steps designed to protect your data."},
        {"motion", "We will take other steps required by law."},
        {"motion", "We are taking steps that protect your data."},
        {"motion", "We take a number of steps designed to protect your data."},
        {"motion", "Please complete the steps described in the settings."},
        {"motion", "Follow these simple steps in the app."},
        {"motion", "We take several steps that limit access."},
        {"motion", "We take precautionary steps before sharing data."},
        {"motion", "We will take steps to verify your identity."},
        {"phone", "Android shows a permission dialog before we read the camera."},
        {"phone", "You can withdraw your consent in the dialog that appears."},
        {"phone", "You may call our support line."},
        {"phone", "You can call the number below with any question."},
        {"phone", "To opt out, you may call a toll-free number."},
        {"phone", "You may email or call the Attorney General."},
        {"phone", "We may record when you make a call to our support."},
        {"location-background", "We are not using your location for advertising."},
        {"location-background", "We always ask for your consent before we read your location."},
        {"location-background", "If your account with the application is closed we delete your location history."},
        {"location", "Your information may be transferred to other locations outside your country."},
        {"health", "This describes the steps you can take to protect your data."},
        {"health", "We give no warranty of fitness for a particular purpose."},
        {"health", "We may disclose data to protect the health and safety of any person."},
        {"home", "We take this matter seriously."},
        {"home", "We collect your home address."},
        {"home", "We collect your home device settings."},
        {"cloud-ai", "Write to privacy@acme.ai with any question."},
        {"cloud-ai", "Google uses machine learning to detect invalid ad clicks."},
        {"calendar", "Data is kept for ninety calendar days."},
        {"calendar", "Data is kept for one calendar week."},
        {"calendar", "In the preceding calendar-year."},
        {"contacts", "For questions, the contacts are listed below."},
        {"sms", "We may send you a text message."},
        {"biometrics", "We use device fingerprinting to prevent fraud."},
        {"biometrics", "We collect browser fingerprints and cookies."},
        {"home", "You may use smart devices such as smartphones to visit us."},
        {"health", "We do not give weight to such requests."},
        {"health", "We protect the health, safety or rights of others."},
        {"health", "There is no warranty of merchantability or fitness."},
        {"photos", "The full picture of our practices is given here."},
        {"sms", "To contact You by email, telephone calls, SMS, or other equivalent forms of electronic communication."},
        {"phone", "To contact You by email, telephone calls, SMS, or other equivalent forms of electronic communication."},
        {"phone", "We may contact you by phone call or email."},
        {"location", "This applies regardless of your location."},
        {"location", "We do not disclose the location of our servers."},
        {"contacts", "When a person contacts our support, we keep the mail."},
        {"contacts", "If someone contacts you claiming to be us, tell us."},
        {"cloud-ai", "We use your address for order fulfillment."},
        {"cloud-ai", "Write to privacy@acme-ai.com with any question."},
        {"sms", "With your consent we send text messages about your order."},
        {"sms", "You can stop the text messages at any time by replying STOP."},
        {"sms", "Message rates apply to the text messages we send you."},
        {"location-background", "If you are not using GPS, your location is approximated from your IP address."},
        {"location-background", "We use your location if you are not using Wi-Fi."},
        {"location-background", "If the service is terminated, we delete your location data."},
        {"location-background", "We keep your location until the service is terminated."},
    };

    @Test
    void whatAPolicySaysCounts() {
        assertEquals("", wrong(MENTIONED, true));
    }

    @Test
    void boilerplateDoesNot() {
        assertEquals("", wrong(NOT_MENTIONED, false));
    }

    @Test
    void aLongPolicyIsReadQuickly() {
        StringBuilder b = new StringBuilder();
        while (b.length() < 100000) {
            b.append("your daily app location always making use of the image, ");
        }
        String text = CapabilityRules.plain(b.toString());
        assertTimeoutPreemptively(java.time.Duration.ofSeconds(20), () -> {
            for (String[] c : MENTIONED) {
                CapabilityRules.mentions(c[0], text);
            }
        });
    }

    private static String wrong(String[][] sentences, boolean expected) {
        StringBuilder out = new StringBuilder();
        for (String[] c : sentences) {
            if (CapabilityRules.mentions(c[0], CapabilityRules.plain(c[1])) != expected) {
                out.append(c[0]).append(": ").append(c[1]).append('\n');
            }
        }
        return out.toString();
    }
}
