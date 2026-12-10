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

import com.codename1.junit.UITestBase;
import com.codename1.media.Media;
import com.codename1.ui.Component;
import com.codename1.wordprocessing.Picture;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// The slide show keeps a clip inside its trim, and loops it when asked.
class ClipTrimTest extends UITestBase {

    /// A player whose position the test moves by hand.
    static final class FakeMedia implements Media {
        int time;
        boolean playing;
        int plays;

        public void play() {
            playing = true;
            plays++;
        }

        public void pause() {
            playing = false;
        }

        public void prepare() {
        }

        public void cleanup() {
            playing = false;
        }

        public int getTime() {
            return time;
        }

        public void setTime(int t) {
            time = t;
        }

        public int getDuration() {
            return 60000;
        }

        public int getVolume() {
            return 100;
        }

        public void setVolume(int vol) {
        }

        public boolean isPlaying() {
            return playing;
        }

        public Component getVideoComponent() {
            return null;
        }

        public boolean isVideo() {
            return true;
        }

        public boolean isFullScreen() {
            return false;
        }

        public void setFullScreen(boolean fullScreen) {
        }

        public boolean isNativePlayerMode() {
            return false;
        }

        public void setNativePlayerMode(boolean nativePlayer) {
        }

        public void setVariable(String key, Object value) {
        }

        public Object getVariable(String key) {
            return null;
        }
    }

    private static PictureElement clip(float start, float end, boolean loop) {
        Picture poster = new Picture("p", KeynoteReaderTest.IMAGE, "image/png", 1, 1, null);
        Picture movie = new Picture("m", new byte[] {1}, "video/mp4", 1, 1, null);
        return new PictureElement("e", null, poster, 0, 0, 100, 100, 0, false, false, 0, 0, 0, 0,
                null).withMedia(movie).withPlayback(start, end, loop);
    }

    @Test
    void trimmedClipStartsAtItsStartAndStopsAtItsEnd() {
        SlideShow.ClipTrim t = new SlideShow.ClipTrim(clip(2, 5, false));
        assertTrue(t.isTrimmed());
        FakeMedia m = new FakeMedia();
        t.attach(m);
        assertEquals(2000, m.time, "playing starts at the trim's start");
        m.play();
        m.time = 4999;
        t.run();
        assertTrue(m.playing, "inside the trim it keeps playing");
        m.time = 5000;
        t.run();
        assertFalse(m.playing, "it stops at the trim's end");
        assertEquals(1, m.plays);
    }

    @Test
    void loopingClipStartsOverAtTheTrimEnd() {
        SlideShow.ClipTrim t = new SlideShow.ClipTrim(clip(1, 3, true));
        FakeMedia m = new FakeMedia();
        t.attach(m);
        m.play();
        m.time = 3100;
        t.run();
        assertEquals(1000, m.time, "a loop goes back to the trim's start");
        assertTrue(m.playing);
        assertEquals(2, m.plays);
    }

    @Test
    void loopingClipWithoutTrimRestartsWhenThePlayerEnds() {
        SlideShow.ClipTrim t = new SlideShow.ClipTrim(clip(0, 0, true));
        assertTrue(t.isTrimmed(), "a loop alone still needs the watcher");
        FakeMedia m = new FakeMedia();
        t.attach(m);
        assertEquals(0, m.time);
        m.play();
        m.time = 9000;
        t.run();
        assertEquals(9000, m.time, "no end set: nothing happens before the player ends");
        m.playing = false;
        t.onEnd().run();
        flushSerialCalls();
        assertEquals(0, m.time, "the player's end starts the loop over");
        assertTrue(m.playing);
    }

    @Test
    void untrimmedClipNeedsNoWatcher() {
        assertFalse(new SlideShow.ClipTrim(clip(0, 0, false)).isTrimmed());
    }
}
