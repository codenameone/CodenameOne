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
package com.codename1.presentation;

import com.codename1.io.FileSystemStorage;
import com.codename1.io.Util;
import com.codename1.media.Media;
import com.codename1.media.MediaManager;
import com.codename1.media.MediaRecorderBuilder;
import com.codename1.ui.animations.AnimationTime;
import com.codename1.ui.events.ActionEvent;
import com.codename1.ui.events.ActionListener;
import com.codename1.wordprocessing.Picture;

import java.io.IOException;
import java.io.InputStream;

/// Records a narrated show over a `SlideShow`: Keynote's "Record Slideshow". From
/// `start()` every change of slide or build is timed, and the microphone is recorded
/// alongside when the device has one; `stop()` answers the presentation with that recording
/// in it, which `SlideShow.playRecording()` plays back and the native format saves.
///
/// Pausing stops the clock and the microphone; resuming starts a new audio segment where
/// the timeline left off, as Keynote does.
///
/// ```java
/// SlideShow show = new SlideShow(new Presentation());
/// SlideShowRecorder rec = new SlideShowRecorder(show);
/// rec.start();
/// // ... the presenter talks and advances ...
/// Presentation narrated = rec.stop();
/// ```
public class SlideShowRecorder {
    private final SlideShow show;
    private Recording recording;
    // the moment the timeline's zero was, given the time spent paused
    private long zero;
    private long pausedAt = -1;
    private boolean audioEnabled = true;
    private Media mic;
    private String micPath;
    private String micMime;
    private long micStartedAt;
    private int segments;
    private final ActionListener<ActionEvent> listener = new ActionListener<ActionEvent>() {
        @Override
        public void actionPerformed(ActionEvent evt) {
            step();
        }
    };

    /// Creates a recorder for a show.
    ///
    /// #### Parameters
    ///
    /// - `show`: the show whose slides are timed
    public SlideShowRecorder(SlideShow show) {
        this.show = show;
    }

    /// Whether the microphone is recorded; true by default. Off, only the timing is kept,
    /// which still replays the show by itself.
    ///
    /// #### Parameters
    ///
    /// - `value`: false to record the timing alone
    public void setAudioEnabled(boolean value) {
        audioEnabled = value;
    }

    /// Starts recording from the slide on screen now, replacing any recording in progress.
    public void start() {
        stopMic();
        show.removeSlideListener(listener);
        recording = new Recording(0);
        segments = 0;
        pausedAt = -1;
        zero = AnimationTime.now();
        step();
        show.addSlideListener(listener);
        startMic();
    }

    /// True between `start()` and `stop()`, paused or not.
    public boolean isRecording() {
        return recording != null;
    }

    /// True while paused.
    public boolean isPaused() {
        return pausedAt >= 0;
    }

    /// Stops the clock and the microphone until `resume()`; changes of slide meanwhile are
    /// not recorded.
    public void pause() {
        if (recording == null || pausedAt >= 0) {
            return;
        }
        pausedAt = AnimationTime.now();
        show.removeSlideListener(listener);
        stopMic();
    }

    /// Continues a paused recording, with the slide on screen now.
    public void resume() {
        if (recording == null || pausedAt < 0) {
            return;
        }
        zero += AnimationTime.now() - pausedAt;
        pausedAt = -1;
        step();
        show.addSlideListener(listener);
        startMic();
    }

    /// How long the recording has run, in milliseconds, not counting pauses.
    public long getElapsed() {
        if (recording == null) {
            return 0;
        }
        return (pausedAt >= 0 ? pausedAt : AnimationTime.now()) - zero;
    }

    /// The number of audio segments captured so far.
    public int getAudioSegments() {
        return recording == null ? 0 : recording.audioSegments();
    }

    /// Ends the recording.
    ///
    /// #### Returns
    ///
    /// the show's presentation with the recording in it, or the presentation unchanged when
    /// nothing was recording
    public Presentation stop() {
        Presentation p = show.getPresentation();
        if (recording == null) {
            return p;
        }
        long end = getElapsed();
        show.removeSlideListener(listener);
        stopMic();
        Recording done = new Recording(end);
        for (int i = 0; i < recording.steps(); i++) {
            done.addStep(recording.stepAt(i), recording.stepSlide(i), recording.stepBuild(i));
        }
        for (int i = 0; i < recording.audioSegments(); i++) {
            done.addAudio(recording.audioAt(i), recording.audio(i));
        }
        recording = null;
        pausedAt = -1;
        return p.withRecording(done);
    }

    // where the segment being recorded is written; for tests
    String micPath() {
        return micPath;
    }

    private void step() {
        if (recording == null || pausedAt >= 0) {
            return;
        }
        Presentation p = show.getPresentation();
        int i = show.getSlideIndex();
        if (i < 0 || i >= p.slides.size()) {
            return;
        }
        recording.addStep(getElapsed(), p.slides.get(i).id, show.getBuildStep());
    }

    private void startMic() {
        if (!audioEnabled) {
            return;
        }
        try {
            String[] types = MediaManager.getAvailableRecordingMimeTypes();
            if (types == null || types.length == 0) {
                return;
            }
            micMime = pick(types);
            FileSystemStorage fs = FileSystemStorage.getInstance();
            micPath = fs.getAppHomePath() + "narration-" + System.currentTimeMillis() + "-" + segments
                    + extension(micMime);
            mic = MediaManager.createMediaRecorder(new MediaRecorderBuilder().path(micPath).mimeType(micMime));
            if (mic == null) {
                return;
            }
            micStartedAt = getElapsed();
            mic.play();
        } catch (IOException e) {
            // no microphone: the timing alone is still a recording
            mic = null;
        } catch (RuntimeException e) { //NOPMD AvoidCatchingGenericException - ports report a refused microphone so
            // permission refused, or the device in use: the JavaSE port throws from play()
            Media m = mic;
            mic = null;
            if (m != null) {
                m.cleanup();
            }
        }
    }

    private void stopMic() {
        if (mic == null) {
            return;
        }
        Media m = mic;
        mic = null;
        m.pause();
        m.cleanup();
        FileSystemStorage fs = FileSystemStorage.getInstance();
        if (micPath == null || !fs.exists(micPath) || recording == null) {
            return;
        }
        InputStream in = null; //NOPMD CloseResource - closed by Util.cleanup below
        try {
            in = fs.openInputStream(micPath);
            byte[] data = Util.readInputStream(in);
            if (data.length > 0) {
                segments++;
                recording.addAudio(micStartedAt,
                        new Picture("narration" + segments, data, micMime, 1, 1, null));
            }
        } catch (IOException e) {
            // a segment that cannot be read back is lost; the timing is kept
        } finally {
            Util.cleanup(in);
            fs.delete(micPath);
        }
    }

    // WAV first: it plays everywhere and a movie export can use it as the sound track
    // (SlideMovieExport takes PCM), then the compressed formats
    static String pick(String[] types) {
        String[] prefer = {"audio/wav", "audio/x-wav", "audio/mp4", "audio/m4a", "audio/aac"};
        for (String want : prefer) {
            for (String t : types) {
                if (want.equalsIgnoreCase(t)) {
                    return t;
                }
            }
        }
        return types[0];
    }

    static String extension(String mime) {
        if (mime.indexOf("wav") >= 0) {
            return ".wav";
        }
        if (mime.indexOf("amr") >= 0) {
            return ".amr";
        }
        if (mime.indexOf("ogg") >= 0) {
            return ".ogg";
        }
        return ".m4a";
    }
}
