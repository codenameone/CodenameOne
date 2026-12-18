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
package com.codenameone.office.ai;

import com.codename1.ai.LlmClient;
import com.codename1.ai.ModelManager;
import com.codename1.ai.SystemLlmClient;
import com.codename1.io.Preferences;
import com.codename1.security.SecureStorage;
import com.codenameone.office.server.OrgPolicy;

/// Which model the assistant talks to, kept in `Preferences`. Nothing leaves the device
/// unless the user picks an endpoint: the default is the operating system's own model
/// where there is one, then a model downloaded through `ModelManager`.
public final class AiSettings {
    /// The operating system's model.
    public static final String SYSTEM = "system";
    /// A model file downloaded to the device.
    public static final String DOWNLOADED = "downloaded";
    /// An OpenAI-compatible endpoint: Ollama, llama.cpp's server, vLLM, or a hosted API.
    public static final String ENDPOINT = "endpoint";
    private static final String KEY_ACCOUNT = "office.ai.endpointKey";
    private static String key;

    private static final String P = "office.ai.";

    private AiSettings() {
    }

    /// The chosen kind: `SYSTEM`, `DOWNLOADED` or `ENDPOINT`.
    ///
    /// #### Returns
    ///
    /// the kind
    public static String getKind() {
        return Preferences.get(P + "kind", SystemLlmClient.isSupported() ? SYSTEM : DOWNLOADED);
    }

    /// Chooses the operating system's model.
    public static void useSystem() {
        Preferences.set(P + "kind", SYSTEM);
    }

    /// Chooses a downloaded model.
    ///
    /// #### Parameters
    ///
    /// - `modelId`: its `ModelManager` id
    public static void useDownloaded(String modelId) {
        Preferences.set(P + "kind", DOWNLOADED);
        Preferences.set(P + "model", modelId);
    }

    /// Chooses an endpoint.
    ///
    /// #### Parameters
    ///
    /// - `baseUrl`: such as `http://localhost:11434/v1`
    /// - `apiKey`: the key, or empty
    /// - `model`: the model name the endpoint serves
    public static void useEndpoint(String baseUrl, String apiKey, String model) {
        Preferences.set(P + "kind", ENDPOINT);
        Preferences.set(P + "url", baseUrl);
        // The key is a credential, so it goes where the cloud and server tokens go and
        // never into preferences, which are a plain file that device backups copy. A
        // platform with no secure storage keeps it for this run only.
        key = apiKey == null ? "" : apiKey;
        if (key.length() == 0) {
            SecureStorage.getInstance().remove(KEY_ACCOUNT);
        } else {
            SecureStorage.getInstance().set(KEY_ACCOUNT, key);
        }
        Preferences.delete(P + "key");
        Preferences.set(P + "endpointModel", model);
    }

    /// The endpoint's key, read from secure storage once and kept for the run.
    ///
    /// #### Returns
    ///
    /// the key, empty when there is none
    static String endpointKey() {
        if (key == null) { //NOPMD NonThreadSafeSingleton - EDT only
            String stored = SecureStorage.getInstance().get(KEY_ACCOUNT);
            key = stored == null ? "" : stored;
        }
        return key;
    }

    /// The endpoint's base URL.
    ///
    /// #### Returns
    ///
    /// the URL, Ollama's local default when unset
    public static String getEndpointUrl() {
        return Preferences.get(P + "url", "http://localhost:11434/v1");
    }

    /// The endpoint's model name.
    ///
    /// #### Returns
    ///
    /// the model name
    public static String getEndpointModel() {
        return Preferences.get(P + "endpointModel", "llama3.2");
    }

    /// The downloaded model in use.
    ///
    /// #### Returns
    ///
    /// its id, or null
    public static String getDownloadedModel() {
        return Preferences.get(P + "model", null);
    }

    private static LlmClient clientOverride;

    /// Replaces the chosen model with a client of the caller's, as a test does with a fake.
    ///
    /// #### Parameters
    ///
    /// - `client`: the client every caller of `client()` gets, or null for the chosen model
    public static void setClientOverride(LlmClient client) {
        clientOverride = client;
    }

    /// Why the organization policy refuses the chosen model, or null.
    public static String policyRefusal() {
        return OrgPolicy.aiRefusal(getKind(), getEndpointUrl());
    }

    /// A client for the chosen model, or null when the organization policy
    /// refuses it ([#policyRefusal()] says why).
    ///
    /// #### Returns
    ///
    /// the client, or null when the choice cannot run here (no system model, or the
    /// chosen download is not on the device)
    public static LlmClient client() {
        if (clientOverride != null) {
            return clientOverride;
        }
        String kind = getKind();
        if (OrgPolicy.aiRefusal(kind, getEndpointUrl()) != null) {
            return null;
        }
        if (SYSTEM.equals(kind)) {
            return SystemLlmClient.isSupported() ? LlmClient.system() : null;
        }
        if (ENDPOINT.equals(kind)) {
            String key = endpointKey();
            return LlmClient.localOpenAiCompatible(getEndpointUrl(), key.length() == 0 ? null : key, getEndpointModel());
        }
        String id = getDownloadedModel();
        ModelManager mm = ModelManager.getDefault();
        if (id == null || !mm.isInstalled(id)) {
            return null;
        }
        return mm.createClient(id);
    }
}
