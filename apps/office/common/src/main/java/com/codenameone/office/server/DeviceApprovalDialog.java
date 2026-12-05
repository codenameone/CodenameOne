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
package com.codenameone.office.server;

import com.codename1.ui.Command;
import com.codename1.ui.Dialog;
import com.codename1.ui.TextField;

import java.io.IOException;

/// The account-device prompts after sign-in: a new device shows its code and
/// waits (or takes the recovery key), a trusted one is asked to approve a device
/// that waits, and the account's first device shows the recovery key once.
public final class DeviceApprovalDialog {
    private DeviceApprovalDialog() {
    }

    /// Runs the prompts [ServerStorageProvider#deviceSetup()] calls for.
    public static void afterSignIn(ServerStorageProvider p) throws IOException {
        int state = p.deviceSetup();
        if (state == ServerStorageProvider.DEVICE_FIRST) {
            Dialog.show("Recovery key", "Write this key down and keep it somewhere safe. It approves a new "
                    + "device when you have lost all of yours, and it is shown only now:\n\n"
                    + p.createRecoveryKey(), "I saved it", null);
        } else if (state == ServerStorageProvider.DEVICE_WAITING) {
            waitForApproval(p);
        } else if (state == ServerStorageProvider.DEVICE_TRUSTED) {
            promptApprove(p);
        }
    }

    /// Asks the user to approve a device of their account that waits for it,
    /// after comparing the code the new device shows. Returns true when one was
    /// approved; false when none waits or the user declined.
    public static boolean promptApprove(ServerStorageProvider p) throws IOException {
        String code = p.pendingDeviceCode();
        if (code == null) {
            return false;
        }
        if (!Dialog.show("Approve new device", "A new device signed in to your account. Approve it only if it "
                + "shows this code:\n\n" + code + "\n\nAn approved device can open your encrypted documents.",
                "Approve", "Not mine")) {
            return false;
        }
        return p.approvePendingDevice(code);
    }

    private static void waitForApproval(ServerStorageProvider p) throws IOException {
        while (true) {
            Command done = new Command("Done");
            Command recovery = new Command("Use recovery key");
            Command picked = Dialog.show("Approve this device", "Open Office on a device already signed in to "
                    + "your account and approve this one. It shows this code:\n\n" + p.ownApprovalCode(),
                    done, recovery);
            if (picked != recovery) { //NOPMD CompareObjectsWithEquals - the dialog answers with the command instance
                return;
            }
            TextField key = new TextField("", "Recovery key", 40, TextField.ANY);
            if ("Approve".equals(Dialog.show("Use recovery key", key, new Command("Approve"), new Command("Cancel"))
                    .getCommandName()) && p.useRecoveryKey(key.getText())) {
                return;
            }
        }
    }
}
