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
package com.codenameone.examples.lingo.speech;

import com.codename1.media.RecognitionCallback;
import com.codename1.media.RecognitionOptions;
import com.codename1.media.SpeechRecognizer;
import com.codename1.media.TextToSpeech;
import com.codename1.media.TtsOptions;
import com.codename1.ui.CN;

/// The device's voice and ears: text to speech for the model phrase, speech
/// recognition for the learner's answer, both in the lesson's language.
///
/// Both run on the device -- iOS's and Android's own engines -- so a
/// pronunciation drill works offline. Where there is no recognizer (the
/// simulator, some desktops) the lesson offers a keyboard instead, and the
/// tests put their own [Ears] in.
public final class Voice {
    /// What was heard, on the EDT.
    public interface Heard {
        /// Words so far, while the learner is still speaking.
        void partial(String text);

        /// The final transcript, the recognizer's confidence (0 to 1, or
        /// below 0 when it gives none) and its other guesses.
        void heard(String text, float confidence, String[] alternatives);

        /// Nothing was heard, or the recognizer failed.
        void nothing(String why);
    }

    /// Something that listens: the device's recognizer, or a test's.
    public interface Ears {
        boolean available();

        void listen(String languageTag, Heard heard);

        void stop();
    }

    private static Ears ears = new DeviceEars();
    /// Slower than a native speaker by default: this is a model to copy.
    private static float rate = 0.85f;

    private Voice() {
    }

    /// Replaces the recognizer, for a test; null puts the device's back.
    public static void useEars(Ears replacement) {
        ears = replacement == null ? new DeviceEars() : replacement;
    }

    public static boolean canSpeak() {
        return TextToSpeech.isSupported();
    }

    public static boolean canListen() {
        return ears.available();
    }

    /// Says `text` in `languageTag`. `slow` halves the pace again, for the
    /// "say it slowly" button.
    public static void speak(String text, String languageTag, boolean slow) {
        if (!canSpeak() || text == null || text.length() == 0) {
            return;
        }
        TextToSpeech.stop();
        TextToSpeech.speak(text, new TtsOptions().setLanguageTag(languageTag)
                .setRate(slow ? rate * 0.6f : rate));
    }

    public static void listen(String languageTag, Heard heard) {
        TextToSpeech.stop();
        ears.listen(languageTag, heard);
    }

    public static void stop() {
        ears.stop();
        if (canSpeak()) {
            TextToSpeech.stop();
        }
    }

    /// The platform recognizer. Its callbacks may come on any thread; each
    /// is moved to the EDT, and only the first ending is passed on.
    static final class DeviceEars implements Ears {
        @Override
        public boolean available() {
            return SpeechRecognizer.isSupported();
        }

        @Override
        public void listen(String languageTag, final Heard heard) {
            final boolean[] ended = new boolean[1];
            SpeechRecognizer.recognize(new RecognitionOptions().setLanguageTag(languageTag)
                    .setPartialResults(true).setMaxResults(5), new RecognitionCallback() {
                        @Override
                        public void onPartialResult(final String transcript) {
                            CN.callSerially(() -> {
                                if (!ended[0]) {
                                    heard.partial(transcript);
                                }
                            });
                        }

                        @Override
                        public void onResult(final String transcript, final float confidence,
                                final String[] alternatives) {
                            CN.callSerially(() -> {
                                if (!ended[0]) {
                                    ended[0] = true;
                                    heard.heard(transcript == null ? "" : transcript, confidence,
                                            alternatives);
                                }
                            });
                        }

                        @Override
                        public void onEnd() {
                            CN.callSerially(() -> {
                                if (!ended[0]) {
                                    ended[0] = true;
                                    heard.nothing("Nothing was heard. Tap the microphone and "
                                            + "speak.");
                                }
                            });
                        }

                        @Override
                        public void onError(final Throwable t) {
                            CN.callSerially(() -> {
                                if (!ended[0]) {
                                    ended[0] = true;
                                    heard.nothing("Listening failed. Check the microphone "
                                            + "permission.");
                                }
                            });
                        }
                    });
        }

        @Override
        public void stop() {
            SpeechRecognizer.stop();
        }
    }
}
