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

import com.codename1.security.Biometrics;
import com.codename1.util.AsyncResource;
import com.codenameone.office.commands.Ask;
import com.codenameone.office.model.OfficeFile;

/// The check in front of a document in privacy mode: it opens only after the person
/// at the device proved who they are with a fingerprint or a face.
///
/// The setting is in the file and is kept by this application; it is not what keeps
/// the bytes secret. A file somebody can copy is protected by its password or by
/// end-to-end encryption, and privacy mode is the second lock on top: the device is
/// unlocked and the application is open, and the document still asks who is there.
public final class IdentityGate {
    /// The device's answer to "is this its owner?".
    public interface Prover {
        /// Whether the device can ask at all.
        ///
        /// #### Returns
        ///
        /// true when a fingerprint or a face is set up
        boolean canAsk();

        /// Asks, and waits for the answer.
        ///
        /// #### Parameters
        ///
        /// - `reason`: what the person is told
        ///
        /// #### Returns
        ///
        /// true when they are who the device knows
        boolean ask(String reason);
    }

    private static Prover prover = new Prover() {
        @Override
        public boolean canAsk() {
            return Biometrics.getInstance().canAuthenticate();
        }

        @Override
        public boolean ask(String reason) {
            AsyncResource<Boolean> r = Biometrics.getInstance().authenticate(reason);
            try {
                Boolean ok = r.get();
                return ok != null && ok.booleanValue();
            } catch (RuntimeException refused) {
                // cancelled, failed or locked out: every one of them is "not confirmed"
                return false;
            }
        }
    };

    private IdentityGate() {
    }

    /// Replaces the device's check, for a test.
    ///
    /// #### Parameters
    ///
    /// - `p`: the check to use
    ///
    /// #### Returns
    ///
    /// the one it replaced
    public static Prover setProver(Prover p) {
        Prover old = prover;
        prover = p;
        return old;
    }

    /// Whether this device can confirm who is using it.
    ///
    /// #### Returns
    ///
    /// true when a fingerprint or a face is set up
    public static boolean available() {
        return prover.canAsk();
    }

    /// Lets a document through, asking first when it is in privacy mode. A device that
    /// cannot ask does not open such a document, and says why.
    ///
    /// #### Parameters
    ///
    /// - `file`: the document about to open
    ///
    /// #### Returns
    ///
    /// true when it may open
    public static boolean pass(OfficeFile file) {
        if (file == null || !file.isConfirmIdentity()) {
            return true;
        }
        String title = file.getTitle() == null || file.getTitle().length() == 0 ? "This document" : file.getTitle();
        if (!prover.canAsk()) {
            Ask.tell("Privacy mode", title + " opens only after a fingerprint or face confirmation, and this "
                    + "device has none set up. Set one up in the device's settings, or open it on a device "
                    + "that has one.");
            return false;
        }
        if (prover.ask("Confirm it is you to open " + title)) {
            return true;
        }
        Ask.tell("Privacy mode", title + " stays closed: it was not confirmed that it is you.");
        return false;
    }

    /// Turns privacy mode on or off for a document. Turning it on needs a device that
    /// can ask, so that nobody locks a document they then cannot open; turning it off
    /// asks first, like opening does.
    ///
    /// #### Parameters
    ///
    /// - `file`: the document
    /// - `on`: the new setting
    ///
    /// #### Returns
    ///
    /// an error for the person, or null when the setting changed
    public static String set(OfficeFile file, boolean on) {
        if (file.isConfirmIdentity() == on) {
            return null;
        }
        if (!prover.canAsk()) {
            return "This device has no fingerprint or face set up, so it could not open the document again.";
        }
        if (!prover.ask(on ? "Confirm it is you to turn privacy mode on" : "Confirm it is you to turn privacy mode off")) {
            return "It was not confirmed that it is you. Nothing changed.";
        }
        file.setConfirmIdentity(on);
        return null;
    }
}
