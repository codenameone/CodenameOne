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

public class RestoreCredentialsSnippets {

    private static final String SERVER = "https://api.example.com";

    public void init() {
        // tag::restore-credentials-server[]
        RestoreCredentials.setServer(RestoreCredentials.backend("https://api.example.com"));
        // end::restore-credentials-server[]
    }

    public void start() {
        // tag::restore-credentials-restore[]
        RestoreCredentials.restore().ready(signedIn -> {
            if (signedIn) {
                showHome();
            } else {
                showSignIn();
            }
        });
        // end::restore-credentials-restore[]
    }

    public void signInAndOut() {
        // tag::restore-credentials-sign-in-out[]
        // After your own sign-in succeeds:
        RestoreCredentials.signedIn();
        // When the user signs out:
        RestoreCredentials.signedOut();
        // end::restore-credentials-sign-in-out[]
    }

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

            public boolean signIn(String authenticationResponseJson) {
                return Rest.post(SERVER + "/restore").jsonContent()
                        .body(authenticationResponseJson).getAsString().getResponseCode() == 200;
            }
        });
        // end::restore-credentials-own-server[]
    }

    private void showHome() {
    }

    private void showSignIn() {
    }
}
