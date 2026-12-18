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

    /// Whether `url` names this device itself, where a model the person runs answers
    /// and nothing leaves the machine.
    ///
    /// #### Parameters
    ///
    /// - `url`: an endpoint
    ///
    /// #### Returns
    ///
    /// true for a loopback address
    static boolean onThisDevice(String url) {
        if (url == null) {
            return false;
        }
        int at = url.indexOf("://");
        String rest = at < 0 ? url : url.substring(at + 3);
        int end = rest.length();
        for (int i = 0; i < rest.length(); i++) {
            char c = rest.charAt(i);
            if (c == '/' || c == '?' || c == '#') {
                end = i;
                break;
            }
        }
        String authority = rest.substring(0, end);
        // "localhost:1@elsewhere.example" connects to elsewhere: what follows the last
        // at sign is the host
        authority = authority.substring(authority.lastIndexOf('@') + 1);
        String host = authority;
        if (authority.startsWith("[")) {
            int close = authority.indexOf(']');
            if (close < 0) {
                return false;
            }
            host = authority.substring(0, close + 1);
            String port = authority.substring(close + 1);
            if (port.length() > 0 && !port.startsWith(":")) {
                return false;
            }
        } else if (authority.indexOf(':') >= 0) {
            host = authority.substring(0, authority.indexOf(':'));
        }
        if ("localhost".equalsIgnoreCase(host) || "[::1]".equals(host)) {
            return true;
        }
        // 127.x.x.x, all four parts numbers: "127.example.com" is somebody's server
        int parts = 0;
        int digits = 0;
        for (int i = 0; i <= host.length(); i++) {
            char c = i < host.length() ? host.charAt(i) : '.';
            if (c == '.') {
                if (digits == 0 || digits > 3) {
                    return false;
                }
                parts++;
                digits = 0;
            } else if (c >= '0' && c <= '9') {
                digits++;
            } else {
                return false;
            }
        }
        return parts == 4 && host.startsWith("127.");
    }

    /// Whether the chosen model is a service somewhere else that the person has not yet
    /// agreed to send their text to. A model on the device needs no agreement: nothing
    /// leaves it.
    ///
    /// #### Returns
    ///
    /// true until [#ensureConsent()] was answered with yes for this endpoint
    public static boolean needsConsent() {
        if (clientOverride != null || !ENDPOINT.equals(getKind())) {
            return false;
        }
        String url = getEndpointUrl();
        return !onThisDevice(url) && !url.equals(Preferences.get(P + "consentFor", ""));
    }

    /// What the person agrees to before anything is sent to an AI service.
    ///
    /// #### Parameters
    ///
    /// - `url`: the service's address
    ///
    /// #### Returns
    ///
    /// the text
    static String consentText(String url) {
        return "You chose the AI service at " + url + ". When you use the assistant, what you ask and the "
                + "parts of your documents it reads to answer are sent to that service, which handles them "
                + "under its own terms. Nothing is sent before you ask, and a model on this device sends "
                + "nothing at all. Do you agree to send this data to the AI service?";
    }

    /// Asks for consent to send data to the chosen AI service, once per service. Call on
    /// the EDT before a request; a model on the device passes without a question.
    ///
    /// #### Returns
    ///
    /// true when the request may be sent
    public static boolean ensureConsent() {
        if (!needsConsent()) {
            return true;
        }
        String url = getEndpointUrl();
        if (!com.codenameone.office.commands.Ask.confirm("Consent to send data to an AI service",
                consentText(url), "I agree")) {
            return false;
        }
        Preferences.set(P + "consentFor", url);
        DocumentAsk.install();
        return true;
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
        // no client for a service the person has not agreed to send their text to, so
        // that no caller can send before the question was asked
        if (needsConsent()) {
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
