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

import com.codename1.io.rest.Rest;
import com.codename1.io.webauthn.RestoreCredentials;
import com.codename1.system.Lifecycle;
import com.codename1.ui.Button;
import com.codename1.ui.Form;
import com.codename1.ui.Label;
import com.codename1.ui.layouts.BoxLayout;

public class RestoreCredentialsSnippets {

    private static final String SERVER = "https://api.example.com";

    // tag::restore-credentials-lifecycle[]
    public static class NotesApp extends Lifecycle {
        @Override
        public void init(Object context) {
            super.init(context);
            // Once, before anything signs in or restores.
            RestoreCredentials.setServer(RestoreCredentials.backend("https://api.example.com"));
        }

        @Override
        public void runApp() {
            // start() must not wait, so show something neutral first.
            Form loading = new Form("Notes", BoxLayout.y());
            loading.add(new Label("Loading..."));
            loading.show();
        }

        @Override
        protected void onReady(boolean firstLaunch) {
            if (!firstLaunch) {
                return;
            }
            // Blocking is allowed in onReady. A local flag would not do here:
            // Android's backup copies it to the new device.
            if (Rest.get(SERVER + "/api/me").getAsJsonMap().getResponseCode() == 200) {
                showNotes();
                return;
            }
            // A new device: sign the user in from the old device's restore key.
            // restore() answers false, never an error, when it cannot.
            RestoreCredentials.restore().ready(restored -> {
                if (restored) {
                    showNotes();
                } else {
                    showSignIn();
                }
            });
        }

        void showSignIn() {
            Form f = new Form("Sign in", BoxLayout.y());
            Button signIn = new Button("Sign in");
            signIn.addActionListener(e -> {
                // ... your own sign-in, and when it succeeds:
                RestoreCredentials.signedIn();
                showNotes();
            });
            f.add(signIn);
            f.show();
        }

        void showNotes() {
            Form f = new Form("Notes", BoxLayout.y());
            Button signOut = new Button("Sign out");
            signOut.addActionListener(e -> {
                RestoreCredentials.signedOut();
                showSignIn();
            });
            f.add(signOut);
            f.show();
        }
    }
    // end::restore-credentials-lifecycle[]

    public void ownServer() {
        // tag::restore-credentials-own-server[]
        RestoreCredentials.setServer(new RestoreCredentials.Server() {
            public String creationOptions() {
                return Rest.post(SERVER + "/restore-key/options").getAsString().getResponseData();
            }

            public void register(String registrationResponseJson) {
                Rest.post(SERVER + "/restore-key").jsonContent()
                        .body(registrationResponseJson).getAsString();
            }

            public String requestOptions() {
                return Rest.post(SERVER + "/restore/options").getAsString().getResponseData();
            }

            public void revoke(String credentialId) {
                Rest.delete(SERVER + "/restore-key/" + credentialId).getAsString();
            }

            public boolean signIn(String authenticationResponseJson) {
                return Rest.post(SERVER + "/restore").jsonContent()
                        .body(authenticationResponseJson).getAsString().getResponseCode() == 200;
            }
        });
        // end::restore-credentials-own-server[]
    }

}
