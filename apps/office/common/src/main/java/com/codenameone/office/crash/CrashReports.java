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
package com.codenameone.office.crash;

import com.codename1.components.SpanLabel;
import com.codename1.crash.CrashProtection;
import com.codename1.io.Log;
import com.codename1.io.Preferences;
import com.codename1.system.CrashReport;
import com.codename1.ui.Button;
import com.codename1.ui.CN;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Display;
import com.codename1.ui.FontImage;
import com.codename1.ui.Form;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;

/// Quantum Office's use of Codename One crash protection, and the person's consent to it.
///
/// `install` runs from `Lifecycle.init` (through `bindCrashProtection`), never from
/// `start`, which runs again on every resume. It registers `OfficeCrashScrubber` first --
/// `CrashProtection.install` replays crashes an earlier run stored, and they must be
/// scrubbed by the office rules too -- and then wraps the crash reporter `install` gave the
/// display, to learn that a crash was captured.
///
/// The order on the EDT: `Display` hands an uncaught exception to its crash reporter before
/// the application's EDT error handler runs. So the crash is captured (stored, and uploaded
/// when the person agreed) and only then does `OfficeApp`'s handler log it and consume it,
/// which keeps the app and its open document up. The handler must therefore not call
/// `CrashProtection.capture` itself: every crash would be reported twice.
///
/// Uploads are off until the person turns them on, in Settings, Privacy, or from the one
/// banner offered after the first captured crash. The cloud endpoint accepts reports only
/// from builds the Codename One cloud build server made for a Pro (or higher) account in
/// the last 30 days: a local build's reports are stored and sent like any other and then
/// dropped by the server.
public final class CrashReports {
    /// The banner's name, for tests and the accessibility tree.
    public static final String BANNER = "crashReports.banner";
    /// The preference `CrashProtection` keeps its switch in (`CrashProtection.PREF_ENABLED`,
    /// which is package-private). The Settings row uses it as its key so it follows a change
    /// made from the banner.
    public static final String ENABLED_KEY = "crashProtectionEnabled";
    /// Set once the person chose, from the banner or in Settings: the banner never returns.
    public static final String DECIDED_KEY = "office.crashReports.decided";

    /// Where the banner goes: an open editor's banner slot.
    public interface BannerSlot {
        /// Shows a banner, or removes it when `banner` is null.
        ///
        /// #### Parameters
        ///
        /// - `banner`: the banner, or null
        ///
        /// #### Returns
        ///
        /// false when there is no editor open to hold it
        boolean set(Component banner);
    }

    private static boolean installed;
    // the banner is offered at most once a run, whatever the person does with it
    private static boolean offeredThisRun;
    private static BannerSlot slot;
    private static OfficeCrashScrubber.Secrets currentSecrets;
    private static Container shown;
    // whether the banner is in the editor's slot rather than over the window
    private static boolean inSlot;

    private CrashReports() {
    }

    /// Registers the office scrubber and installs crash protection. Idempotent.
    ///
    /// #### Parameters
    ///
    /// - `secrets`: the private strings the scrubber masks
    /// - `bannerSlot`: where an open editor shows the consent banner
    public static void install(OfficeCrashScrubber.Secrets secrets, BannerSlot bannerSlot) {
        // the latest app's: a test builds several in one process
        slot = bannerSlot;
        currentSecrets = secrets;
        if (installed) {
            return;
        }
        installed = true;
        // before install: install replays what an earlier run stored
        CrashProtection.setScrubber(new OfficeCrashScrubber(out -> {
            OfficeCrashScrubber.Secrets s = currentSecrets;
            if (s != null) {
                s.collect(out);
            }
        }));
        CrashProtection.install();
        final CrashReport inner = Display.getInstance().getCrashReporter();
        if (inner == null) {
            // the simulator, or the platform opted out in the build: nothing is captured
            return;
        }
        Display.getInstance().setCrashReporter(new CrashReport() {
            @Override
            public void exception(Throwable t) {
                inner.exception(t);
                captured();
            }
        });
    }

    /// Whether the person chose, either way.
    ///
    /// #### Returns
    ///
    /// true once chosen
    public static boolean isDecided() {
        return Preferences.get(DECIDED_KEY, false);
    }

