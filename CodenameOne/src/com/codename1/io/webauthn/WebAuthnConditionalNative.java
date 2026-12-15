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
package com.codename1.io.webauthn;

/// Optional extension of [WebAuthnNative] for a provider that can offer passkeys in the platform's
/// autofill suggestions -- the W3C `mediation: "conditional"` request.
///
/// A conditional request shows no sheet. It waits while the user types, and the platform lists
/// the passkeys for the relying party beside saved passwords when a field hinted
/// `com.codename1.ui.AutofillHint#withPasskeys(String)` is being edited; choosing one completes
/// the request. It is a separate interface, checked with `instanceof`, so a provider written
/// against [WebAuthnNative] alone keeps compiling.
public interface WebAuthnConditionalNative extends WebAuthnNative {

    /// True when this device can offer passkeys in autofill suggestions.
    ///
    /// #### Returns
    ///
    /// true when [#getPasskeyConditional(int, String)] can be called
    boolean isConditionalSupported();

    /// Runs a conditional `navigator.credentials.get()` request. Blocks until the user chooses a
    /// passkey from the suggestions, or until [#cancelConditional(int)] is called with the same id.
    ///
    /// Ids grow with every request. The provider must answer null at once, without starting a
    /// native request, when this id was already cancelled (the cancel can arrive before the
    /// request is installed) or when a request with a larger id has already started (a delayed
    /// worker must not replace a newer request).
    ///
    /// #### Parameters
    ///
    /// - `requestId`: identifies this request to [#cancelConditional(int)]
    /// - `requestOptionsJson`: a PublicKeyCredentialRequestOptionsJSON document
    ///
    /// #### Returns
    ///
    /// an AuthenticationResponseJSON string, or null when the request was cancelled
    ///
    /// #### Throws
    ///
    /// - `WebAuthnException`: when the request failed
    String getPasskeyConditional(int requestId, String requestOptionsJson) throws WebAuthnException;

    /// Ends the pending conditional request when its id is this one or smaller, which then answers
    /// null, and makes a request with this id or a smaller one that has not started yet answer null
    /// without starting. Never ends a request with a larger id. Called from any thread.
    ///
    /// #### Parameters
    ///
    /// - `requestId`: the id given to [#getPasskeyConditional(int, String)]
    void cancelConditional(int requestId);
}
