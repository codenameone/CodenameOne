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
package com.codenameone.office.capture;

import com.codename1.ai.vision.TextRecognitionResult;
import com.codename1.ai.vision.TextRecognizer;
import com.codename1.ai.vision.VisionImage;
import com.codename1.capture.Capture;
import com.codename1.io.Log;
import com.codename1.ui.CN;
import com.codenameone.office.commands.Ask;

import java.io.IOException;
import java.util.List;

/// The camera as an input device: takes a photo and hands its words, with where each
/// sits, to whatever rebuilds a paragraph, a table or a receipt from them. The words
/// come from the platform's own text recognizer ([TextRecognizer]); where a platform
/// has none, the user is told so instead of being given a guess.
public final class CameraInput {
    /// Receives the recognized words, on the EDT.
    public interface Words {
        /// The photo's words.
        ///
        /// #### Parameters
        ///
        /// - `words`: the words, possibly none
        void read(List<WordBox> words);
    }

    private CameraInput() {
    }

    /// Takes a photo and recognizes its text.
    ///
    /// #### Parameters
    ///
    /// - `title`: what the user asked for, for any message
    /// - `then`: receives the words
    public static void capture(final String title, final Words then) {
        // closed on every path below, most of them in the photo's and the result's callbacks
        final TextRecognizer recognizer = new TextRecognizer(); // NOPMD CloseResource - closed in callbacks
        if (!recognizer.isSupported()) {
            recognizer.close();
            Ask.tell(title, "This device cannot read text from photos.");
            return;
        }
        Capture.capturePhoto(e -> {
            Object src = e == null ? null : e.getSource();
            if (!(src instanceof String)) {
                recognizer.close();
                return;
            }
            VisionImage image;
            try {
                image = VisionImage.fromFile((String) src);
            } catch (IOException err) {
                recognizer.close();
                Log.e(err);
                Ask.tell(title, "The photo could not be read.");
                return;
            }
            recognizer.process(image).ready(result -> CN.callSerially(() -> {
                recognizer.close();
                TextRecognitionResult r = result == null ? TextRecognitionResult.EMPTY : result;
                then.read(PageLayout.fromBlocks(r.getBlocks()));
            })).except(err -> CN.callSerially(() -> {
                recognizer.close();
                Log.e(err);
                Ask.tell(title, "No text could be read from the photo.");
            }));
        });
    }
}
