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
package com.codenameone.developerguide.snippets;

import com.codename1.io.rest.Response;
import com.codename1.io.rest.Rest;
import com.codename1.io.webauthn.PublicKeyCredential;
import com.codename1.io.webauthn.PublicKeyCredentialRequestOptions;
import com.codename1.io.webauthn.WebAuthnClient;
import com.codename1.ui.AutofillHint;
import com.codename1.ui.Button;
import com.codename1.ui.Display;
import com.codename1.ui.Form;
import com.codename1.ui.TextArea;
import com.codename1.ui.TextField;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.util.AsyncResource;

import java.util.Map;

public class AutofillSnippets {

    // tag::autofill-sign-in[]
    public Form signInForm() {
        Form form = new Form("Sign in", BoxLayout.y());
        TextField user = new TextField("", "Email");
        user.setConstraint(TextArea.EMAILADDR);
        user.setAutofillHint(AutofillHint.USERNAME);
        TextField password = new TextField("", "Password");
        password.setConstraint(TextArea.PASSWORD);
        password.setAutofillHint(AutofillHint.CURRENT_PASSWORD);
        Button signIn = new Button("Sign in");
        signIn.addActionListener(e -> {
            Response<Map> r = Rest.post("https://api.example.com/login")
                    .jsonContent()
                    .body("{\"user\":\"" + user.getText() + "\",\"password\":\"" + password.getText() + "\"}")
                    .getAsJsonMap();
            if (r.getResponseCode() == 200) {
                // The server accepted the pair: let the password manager save it.
                Display.getInstance().commitAutofill();
                new Form("Home", BoxLayout.y()).show();
            }
        });
        form.addAll(user, password, signIn);
        return form;
    }
    // end::autofill-sign-in[]

    // tag::autofill-sign-up[]
    public Form signUpForm() {
        Form form = new Form("Create account", BoxLayout.y());
        TextField user = new TextField("", "Email");
        user.setAutofillHint(AutofillHint.USERNAME);
        TextField password = new TextField("", "Password");
        password.setConstraint(TextArea.PASSWORD);
        // Offers a generated strong password where the platform has one.
        password.setAutofillHint(AutofillHint.NEW_PASSWORD);
        TextField postal = new TextField("", "Postal code");
        postal.setAutofillHint(AutofillHint.POSTAL_CODE);
        form.addAll(user, password, postal);
        return form;
    }
    // end::autofill-sign-up[]

    // tag::autofill-passkeys[]
    private AsyncResource<PublicKeyCredential> pendingPasskey;

    public void offerPasskeys(TextField user) {
        // The username field lists passkeys beside saved passwords.
        user.setAutofillHint(AutofillHint.withPasskeys(AutofillHint.USERNAME));
        if (!WebAuthnClient.isConditionalSupported()) {
            return; // keep a "Sign in with a passkey" button that calls get()
        }
        Response<String> r = Rest.post("https://api.example.com/passkey/sign-in/options").getAsString();
        PublicKeyCredentialRequestOptions options =
                PublicKeyCredentialRequestOptions.fromJson(r.getResponseData());
        pendingPasskey = WebAuthnClient.getInstance().getConditional(options);
        pendingPasskey.ready(credential -> {
            Rest.post("https://api.example.com/passkey/sign-in/verify").jsonContent()
                    .body(credential.toJson()).getAsJsonMap();
            new Form("Home", BoxLayout.y()).show();
        });
    }

    // Call when the sign-in form is left: it ends the pending request.
    public void leaveSignIn() {
        if (pendingPasskey != null) {
            pendingPasskey.cancel(false);
            pendingPasskey = null;
        }
    }
    // end::autofill-passkeys[]
}
