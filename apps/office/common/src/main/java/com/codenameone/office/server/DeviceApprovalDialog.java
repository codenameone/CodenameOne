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

import com.codename1.ui.Dialog;
import com.codenameone.office.e2ee.AccountChain;
import com.codenameone.office.e2ee.E2eeClient;
import com.codenameone.office.e2ee.MemberKeys;
import com.codenameone.office.e2ee.RecoveryKey;

import java.io.IOException;

/// The account-device prompts: approving a new device of this account from one
/// that is already trusted, and showing the recovery key once.
public final class DeviceApprovalDialog {
    private DeviceApprovalDialog() {
    }

    /// Asks the user to approve a device of their account that waits for it,
    /// after comparing the code the new device shows. Returns true when one was
    /// approved; false when none waits or the user declined.
    public static boolean promptApprove(E2eeClient client) throws IOException {
        MemberKeys pending = client.pendingDevice();
        if (pending == null) {
            return false;
        }
        String code = AccountChain.approvalCode(pending);
        if (!Dialog.show("Approve new device", "A new device signed in to your account. Approve it only if it "
                + "shows this code:\n\n" + code + "\n\nAn approved device can open your encrypted documents.",
                "Approve", "Not mine")) {
            return false;
        }
        client.approve(pending);
        return true;
    }

    /// Creates the account's recovery key, certifies it from this (root) device,
    /// republishes, and shows the key once. The app never stores it.
    public static void showRecoveryKey(E2eeClient client) throws IOException {
        RecoveryKey key = client.createRecoveryKey();
        Dialog.show("Recovery key", "Write this key down and keep it somewhere safe. It approves a new device "
                + "when you have lost all of yours, and it is shown only now:\n\n" + key.text(), "I saved it", null);
    }
}
