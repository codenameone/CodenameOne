/*
 * Copyright (c) 2026, Codename One and/or its affiliates.
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to
 * deal in the Software without restriction, including without limitation the
 * rights to use, copy, modify, merge, publish, distribute, sublicense, and/or
 * sell copies of the Software, and to permit persons to whom the Software is
 * furnished to do so.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING
 * FROM, OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS
 * IN THE SOFTWARE.
 */
package com.codenameone.examples.lingo.ai;

import com.codename1.ai.LlmClient;
import com.codename1.ai.LocalLlmClient;
import com.codename1.ai.SystemLlmClient;
import com.codename1.ai.SystemLlmFeature;
import com.codename1.ai.inference.ModelCache;
import com.codename1.io.FileSystemStorage;
import com.codename1.io.Preferences;
import com.codename1.io.wifi.WiFi;
import com.codename1.util.AsyncResource;
import com.codenameone.examples.lingo.Prefs;

/// Which conversation partner this device uses, best first:
///
/// 1. **The operating system's model** -- Apple Intelligence on iOS and
///    macOS, Gemini Nano on Android -- when the device has one ready.
///    Private, free, nothing to download.
/// 2. **A model the app downloads** -- Qwen2.5 0.5B Instruct, 470 MB --
///    run on the device with llama.cpp. Private once downloaded, and the
///    learner chooses when to fetch it.
/// 3. **The cloud model**, through the server -- only if the learner turned
///    it on in Settings, since what they say then leaves the phone.
/// 4. **A scripted partner**, which always works.
///
/// [#choose] is that order and nothing else, so a test covers it without a
/// device.
public final class Tutors {
    public static final String SYSTEM = "system";
    public static final String LOCAL = "local";
    public static final String CLOUD = "cloud";
    public static final String SCRIPTED = "scripted";

    /// The model the app downloads. Pinned by digest: iOS refuses an
    /// unpinned download, and nobody should run a model that is not the
    /// one the app was tested with.
    public static final String MODEL_URL = "https://huggingface.co/Qwen/Qwen2.5-0.5B-Instruct-GGUF"
            + "/resolve/main/qwen2.5-0.5b-instruct-q4_k_m.gguf";
    public static final String MODEL_SHA256 =
            "74a4da8c9fdbcd15bd1f6d01d621410d31c6fc00986f5eb687824e7b93d7a9db";
    public static final long MODEL_BYTES = 491400032L;
    static final String MODEL_KEY = "lingo-tutor-qwen2.5-0.5b-q4km";
    private static final String MODEL_PATH = "lingoTutorModelPath";

    private static TutorEngine engine;
    /// The server said it has no cloud model; asked again next launch.
    private static boolean cloudMissing;
    private static AsyncResource<?> downloading;

    private Tutors() {
    }

    /// The partner to use, from what this device has.
    public static String choose(boolean systemReady, boolean localSupported,
            boolean modelDownloaded, boolean cloudAllowed) {
        if (systemReady) {
            return SYSTEM;
        }
        if (localSupported && modelDownloaded) {
            return LOCAL;
        }
        if (cloudAllowed) {
            return CLOUD;
        }
        return SCRIPTED;
    }

    /// The partner, chosen now.
    public static TutorEngine engine() {
        String kind = choose(systemReady(), LocalLlmClient.isSupported(), modelPath() != null,
                Prefs.cloudTutor() && !cloudMissing);
        if (engine != null && engine.kind().equals(kind)) {
            return engine;
        }
        if (SYSTEM.equals(kind)) {
            engine = new LlmTutor(LlmClient.system(), SYSTEM);
        } else if (LOCAL.equals(kind)) {
            engine = new LlmTutor(LlmClient.local(modelPath()).setContextSize(2048), LOCAL);
        } else if (CLOUD.equals(kind)) {
            engine = new CloudTutor();
        } else {
            engine = new ScriptedTutor();
        }
        return engine;
    }

    /// Who is answering, in words, for the conversation screen.
    public static String describe(String kind) {
        if (SYSTEM.equals(kind)) {
            return "On-device AI";
        }
        if (LOCAL.equals(kind)) {
            return "Downloaded AI, on this phone";
        }
        if (CLOUD.equals(kind)) {
            return "Cloud AI";
        }
        return "Practice partner";
    }

    static boolean systemReady() {
        try {
            return SystemLlmClient.getStatus(SystemLlmFeature.CHAT).isAvailable();
        } catch (RuntimeException unavailable) {
            return false;
        }
    }

    /// Whether offering the download makes sense: the device can run it and
    /// has no better model of its own.
    public static boolean canDownload() {
        return LocalLlmClient.isSupported() && !systemReady() && modelPath() == null;
    }

    public static boolean downloading() {
        return downloading != null;
    }

    /// Where the downloaded model is, or null when it is not.
    static String modelPath() {
        String path = Preferences.get(MODEL_PATH, (String) null);
        if (path == null || !FileSystemStorage.getInstance().exists(path)) {
            return null;
        }
        return path;
    }

    /// Whether the device is on Wi-Fi as far as it will say: true when it
    /// cannot tell, and the download screen asks instead.
    public static boolean onWifiOrUnknown() {
        if (!WiFi.isInfoSupported()) {
            return true;
        }
        String ssid = WiFi.getCurrentSSID();
        return ssid != null && ssid.length() > 0;
    }

    /// Fetches the model. `done` runs on the EDT with true once it is in
    /// place, false when the download failed.
    public static void download(final com.codename1.util.SuccessCallback<Boolean> done) {
        if (downloading != null) {
            return;
        }
        downloading = ModelCache.fetch(MODEL_URL, MODEL_KEY, MODEL_SHA256).ready(source -> {
            downloading = null;
            Preferences.set(MODEL_PATH, source.getPath());
            engine = null; // NOPMD LateCallback - chosen anew at the next use, with the model there
            com.codenameone.examples.lingo.Telemetry.modelDownloaded(true);
            done.onSucess(Boolean.TRUE);
        }).except(error -> {
            downloading = null;
            com.codenameone.examples.lingo.Telemetry.modelDownloaded(false);
            done.onSucess(Boolean.FALSE);
        });
    }

    /// Deletes the downloaded model, to give the space back.
    public static void forgetModel() {
        String path = modelPath();
        if (path != null) {
            FileSystemStorage.getInstance().delete(path);
        }
        Preferences.delete(MODEL_PATH);
        engine = null;
    }

    static void cloudUnavailable() {
        cloudMissing = true;
        engine = null;
    }
}