    /// The person's choice, from the banner or Settings: uploads on or off, and never asked again.
    ///
    /// #### Parameters
    ///
    /// - `send`: true to send reports
    public static void choose(boolean send) {
        Preferences.set(DECIDED_KEY, true);
        CrashProtection.setEnabled(send);
        hideBanner();
    }

    /// A crash was captured: offers the banner once, if the person has not chosen.
    static void captured() {
        if (offeredThisRun || isDecided() || CrashProtection.isEnabled()) {
            return;
        }
        // set before building anything: a failure here must not turn into a crash, banner,
        // crash loop
        offeredThisRun = true;
        CN.callSerially(() -> {
            try {
                showBanner();
            } catch (RuntimeException e) {
                Log.e(e);
            }
        });
    }

    /// The banner on screen, or null.
    ///
    /// #### Returns
    ///
    /// the banner
    public static Container getBanner() {
        return shown;
    }

    /// Builds the consent banner: what is sent, and two choices. Not shown.
    ///
    /// #### Returns
    ///
    /// the banner
    public static Container buildBanner() {
        Container banner = new Container(new BorderLayout(), "StatusBar");
        banner.setName(BANNER);
        SpanLabel text = new SpanLabel("Something went wrong and Quantum Office kept going. Send crash "
                + "reports to Codename One? They hold the error's stack trace, the app and system "
                + "versions and the platform, never what is in your documents.", "StatusText");
        // the icon takes the text's style: SpanLabel's own "icon" UIID is the default
        // theme's opaque white, a light square on a dark status bar
        text.setIconUIID("StatusText");
        text.setMaterialIcon(FontImage.MATERIAL_BUG_REPORT);
        Button send = new Button("Send reports", "ToolLabel");
        send.setName(BANNER + ".send");
        send.addActionListener(e -> choose(true));
        Button later = new Button("Not now", "ToolLabel");
        later.setName(BANNER + ".later");
        later.addActionListener(e -> choose(false));
        banner.add(BorderLayout.CENTER, text);
        if (com.codenameone.office.ui.HomeScreen.isNarrow()) {
            // a phone: the buttons under the text, at its trailing edge; beside it they left
            // the sentence a few words wide and the banner half the screen tall
            Container buttons = new Container(new com.codename1.ui.layouts.FlowLayout(Component.RIGHT));
            buttons.add(later);
            buttons.add(send);
            banner.add(BorderLayout.SOUTH, buttons);
        } else {
            banner.add(BorderLayout.EAST, BoxLayout.encloseXCenter(send, later));
        }
        return banner;
    }

    static void showBanner() {
        Container banner = buildBanner();
        shown = banner;
        if (slot != null && slot.set(banner)) { //NOPMD NonThreadSafeSingleton - EDT only, not a singleton
            inSlot = true;
            return;
        }
        // no editor open: the foot of the window, over the file list, blocking nothing else
        Form f = CN.getCurrentForm();
        if (f == null) {
            shown = null;
            return;
        }
        // in the window's own layout where its foot is free, so what was at the bottom (the
        // sidebar's Settings) moves up instead of going under the banner; a layer otherwise
        Container cp = f.getContentPane();
        if (cp.getLayout() instanceof BorderLayout && ((BorderLayout) cp.getLayout()).getSouth() == null) {
            cp.add(BorderLayout.SOUTH, banner);
        } else {
            Container pane = f.getLayeredPane(CrashReports.class, true);
            pane.setLayout(new BorderLayout());
            pane.add(BorderLayout.SOUTH, banner);
        }
        f.revalidate();
    }

    static void hideBanner() {
        Container b = shown;
        shown = null;
        if (b == null) {
            return;
        }
        Form f = b.getComponentForm();
        if (inSlot) {
            slot.set(null);
        } else if (b.getParent() != null) {
            b.remove();
        }
        inSlot = false;
        if (f != null) {
            f.revalidate();
        }
    }

    /// Forgets this run's offer, as a new start of the app does; for tests.
    public static void forgetRunForTesting() {
        offeredThisRun = false;
    }

    /// Forgets the choice and this run's offer; for tests.
    public static void resetForTesting() {
        Preferences.delete(DECIDED_KEY);
        offeredThisRun = false;
        hideBanner();
    }
}
