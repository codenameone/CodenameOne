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
package com.codename1.impl.ios;

import com.codename1.io.Log;
import com.codename1.ui.Display;

/// The files the clips of `createMedia(InputStream...)` are played from. A class of its own
/// rather than members of `IOSImplementation`, which is at the size SpotBugs still analyses.
final class IOSMediaFiles {
    private IOSMediaFiles() {
    }

    // When this process started; a cn1-media-* file older than it belongs to an earlier run.
    private static long mediaTempEpoch;

    /// Deletes the clips createMedia(InputStream...) copied in an earlier run. IOSMedia deletes
    /// its own file in cleanup(), but a process that is killed, or an app that never cleans a
    /// Media up (its completion callback keeps it reachable), leaves the file behind. Only files whose embedded
    /// timestamp predates this process are removed, so a clip created while the sweep runs is
    /// never touched; it runs off the EDT so a full Caches directory cannot slow startup.
    static void sweepStale(final IOSNative nativeInstance) {
        if (mediaTempEpoch != 0) {
            // init runs again in the same process: this run's files are live, and the earlier
            // runs' were swept the first time
            return;
        }
        mediaTempEpoch = System.currentTimeMillis();
        final long epoch = mediaTempEpoch;
        Display.getInstance().scheduleBackgroundTask(new Runnable() {
            public void run() {
                try {
                    String dir = nativeInstance.getCachesDir();
                    // Slack over the count: listFilesInDir writes as many names as the
                    // directory holds when it lists, unbounded by the array, and another
                    // thread may add a file to Caches between the count and the listing.
                    String[] names = new String[nativeInstance.fileCountInDir(dir) + 64];
                    nativeInstance.listFilesInDir(dir, names);
                    if (!dir.endsWith("/")) {
                        dir += "/";
                    }
                    for (int i = 0; i < names.length; i++) {
                        if (isStale(names[i], epoch)) {
                            nativeInstance.deleteFile(dir + names[i]);
                        }
                    }
                } catch (Throwable t) {
                    Log.e(t);
                }
            }
        });
    }

    /// True for a name tempPath() generated ("cn1-media-<millis>-<n><suffix>") whose
    /// timestamp is before `epoch`.
    static boolean isStale(String name, long epoch) {
        String prefix = "cn1-media-";
        if (name == null || !name.startsWith(prefix)) {
            return false;
        }
        int end = name.indexOf('-', prefix.length());
        if (end <= prefix.length()) {
            return false;
        }
        long ts = 0;
        for (int i = prefix.length(); i < end; i++) {
            char c = name.charAt(i);
            if (c < '0' || c > '9' || ts > Long.MAX_VALUE / 10 - 10) {
                return false;
            }
            ts = ts * 10 + (c - '0');
        }
        return ts < epoch;
    }

    private static int mediaTempCounter;

    // A unique file in the caches directory for one clip; unique because AVPlayer loads
    // asynchronously, so a second clip must never replace the file under a first one.
    static String tempPath(IOSNative nativeInstance, String suffix) {
        String dir = nativeInstance.getCachesDir();
        if (!dir.endsWith("/")) {
            dir += "/";
        }
        mediaTempCounter++;
        return dir + "cn1-media-" + System.currentTimeMillis() + "-" + mediaTempCounter + suffix;
    }

    /// The file name suffix a clip of a MIME type is played from, or null for a type the
    /// byte paths keep handling: `.mov` for QuickTime (`video/quicktime`, and
    /// `audio/quicktime` for a sound in that container), `.mp3` for `audio/mpeg`...
    static String suffix(String mimeType) {
        if (mimeType == null) {
            return null;
        }
        String[][] table = {
            {"video/quicktime", ".mov"}, {"audio/quicktime", ".mov"},
            {"video/mp4", ".mp4"}, {"video/x-m4v", ".m4v"}, {"video/mpeg", ".mpg"},
            {"audio/mpeg", ".mp3"}, {"audio/mp3", ".mp3"},
            {"audio/mp4", ".m4a"}, {"audio/x-m4a", ".m4a"}, {"audio/m4a", ".m4a"}, {"audio/aac", ".aac"},
            {"audio/wav", ".wav"}, {"audio/x-wav", ".wav"}, {"audio/wave", ".wav"},
            {"audio/aiff", ".aiff"}, {"audio/x-aiff", ".aiff"}
        };
        for (int i = 0; i < table.length; i++) {
            if (table[i][0].equalsIgnoreCase(mimeType)) {
                return table[i][1];
            }
        }
        return null;
    }
}
