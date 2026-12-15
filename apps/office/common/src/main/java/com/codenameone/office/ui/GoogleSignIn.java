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
package com.codenameone.office.ui;

import com.codename1.components.SpanLabel;
import com.codename1.ui.BrowserComponent;
import com.codename1.ui.Button;
import com.codename1.ui.CN;
import com.codename1.ui.Container;
import com.codename1.ui.Dialog;
import com.codename1.ui.Display;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.FlowLayout;
import com.codenameone.office.storage.GoogleWebSession;

/// The small sheet that signs in to Google: Google's own sign-in page in a browser in the
/// middle of the window, and nothing else of Google's. It closes by itself the moment the
/// sign-in lands back on Drive with a session, and Drive is then listed in the app's own
/// file list. The password goes to Google alone; the app keeps only the browser's cookies,
/// in the browser's persistent profile.
public final class GoogleSignIn {
    // the sheet up, if any (one slot, EDT only)
    private static final Dialog[] SHOWING = new Dialog[1];
    private static long landedAt;

    private GoogleSignIn() {
    }

    /// Whether the sheet is up.
    ///
    /// #### Returns
    ///
    /// true while it shows
    public static boolean isShowing() {
        return SHOWING[0] != null;
    }

    /// Connects Google Drive the first time: through the person's own browser and the
    /// Quantum Office extension on a desktop that can (`ConnectDrive.showBrowser`), where
    /// signing in inside the app is one choice away; elsewhere straight to the sheet.
    ///
    /// #### Parameters
    ///
    /// - `done`: run on the EDT once connected
    public static void connect(final Runnable done) {
        if (ConnectDrive.browserExtensionAvailable()) {
            ConnectDrive.showBrowser(done);
        } else {
            showInApp(done);
        }
    }

    /// Google asked to sign in again. With the browser extension connected, the browser's
    /// session is the one that lapsed, so the person is guided to sign in there; otherwise
    /// the sheet signs in inside the app.
    ///
    /// #### Parameters
    ///
    /// - `done`: run on the EDT after a sign-in
    public static void show(final Runnable done) {
        if (com.codenameone.office.storage.ExtensionTransport.get().isConnected()) {
            ConnectDrive.showBrowserSignIn(done);
        } else {
            showInApp(done);
        }
    }

    /// Shows the sheet; `done` runs once the sign-in completed. Cancel closes it with nothing
    /// done.
    ///
    /// #### Parameters
    ///
    /// - `done`: run on the EDT after a sign-in
    public static void showInApp(final Runnable done) {
        if (SHOWING[0] != null) {
            return;
        }
        // signed in moments ago and Drive still refuses the session: showing the sheet again
        // would land at once and go round forever, so say so and stop
        if (landedAt != 0 && System.currentTimeMillis() - landedAt < 30000) {
            landedAt = 0;
            com.codename1.components.ToastBar.showErrorMessage(
                    "Google Drive did not accept the sign-in. Try again later, or use Drive for desktop.");
            return;
        }
        final Dialog d = new Dialog("Sign in to Google", new BorderLayout());
        d.setName("GoogleSignIn");
        d.setDisposeWhenPointerOutOfBounds(false);
        final BrowserComponent browser = new BrowserComponent();
        browser.setName("GoogleSignIn-browser");
        int w = Math.min(Display.getInstance().getDisplayWidth() - Shell.mm(8), Shell.mm(110));
        int h = Math.min(Display.getInstance().getDisplayHeight() - Shell.mm(30), Shell.mm(130));
        browser.setPreferredW(w);
        browser.setPreferredH(h);
        SpanLabel note = new SpanLabel("Your password goes only to Google. Quantum Office then lists your "
                + "Drive and opens Google Docs, Sheets and Slides in its own editors.", "FieldLabel");
        Button cancel = new Button("Cancel");
        cancel.setName("GoogleSignIn-cancel");
        cancel.addActionListener(e -> close(d));
        Container south = BorderLayout.center(note);
        south.add(BorderLayout.EAST, FlowLayout.encloseRightMiddle(cancel));
        d.add(BorderLayout.CENTER, browser);
        d.add(BorderLayout.SOUTH, south);
        final String origin = GoogleWebSession.origin(GoogleWebSession.drivePage());
        final boolean[] finished = new boolean[1];
        browser.addWebEventListener(BrowserComponent.onLoad, e -> browser.execute(30000, LANDED,
                new Object[]{origin}, v -> {
                    if (!finished[0] && v != null && "true".equals(v.getValue()) && SHOWING[0] == d) { //NOPMD CompareObjectsWithEquals - this sheet
                        finished[0] = true;
                        landedAt = System.currentTimeMillis();
                        close(d);
                        GoogleWebSession.get().signedIn(done);
                    }
                }));
        browser.setURL(GoogleWebSession.signInPage());
        SHOWING[0] = d;
        d.showPacked(BorderLayout.CENTER, false);
    }

    // back on Drive, with the cookie a signed-in Google page carries
    private static final String LANDED = "callback.onSuccess(String(location.origin===${0}"
            + "&&/(^|; )(SAPISID|__Secure-3PAPISID)=/.test(document.cookie||'')))";

    private static void close(Dialog d) {
        if (SHOWING[0] == d) { //NOPMD CompareObjectsWithEquals - this sheet
            SHOWING[0] = null;
        }
        d.dispose();
        CN.callSerially(() -> {
            if (Display.getInstance().getCurrent() != null) {
                Display.getInstance().getCurrent().revalidate();
            }
        });
    }
}
