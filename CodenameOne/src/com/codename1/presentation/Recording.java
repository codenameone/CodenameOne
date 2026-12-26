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

import com.codename1.wordprocessing.Picture;

import java.util.ArrayList;
import java.util.List;

/// A narration recorded over a show: Keynote's "Record Slideshow". The timeline says which
/// slide and build were on screen from which moment, and the audio is one or more segments,
/// each starting at its own moment of the recording (a recording paused and resumed has
/// several). Times are milliseconds from the start of the recording.
final class Recording {
    /// How long the recording runs, in milliseconds.
    final long duration;
    private final List<String> stepSlide = new ArrayList<String>();
    private final List<Integer> stepBuild = new ArrayList<Integer>();
    private final List<Long> stepAt = new ArrayList<Long>();
    private final List<Picture> audio = new ArrayList<Picture>();
    private final List<Long> audioAt = new ArrayList<Long>();

    Recording(long duration) {
        this.duration = Math.max(0, duration);
    }

    /// Records that from `at` the slide with id `slideId` shows with `build` builds played.
    /// Steps are kept in time order whatever order they are added in.
    void addStep(long at, String slideId, int build) {
        int i = stepAt.size();
        while (i > 0 && stepAt.get(i - 1).longValue() > at) {
            i--;
        }
        stepAt.add(i, Long.valueOf(Math.max(0, at)));
        stepSlide.add(i, slideId);
        stepBuild.add(i, Integer.valueOf(Math.max(0, build)));
    }

    /// Adds a segment of narration that starts playing at `at`.
    void addAudio(long at, Picture clip) {
        int i = audioAt.size();
        while (i > 0 && audioAt.get(i - 1).longValue() > at) {
            i--;
        }
        audioAt.add(i, Long.valueOf(Math.max(0, at)));
        audio.add(i, clip);
    }

    int steps() {
        return stepAt.size();
    }

    long stepAt(int i) {
        return stepAt.get(i).longValue();
    }

    String stepSlide(int i) {
        return stepSlide.get(i);
    }

    int stepBuild(int i) {
        return stepBuild.get(i).intValue();
    }

    int audioSegments() {
        return audioAt.size();
    }

    long audioAt(int i) {
        return audioAt.get(i).longValue();
    }

    Picture audio(int i) {
        return audio.get(i);
    }

    /// The last step that has begun by `elapsed`, or -1 before the first.
    int stepAtTime(long elapsed) {
        int found = -1;
        for (int i = 0; i < stepAt.size() && stepAt.get(i).longValue() <= elapsed; i++) {
            found = i;
        }
        return found;
    }

    /// The audio segment playing at `elapsed`: the last one that has started, or -1.
    int audioAtTime(long elapsed) {
        int found = -1;
        for (int i = 0; i < audioAt.size() && audioAt.get(i).longValue() <= elapsed; i++) {
            found = i;
        }
        return found;
    }
}
