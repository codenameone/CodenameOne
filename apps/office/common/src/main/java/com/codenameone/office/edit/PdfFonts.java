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
package com.codenameone.office.edit;

import com.codename1.io.FileSystemStorage;
import com.codename1.io.Log;
import com.codename1.io.Util;
import com.codename1.pdf.PdfFont;
import com.codename1.wordprocessing.PdfMeasurer;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/// The TrueType fonts PDF export falls back to for text the standard PDF fonts cannot encode:
/// Hebrew, Arabic, Cyrillic, Greek, CJK and Latin beyond WinAnsi. Without them a Hebrew
/// paragraph, a Japanese cell or a Russian slide title came out of every PDF as question
/// marks. Nothing is bundled: the fonts are the system's own, found by file name on each
/// platform (the first file that exists and loads, per script), read once on the first export
/// and handed to [PdfMeasurer#setFallbackFonts(List)], which every exporter -- Docs, Sheets,
/// Slides, print -- consults. Only the glyphs a document uses are embedded, as a subset.
///
/// A font whose outlines are CFF (most `.otf`, Noto CJK) is embedded whole rather than as a
/// subset, so the narrower TrueType candidates come first.
public final class PdfFonts {
    // one group per script, tried in order, the first that loads wins; narrow fonts first so
    // a Hebrew word is not set in a 20 MB pan-Unicode face when a small Hebrew one exists
    private static final String[][] SYSTEM = {
        { // Latin beyond WinAnsi, Cyrillic, Greek
            "/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf",
            "/usr/share/fonts/dejavu/DejaVuSans.ttf",
            "/usr/share/fonts/TTF/DejaVuSans.ttf",
            "/System/Library/Fonts/Supplemental/Arial.ttf",
            "/Library/Fonts/Arial.ttf",
            "C:/Windows/Fonts/arial.ttf",
            "/system/fonts/Roboto-Regular.ttf",
        },
        { // Hebrew
            "/usr/share/fonts/truetype/noto/NotoSansHebrew-Regular.ttf",
            "/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf",
            "/System/Library/Fonts/ArialHB.ttc",
            "/System/Library/Fonts/Supplemental/Arial.ttf",
            "C:/Windows/Fonts/arial.ttf",
            "/system/fonts/NotoSansHebrew-Regular.ttf",
        },
        { // Arabic
            "/usr/share/fonts/truetype/noto/NotoSansArabic-Regular.ttf",
            "/usr/share/fonts/truetype/noto/NotoNaskhArabic-Regular.ttf",
            "/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf",
            "/System/Library/Fonts/GeezaPro.ttc",
            "/System/Library/Fonts/Supplemental/Arial.ttf",
            "C:/Windows/Fonts/arial.ttf",
            "/system/fonts/NotoNaskhArabic-Regular.ttf",
        },
        { // CJK
            "/usr/share/fonts/truetype/droid/DroidSansFallbackFull.ttf",
            "/usr/share/fonts/truetype/wqy/wqy-microhei.ttc",
            "/usr/share/fonts/truetype/wqy/wqy-zenhei.ttc",
            "/usr/share/fonts/truetype/arphic/uming.ttc",
            "/System/Library/Fonts/Supplemental/Arial Unicode.ttf",
            "/Library/Fonts/Arial Unicode.ttf",
            "/System/Library/Fonts/STHeiti Medium.ttc",
            "C:/Windows/Fonts/msyh.ttc",
            "C:/Windows/Fonts/simsun.ttc",
            "C:/Windows/Fonts/msgothic.ttc",
            "/usr/share/fonts/opentype/noto/NotoSansCJK-Regular.ttc",
            "/usr/share/fonts/noto-cjk/NotoSansCJK-Regular.ttc",
            "/system/fonts/DroidSansFallback.ttf",
            "/system/fonts/NotoSansCJK-Regular.ttc",
            "/system/fonts/NotoSansSC-Regular.otf",
        },
    };

    private static String[][] candidates = SYSTEM;
    private static boolean installed;

    private PdfFonts() {
    }

    /// Finds and installs the fallback fonts, once; later calls return at once. Every path
    /// that produces a PDF calls this first.
    public static void install() {
        if (installed) {
            return;
        }
        installed = true;
        List<PdfFont> fonts = new ArrayList<PdfFont>();
        List<String> loaded = new ArrayList<String>();
        for (String[] group : candidates) {
            for (String path : group) {
                if (loaded.contains(path)) {
                    break;
                }
                PdfFont f = load(path);
                if (f != null) {
                    fonts.add(f);
                    loaded.add(path);
                    break;
                }
            }
        }
        PdfMeasurer.setFallbackFonts(fonts);
    }

    /// Replaces the system font files searched, for tests and for a deployment with fonts of
    /// its own; the next [#install()] searches them.
    ///
    /// #### Parameters
    ///
    /// - `groups`: one array of absolute paths per script, each tried in order
    public static void setCandidates(String[][] groups) {
        candidates = groups == null ? SYSTEM : groups;
        installed = false;
    }

    private static PdfFont load(String path) {
        FileSystemStorage fs = FileSystemStorage.getInstance();
        String url = path.startsWith("/") ? "file://" + path : "file:///" + path;
        try {
            if (!fs.exists(url)) {
                return null;
            }
            InputStream in = fs.openInputStream(url);
            try {
                return PdfFont.loadTrueType(Util.readInputStream(in));
            } finally {
                in.close();
            }
        } catch (IOException e) {
            // a collection face it cannot read, a font that forbids embedding, or a file it
            // may not open
            Log.p("PDF fallback font skipped " + path + ": " + e.getMessage());
            return null;
        } catch (RuntimeException e) {
            // a port that refuses a path outside the application's sandbox
            Log.p("PDF fallback font skipped " + path + ": " + e);
            return null;
        }
    }
}
