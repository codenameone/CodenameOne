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
package com.codenameone.office.voice;

import com.codename1.io.Log;
import com.codename1.media.RecognitionCallback;
import com.codename1.media.SpeechRecognizer;
import com.codename1.ui.CN;
import com.codenameone.office.commands.Ask;
import com.codenameone.office.commands.CommandSet;
import com.codenameone.office.commands.OfficeCommand;

/// Voice operation: listens once through the platform's speech recognizer
/// ([SpeechRecognizer]), reads the phrase with [VoiceGrammar] and runs what it names
/// from the open editor's command registry. A phrase the grammar does not know goes
/// to the assistant when a model is set up, and is otherwise typed as dictation.
public final class VoiceControl {
    /// Where a phrase the grammar does not know goes.
    public interface Assistant {
        /// Hands a phrase to the assistant's tool loop.
        ///
        /// #### Parameters
        ///
        /// - `phrase`: what was said
        ///
        /// #### Returns
        ///
        /// false when no model is set up, so the phrase should be typed instead
        boolean ask(String phrase);
    }

    private VoiceControl() {
    }

    /// Listens for one phrase and acts on it.
    ///
    /// #### Parameters
    ///
    /// - `set`: the open editor's commands
    /// - `assistant`: where unknown phrases go, or null
    public static void listen(final CommandSet set, final Assistant assistant) {
        if (!SpeechRecognizer.isSupported()) {
            Ask.tell("Voice", "This device has no speech recognition.");
            return;
        }
        SpeechRecognizer.recognizeOnce(new RecognitionCallback.Adapter() {
            @Override
            public void onResult(final String transcript, float confidence, String[] alternatives) {
                CN.callSerially(() -> {
                    String err = perform(VoiceGrammar.parse(transcript), set, assistant);
                    if (err != null) {
                        Ask.tell("Voice", err);
                    }
                });
            }

            @Override
            public void onError(Throwable t) {
                Log.e(t);
                CN.callSerially(() -> Ask.tell("Voice", "Nothing was heard."));
            }
        });
    }

    /// Runs an action against a command registry.
    ///
    /// #### Parameters
    ///
    /// - `a`: the parsed phrase
    /// - `set`: the commands
    /// - `assistant`: where unknown phrases go, or null
    ///
    /// #### Returns
    ///
    /// null when it ran, otherwise why it did not
    public static String perform(VoiceAction a, CommandSet set, Assistant assistant) {
        if (a.getKind() == VoiceAction.COMMANDS) {
            for (String[] step : a.getSteps()) {
                if (set.get(step[0]) == null) {
                    return "\"" + label(a) + "\" does not apply to this file.";
                }
                String err = set.run(step[0], step[1]);
                if (err != null) {
                    return err;
                }
            }
            return null;
        }
        String text = a.getText();
        if (text == null || text.length() == 0) {
            return "Nothing was heard.";
        }
        if (a.getKind() == VoiceAction.UNMATCHED && assistant != null && assistant.ask(text)) {
            return null;
        }
        OfficeCommand type = set.get("text.insert");
        if (type == null) {
            return "Not a command here: \"" + text + "\"";
        }
        return set.run("text.insert", text);
    }

    private static String label(VoiceAction a) {
        return a.getSteps().isEmpty() ? "" : a.getSteps().get(0)[0];
    }
}
