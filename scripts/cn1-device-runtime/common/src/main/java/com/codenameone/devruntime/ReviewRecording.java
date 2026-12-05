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
 * Please contact Codename One through http://www.codenameone.com/ if you
 * need additional information or have any questions.
 */
package com.codenameone.devruntime;

import com.codename1.io.FileSystemStorage;
import com.codename1.io.Util;
import com.codename1.ui.Button;
import com.codename1.ui.Display;
import com.codename1.ui.TextField;
import com.codename1.ui.util.UITimer;

import java.io.InputStream;

/// Answers the pairing prompts by itself, for recording the reviewer video
/// with nobody at the simulator. Active only in a build made with the
/// `review-recording` Maven profile (`CN1_REVIEW_RECORDING=1` for
/// `run-device-runtime-ios.sh`), which adds the `/cn1-review-recording.txt`
/// resource; every other build deletes it, so a store build cannot do this.
///
/// The code still comes from the computer: the recorder reads it from the
/// push tool's output and writes it to `cn1-recording-code` in the app's
/// first file system root. The prompt types it digit by digit, as a person
/// would, and presses Pair; the approval prompt then picks Always. Nothing
/// is skipped: the device checks the code exactly as it checks a typed one.
final class ReviewRecording {
    private static final String MARKER = "/cn1-review-recording.txt";
    private static final String CODE_FILE = "cn1-recording-code";
    private static Boolean enabled;

    private ReviewRecording() {
    }

    static boolean isEnabled() {
        if (enabled == null) {
            boolean on = false;
            try {
                InputStream in = Display.getInstance().getResourceAsStream(ReviewRecording.class, MARKER);
                if (in != null) {
                    on = true;
                    Util.cleanup(in);
                }
            } catch (Throwable t) {
                on = false;
            }
            enabled = Boolean.valueOf(on);
            if (on) {
                System.out.println("CN1SS:RECORDING build answers pairing prompts");
            }
        }
        return enabled.booleanValue();
    }

    /// Polls for the code file while the pairing prompt is up, then types the
    /// code into `field` and presses `pair`.
    static void answerPairing(final com.codename1.ui.Form prompt, final TextField field, final Button pair) {
        if (!isEnabled()) {
            return;
        }
        final String path = codePath();
        final UITimer[] poll = new UITimer[1];
        poll[0] = UITimer.timer(400, true, prompt, new Runnable() {
            public void run() {
                String code = readAndDelete(path);
                if (code == null) {
                    return;
                }
                poll[0].cancel();
                typeThenPress(prompt, field, pair, code, 0);
            }
        });
    }

    private static void typeThenPress(final com.codename1.ui.Form prompt, final TextField field,
            final Button pair, final String code, final int typed) {
        UITimer.timer(typed == 0 ? 900 : 280, false, prompt, new Runnable() {
            public void run() {
                if (typed < code.length()) {
                    field.setText(code.substring(0, typed + 1));
                    typeThenPress(prompt, field, pair, code, typed + 1);
                } else {
                    press(prompt, pair, 900);
                }
            }
        });
    }

    /// Presses `button` after `delayMs`, showing the pressed state briefly so
    /// the recording shows a tap.
    static void press(final com.codename1.ui.Form owner, final Button button, int delayMs) {
        if (!isEnabled()) {
            return;
        }
        UITimer.timer(delayMs, false, owner, new Runnable() {
            public void run() {
                button.pressed();
                UITimer.timer(180, false, owner, new Runnable() {
                    public void run() {
                        button.released();
                    }
                });
            }
        });
    }

    private static String codePath() {
        String root = FileSystemStorage.getInstance().getRoots()[0];
        return root + (root.endsWith("/") ? "" : "/") + CODE_FILE;
    }

    private static String readAndDelete(String path) {
        FileSystemStorage fs = FileSystemStorage.getInstance();
        if (!fs.exists(path)) {
            return null;
        }
        InputStream in = null;
        try {
            in = fs.openInputStream(path);
            String s = Util.readToString(in).trim();
            fs.delete(path);
            return s.length() == 6 ? s : null;
        } catch (Throwable t) {
            return null;
        } finally {
            Util.cleanup(in);
        }
    }
}
