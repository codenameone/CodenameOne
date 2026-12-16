/*
 * Copyright (c) 2012-2026, Codename One and/or its affiliates. All rights reserved.
 * DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
 *
 * This code is free software; you can redistribute it and/or modify it
 * under the terms of the GNU General Public License version 2 only, as
 * published by the Free Software Foundation. Codename One designates this
 * particular file as subject to the "Classpath" exception as provided
 * by Oracle in the LICENSE file that accompanied this code.
 *
 * This code is distributed in the hope that it will be useful, but WITHOUT
 * ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or
 * FITNESS FOR A PARTICULAR PURPOSE. See the GNU General Public License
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
package com.codename1.io.webauthn;

/// Service-provider interface for restore keys, the hidden WebAuthn
/// credentials Android carries to a new device through backup or device
/// transfer (Credential Manager's Restore Credentials API).
///
/// A port's [WebAuthnNative] implements this as well when the platform has
/// restore keys; [RestoreCredentials] finds it by an `instanceof` test on the
/// registered provider, so existing [WebAuthnNative] implementations keep
/// compiling. Every method is blocking and is called off the EDT.
public interface RestoreCredentialsNative {

    /// `true` when restore keys can be created and read on this device:
    /// Android 9 or later with a recent Google Play services.
    boolean isRestoreSupported();

    /// Creates the restore key, replacing any the app already has.
    ///
    /// #### Parameters
    ///
    /// - `creationOptionsJson`: PublicKeyCredentialCreationOptionsJSON from the server
    /// - `cloudBackup`: whether the key may travel through cloud backup as
    ///   well as a device-to-device transfer
    ///
    /// #### Returns
    ///
    /// the RegistrationResponseJSON to send to the server
    String createRestoreKey(String creationOptionsJson, boolean cloudBackup)
            throws WebAuthnException;

    /// Signs the server's challenge with the restore key, without any UI.
    ///
    /// #### Parameters
    ///
    /// - `requestOptionsJson`: PublicKeyCredentialRequestOptionsJSON from the server
    ///
    /// #### Returns
    ///
    /// the AuthenticationResponseJSON, or null when the device has no restore key
    String getRestoreKey(String requestOptionsJson) throws WebAuthnException;

    /// Deletes the restore key, so a signed-out user is not signed back in on
    /// the next device.
    void clearRestoreKey() throws WebAuthnException;

    /// Whether this installation already created its restore key. Kept where
    /// backup does not copy it, so a restored app creates one of its own.
    boolean isRestoreKeyRecorded();

    /// Records, or forgets, that this installation created its restore key.
    ///
    /// #### Parameters
    ///
    /// - `recorded`: true once the key is created, false when it is cleared
    void setRestoreKeyRecorded(boolean recorded);
}
