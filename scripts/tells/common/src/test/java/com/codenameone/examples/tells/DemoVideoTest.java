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
package com.codenameone.examples.tells;

import com.codename1.impl.javase.JavaSEPort;
import com.codename1.impl.javase.record.RecordingOptions;
import com.codename1.impl.javase.record.SimulatorRecorder;
import com.codename1.impl.javase.record.TouchOverlay;
import com.codenameone.examples.tells.ui.PlayForm;
import java.io.File;

/// A walkthrough of the app, filmed by the simulator's own recorder: the
/// lobby, a few hands at the cash table to a showdown, the result sheet, the
/// poker face trainer and the shop. It runs only when `tells.demo.dir` names
/// the directory the file goes to (`record-demo.sh`).
public class DemoVideoTest extends E2e {
    /// The tour runs in whichever window the run opened: a phone, or the
    /// desktop when `record-demo.sh desktop` asked for one.
    @Override
    protected boolean desktop() {
        return desktopRun();
    }

    private SimulatorRecorder recorder;
    private long recordingStarted;
    /// The captions, burned in afterwards by `record-demo.sh` with type the
    /// recorder's own overlay does not have: start and end in milliseconds
    /// from the first frame, then the text, one per line.
    private final StringBuilder captions = new StringBuilder();
    private File captionFile;

    @Override
    public int getTimeoutMillis() {
        return 600000;
    }

    @Override
    protected boolean run() throws Exception {
        String dir = System.getProperty("tells.demo.dir");
        if (dir == null || dir.length() == 0) {
            log("The demo is recorded only when tells.demo.dir names a directory; skipped");
            return true;
        }
        long length = Long.getLong("tells.demo.seconds", 0L).longValue();
        // The desktop recording is the same tour in a laptop-sized window.
        String base = desktopRun() ? "tells-demo-desktop" : "tells-demo";
        File out = new File(dir, base + "-raw.mp4");
        captionFile = new File(dir, base + "-captions.txt");
        // A player who sees flops: a shark folds too much to film.
        pilot = com.codenameone.examples.tells.poker.Personality.CALLING_STATION;
        try {
            click("signIn");
            signIn(PLAYER);
            waitForForm("home");
            waitFor(2500);
            record(out);
            if (length > 0) {
                waitFor(1500);
                tap("playSolo");
                waitForForm("play");
                driveFor(table(), (int) (length * 1000));
                return stop();
            }
            caption("Tells. Keep a straight face.", 3200);
            waitFor(4200);
            caption("The lobby plays on behind the menu", 2600);
            waitFor(3000);

            tap("playSolo");
            waitForForm("play");
            PlayForm view = table();
            caption("Five characters, one of them smoking", 3200);
            waitFor(3600);
            caption("Cards are dealt and turned in 3D", 3000);
            driveFor(view, 9000);
            caption("Your turn: fold, call, or size a raise", 3200);
            playByHand(view, 3, 20000);
            caption("Every bot has a style, and a mouth", 3200);
            driveFor(view, 12000);
            caption("To the showdown", 2600);
            driveFor(view, 12000);
            finish(view);
            awaitResult("the result sheet");
            waitFor(600);
            caption("The session, counted up", 2800);
            waitFor(4200);
            tap("menuFromResult");
            waitForForm("home");
            waitFor(1500);

            tap("playTrainer");
            waitForForm("play");
            waitFor(1800);
            caption("The poker face trainer watches you through the camera", 3600);
            waitFor(3000);
            tap("trainerNoCamera");
            view = table();
            caption("...and the bots play your tells against you", 3400);
            driveFor(view, 12000);
            finish(view);
            awaitResult("the trainer's grade");
            waitFor(600);
            caption("Graded, hand by hand", 2800);
            waitFor(4200);
            tap("menuFromResult");
            waitForForm("home");
            waitFor(1200);

            tap("shop");
            waitForForm("shop");
            caption("Coins buy card backs and tables. Nothing cashes out.", 3600);
            waitFor(4400);
            caption("Battle royale and private tables, with friends on voice", 3400);
            waitFor(500);
            return stop();
        } finally {
            if (recorder != null && recorder.isRecording()) {
                recorder.stop();
            }
        }
    }

    private boolean stop() throws java.io.IOException {
        SimulatorRecorder.Result r = recorder.stop();
        java.io.Writer w = new java.io.OutputStreamWriter(new java.io.FileOutputStream(captionFile), "UTF-8");
        try {
            w.write(captions.toString());
        } finally {
            w.close();
        }
        recorder = null;
        log("Recorded " + r.file + ": " + r.durationMs + " ms, " + r.frames + " frames"
                + (r.note == null ? "" : " -- " + r.note));
        assertTrue(r.frames > 0, "frames recorded");
        return true;
    }

    private void record(File out) throws Exception {
        recorder = JavaSEPort.instance.getSimulatorRecorder();
        RecordingOptions o = new RecordingOptions();
        o.setPath(out.getAbsolutePath());
        o.setFps(30);
        o.setScale(1f);
        o.setFrame(RecordingOptions.Frame.SCREEN);
        o.setTouches(TouchOverlay.Style.DOT);
        o.setAudio(RecordingOptions.Audio.APP);
        o.setMaxSeconds(300);
        recorder.start(o);
        recordingStarted = System.currentTimeMillis();
    }

    /// Plays `turns` of the player's turns with visible taps on the action
    /// bar -- a call when there is one, a pot-sized raise once, else a check --
    /// with the autopilot off.
    private void playByHand(PlayForm view, int turns, int millis) {
        long end = System.currentTimeMillis() + millis;
        int done = 0;
        while (done < turns && System.currentTimeMillis() < end && !view.getTable().over) {
            com.codename1.ui.Component bar = findByName("fold");
            if (bar != null && bar.getParent() != null && bar.getParent().getParent() != null
                    && bar.getParent().getParent().isVisible()) {
                com.codename1.ui.Component call = findByName("call");
                com.codename1.ui.Component raise = findByName("raise");
                if (done == 1 && raise != null && raise.isVisible()) {
                    waitFor(700);
                    tap("potSize");
                    tap("raise");
                } else if (call != null && call.isVisible()) {
                    waitFor(700);
                    tap("call");
                } else {
                    waitFor(700);
                    tap("fold");
                }
                done++;
                waitFor(400);
            } else {
                waitFor(100);
            }
        }
    }

    /// A visible tap, held a moment before and after so the eye can follow.
    private void tap(String name) {
        waitFor(500);
        touch(name);
        waitFor(900);
    }

    private void caption(String text, long ms) {
        long at = System.currentTimeMillis() - recordingStarted;
        captions.append(at).append('\t').append(at + ms).append('\t').append(text).append('\n');
    }
}
