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
import com.codename1.ui.Font;
import com.codename1.wordprocessing.PdfMeasurer;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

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
    // one group per script, tried in order, the first that loads wins; a "ps:" entry is a
    // PostScript name the platform rebuilds the file of (iOS, whose fonts are not files an
    // application can read; Font.getSystemFontData answers null elsewhere); narrow fonts first so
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
            "ps:ArialMT",
        },
        { // Hebrew
            "/usr/share/fonts/truetype/noto/NotoSansHebrew-Regular.ttf",
            "/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf",
            "/System/Library/Fonts/ArialHB.ttc",
            "/System/Library/Fonts/Supplemental/Arial.ttf",
            "C:/Windows/Fonts/arial.ttf",
            "/system/fonts/NotoSansHebrew-Regular.ttf",
            "ps:ArialHebrew",
        },
        { // Arabic
            "/usr/share/fonts/truetype/noto/NotoSansArabic-Regular.ttf",
            "/usr/share/fonts/truetype/noto/NotoNaskhArabic-Regular.ttf",
            "/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf",
            "/System/Library/Fonts/GeezaPro.ttc",
            "/System/Library/Fonts/Supplemental/Arial.ttf",
            "C:/Windows/Fonts/arial.ttf",
            "/system/fonts/NotoNaskhArabic-Regular.ttf",
            "ps:GeezaPro",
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
            // PingFang is not listed: its outlines are Apple's hvgl, which a PDF cannot embed
            "ps:HiraginoSans-W3",
            "ps:STHeitiSC-Light",
        },
    };

    // a family's regular, bold, italic and bold italic files, one row per place it is found;
    // Liberation, Carlito and Caladea are metric compatible with Arial, Times New Roman, Courier
    // New, Calibri and Cambria, so a Linux page breaks where Word's does. A collection (.ttc)
    // names one file for every face: the face is chosen inside it by its style name.
    private static final String[][] FAMILY_FILES = {
        {"Arial",
            "/System/Library/Fonts/Supplemental/Arial.ttf", "/System/Library/Fonts/Supplemental/Arial Bold.ttf", "/System/Library/Fonts/Supplemental/Arial Italic.ttf", "/System/Library/Fonts/Supplemental/Arial Bold Italic.ttf"},
        {"Arial",
            "C:/Windows/Fonts/arial.ttf", "C:/Windows/Fonts/arialbd.ttf", "C:/Windows/Fonts/ariali.ttf", "C:/Windows/Fonts/arialbi.ttf"},
        {"Arial",
            "/usr/share/fonts/truetype/liberation/LiberationSans-Regular.ttf", "/usr/share/fonts/truetype/liberation/LiberationSans-Bold.ttf", "/usr/share/fonts/truetype/liberation/LiberationSans-Italic.ttf", "/usr/share/fonts/truetype/liberation/LiberationSans-BoldItalic.ttf"},
        {"Arial",
            "/usr/share/fonts/liberation/LiberationSans-Regular.ttf", "/usr/share/fonts/liberation/LiberationSans-Bold.ttf", "/usr/share/fonts/liberation/LiberationSans-Italic.ttf", "/usr/share/fonts/liberation/LiberationSans-BoldItalic.ttf"},
        {"Times New Roman",
            "/System/Library/Fonts/Supplemental/Times New Roman.ttf", "/System/Library/Fonts/Supplemental/Times New Roman Bold.ttf", "/System/Library/Fonts/Supplemental/Times New Roman Italic.ttf", "/System/Library/Fonts/Supplemental/Times New Roman Bold Italic.ttf"},
        {"Times New Roman",
            "C:/Windows/Fonts/times.ttf", "C:/Windows/Fonts/timesbd.ttf", "C:/Windows/Fonts/timesi.ttf", "C:/Windows/Fonts/timesbi.ttf"},
        {"Times New Roman",
            "/usr/share/fonts/truetype/liberation/LiberationSerif-Regular.ttf", "/usr/share/fonts/truetype/liberation/LiberationSerif-Bold.ttf", "/usr/share/fonts/truetype/liberation/LiberationSerif-Italic.ttf", "/usr/share/fonts/truetype/liberation/LiberationSerif-BoldItalic.ttf"},
        {"Times New Roman",
            "/usr/share/fonts/liberation/LiberationSerif-Regular.ttf", "/usr/share/fonts/liberation/LiberationSerif-Bold.ttf", "/usr/share/fonts/liberation/LiberationSerif-Italic.ttf", "/usr/share/fonts/liberation/LiberationSerif-BoldItalic.ttf"},
        {"Courier New",
            "/System/Library/Fonts/Supplemental/Courier New.ttf", "/System/Library/Fonts/Supplemental/Courier New Bold.ttf", "/System/Library/Fonts/Supplemental/Courier New Italic.ttf", "/System/Library/Fonts/Supplemental/Courier New Bold Italic.ttf"},
        {"Courier New",
            "C:/Windows/Fonts/cour.ttf", "C:/Windows/Fonts/courbd.ttf", "C:/Windows/Fonts/couri.ttf", "C:/Windows/Fonts/courbi.ttf"},
        {"Courier New",
            "/usr/share/fonts/truetype/liberation/LiberationMono-Regular.ttf", "/usr/share/fonts/truetype/liberation/LiberationMono-Bold.ttf", "/usr/share/fonts/truetype/liberation/LiberationMono-Italic.ttf", "/usr/share/fonts/truetype/liberation/LiberationMono-BoldItalic.ttf"},
        {"Courier New",
            "/usr/share/fonts/liberation/LiberationMono-Regular.ttf", "/usr/share/fonts/liberation/LiberationMono-Bold.ttf", "/usr/share/fonts/liberation/LiberationMono-Italic.ttf", "/usr/share/fonts/liberation/LiberationMono-BoldItalic.ttf"},
        {"Georgia",
            "/System/Library/Fonts/Supplemental/Georgia.ttf", "/System/Library/Fonts/Supplemental/Georgia Bold.ttf", "/System/Library/Fonts/Supplemental/Georgia Italic.ttf", "/System/Library/Fonts/Supplemental/Georgia Bold Italic.ttf"},
        {"Georgia",
            "C:/Windows/Fonts/georgia.ttf", "C:/Windows/Fonts/georgiab.ttf", "C:/Windows/Fonts/georgiai.ttf", "C:/Windows/Fonts/georgiaz.ttf"},
        {"Verdana",
            "/System/Library/Fonts/Supplemental/Verdana.ttf", "/System/Library/Fonts/Supplemental/Verdana Bold.ttf", "/System/Library/Fonts/Supplemental/Verdana Italic.ttf", "/System/Library/Fonts/Supplemental/Verdana Bold Italic.ttf"},
        {"Verdana",
            "C:/Windows/Fonts/verdana.ttf", "C:/Windows/Fonts/verdanab.ttf", "C:/Windows/Fonts/verdanai.ttf", "C:/Windows/Fonts/verdanaz.ttf"},
        {"Trebuchet MS",
            "/System/Library/Fonts/Supplemental/Trebuchet MS.ttf", "/System/Library/Fonts/Supplemental/Trebuchet MS Bold.ttf", "/System/Library/Fonts/Supplemental/Trebuchet MS Italic.ttf", "/System/Library/Fonts/Supplemental/Trebuchet MS Bold Italic.ttf"},
        {"Trebuchet MS",
            "C:/Windows/Fonts/trebuc.ttf", "C:/Windows/Fonts/trebucbd.ttf", "C:/Windows/Fonts/trebucit.ttf", "C:/Windows/Fonts/trebucbi.ttf"},
        {"Calibri",
            "C:/Windows/Fonts/calibri.ttf", "C:/Windows/Fonts/calibrib.ttf", "C:/Windows/Fonts/calibrii.ttf", "C:/Windows/Fonts/calibriz.ttf"},
        {"Calibri",
            "/usr/share/fonts/truetype/crosextra/Carlito-Regular.ttf", "/usr/share/fonts/truetype/crosextra/Carlito-Bold.ttf", "/usr/share/fonts/truetype/crosextra/Carlito-Italic.ttf", "/usr/share/fonts/truetype/crosextra/Carlito-BoldItalic.ttf"},
        {"Calibri",
            "/usr/share/fonts/google-carlito-fonts/Carlito-Regular.ttf", "/usr/share/fonts/google-carlito-fonts/Carlito-Bold.ttf", "/usr/share/fonts/google-carlito-fonts/Carlito-Italic.ttf", "/usr/share/fonts/google-carlito-fonts/Carlito-BoldItalic.ttf"},
        {"Cambria",
            "C:/Windows/Fonts/cambria.ttf", "C:/Windows/Fonts/cambriab.ttf", "C:/Windows/Fonts/cambriai.ttf", "C:/Windows/Fonts/cambriaz.ttf"},
        {"Cambria",
            "/usr/share/fonts/truetype/crosextra/Caladea-Regular.ttf", "/usr/share/fonts/truetype/crosextra/Caladea-Bold.ttf", "/usr/share/fonts/truetype/crosextra/Caladea-Italic.ttf", "/usr/share/fonts/truetype/crosextra/Caladea-BoldItalic.ttf"},
        {"Cambria",
            "/usr/share/fonts/google-crosextra-caladea-fonts/Caladea-Regular.ttf", "/usr/share/fonts/google-crosextra-caladea-fonts/Caladea-Bold.ttf", "/usr/share/fonts/google-crosextra-caladea-fonts/Caladea-Italic.ttf", "/usr/share/fonts/google-crosextra-caladea-fonts/Caladea-BoldItalic.ttf"},
        {"Tahoma",
            "/System/Library/Fonts/Supplemental/Tahoma.ttf", "/System/Library/Fonts/Supplemental/Tahoma Bold.ttf", null, null},
        {"Tahoma",
            "C:/Windows/Fonts/tahoma.ttf", "C:/Windows/Fonts/tahomabd.ttf", "C:/Windows/Fonts/tahoma.ttf", "C:/Windows/Fonts/tahomabd.ttf"},
        {"Helvetica",
            "/System/Library/Fonts/Helvetica.ttc", "/System/Library/Fonts/Helvetica.ttc", "/System/Library/Fonts/Helvetica.ttc", "/System/Library/Fonts/Helvetica.ttc"},
        {"Helvetica",
            "/usr/share/fonts/truetype/liberation/LiberationSans-Regular.ttf", "/usr/share/fonts/truetype/liberation/LiberationSans-Bold.ttf", "/usr/share/fonts/truetype/liberation/LiberationSans-Italic.ttf", "/usr/share/fonts/truetype/liberation/LiberationSans-BoldItalic.ttf"},
        {"Helvetica",
            "/usr/share/fonts/liberation/LiberationSans-Regular.ttf", "/usr/share/fonts/liberation/LiberationSans-Bold.ttf", "/usr/share/fonts/liberation/LiberationSans-Italic.ttf", "/usr/share/fonts/liberation/LiberationSans-BoldItalic.ttf"},
        {"Helvetica Neue",
            "/System/Library/Fonts/HelveticaNeue.ttc", "/System/Library/Fonts/HelveticaNeue.ttc", "/System/Library/Fonts/HelveticaNeue.ttc", "/System/Library/Fonts/HelveticaNeue.ttc"},
        {"Times",
            "/System/Library/Fonts/Times.ttc", "/System/Library/Fonts/Times.ttc", "/System/Library/Fonts/Times.ttc", "/System/Library/Fonts/Times.ttc"},
        {"Times",
            "/usr/share/fonts/truetype/liberation/LiberationSerif-Regular.ttf", "/usr/share/fonts/truetype/liberation/LiberationSerif-Bold.ttf", "/usr/share/fonts/truetype/liberation/LiberationSerif-Italic.ttf", "/usr/share/fonts/truetype/liberation/LiberationSerif-BoldItalic.ttf"},
        {"Times",
            "/usr/share/fonts/liberation/LiberationSerif-Regular.ttf", "/usr/share/fonts/liberation/LiberationSerif-Bold.ttf", "/usr/share/fonts/liberation/LiberationSerif-Italic.ttf", "/usr/share/fonts/liberation/LiberationSerif-BoldItalic.ttf"},
        {"Courier",
            "/System/Library/Fonts/Courier.ttc", "/System/Library/Fonts/Courier.ttc", "/System/Library/Fonts/Courier.ttc", "/System/Library/Fonts/Courier.ttc"},
        {"Courier",
            "/usr/share/fonts/truetype/liberation/LiberationMono-Regular.ttf", "/usr/share/fonts/truetype/liberation/LiberationMono-Bold.ttf", "/usr/share/fonts/truetype/liberation/LiberationMono-Italic.ttf", "/usr/share/fonts/truetype/liberation/LiberationMono-BoldItalic.ttf"},
        {"Courier",
            "/usr/share/fonts/liberation/LiberationMono-Regular.ttf", "/usr/share/fonts/liberation/LiberationMono-Bold.ttf", "/usr/share/fonts/liberation/LiberationMono-Italic.ttf", "/usr/share/fonts/liberation/LiberationMono-BoldItalic.ttf"},
        {"Roboto",
            "/system/fonts/Roboto-Regular.ttf", "/system/fonts/Roboto-Bold.ttf", "/system/fonts/Roboto-Italic.ttf", "/system/fonts/Roboto-BoldItalic.ttf"},
        {"DejaVu Sans",
            "/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf", "/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf", "/usr/share/fonts/truetype/dejavu/DejaVuSans-Oblique.ttf", "/usr/share/fonts/truetype/dejavu/DejaVuSans-BoldOblique.ttf"},
        // iOS: no font files to read, the platform rebuilds each face from its PostScript name
        {"Arial",
            "ps:ArialMT", "ps:Arial-BoldMT", "ps:Arial-ItalicMT", "ps:Arial-BoldItalicMT"},
        {"Times New Roman",
            "ps:TimesNewRomanPSMT", "ps:TimesNewRomanPS-BoldMT", "ps:TimesNewRomanPS-ItalicMT", "ps:TimesNewRomanPS-BoldItalicMT"},
        {"Courier New",
            "ps:CourierNewPSMT", "ps:CourierNewPS-BoldMT", "ps:CourierNewPS-ItalicMT", "ps:CourierNewPS-BoldItalicMT"},
        {"Georgia",
            "ps:Georgia", "ps:Georgia-Bold", "ps:Georgia-Italic", "ps:Georgia-BoldItalic"},
        {"Verdana",
            "ps:Verdana", "ps:Verdana-Bold", "ps:Verdana-Italic", "ps:Verdana-BoldItalic"},
        {"Trebuchet MS",
            "ps:TrebuchetMS", "ps:TrebuchetMS-Bold", "ps:TrebuchetMS-Italic", "ps:Trebuchet-BoldItalic"},
        {"Helvetica",
            "ps:Helvetica", "ps:Helvetica-Bold", "ps:Helvetica-Oblique", "ps:Helvetica-BoldOblique"},
        {"Helvetica Neue",
            "ps:HelveticaNeue", "ps:HelveticaNeue-Bold", "ps:HelveticaNeue-Italic", "ps:HelveticaNeue-BoldItalic"},
        {"Courier",
            "ps:Courier", "ps:Courier-Bold", "ps:Courier-Oblique", "ps:Courier-BoldOblique"},
    };

    private static String[][] candidates = SYSTEM;
    private static String[][] familyFiles = FAMILY_FILES;
    private static boolean installed;
    // family and face to its loaded font, a miss kept as a key with a null value
    private static final Map<String, PdfFont> FAMILIES = new HashMap<String, PdfFont>();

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
                PdfFont f = load(path, false, false);
                if (f != null) {
                    fonts.add(f);
                    loaded.add(path);
                    break;
                }
            }
        }
        PdfMeasurer.setFallbackFonts(fonts);
        PdfMeasurer.setFontSource(new PdfMeasurer.FontSource() {
            @Override
            public PdfFont font(String family, boolean bold, boolean italic) {
                return familyFont(family, bold, italic);
            }
        });
    }

    /// The system font of a named family and face, loaded once and cached, a family not found
    /// included.
    ///
    /// #### Parameters
    ///
    /// - `family`: the family name, compared without case
    ///
    /// - `bold`: the bold face
    ///
    /// - `italic`: the italic face
    ///
    /// #### Returns
    ///
    /// the font, or null when the system has no file for it
    public static PdfFont familyFont(String family, boolean bold, boolean italic) {
        if (family == null) {
            return null;
        }
        String key = family.length() + ":" + (bold ? "b" : "") + (italic ? "i" : "") + ":";
        // the name folded by hand: a family is ASCII by convention, and toLowerCase is locale
        // sensitive
        StringBuilder k = new StringBuilder(key);
        for (int i = 0; i < family.length(); i++) {
            char c = family.charAt(i);
            k.append(c >= 'A' && c <= 'Z' ? (char) (c + 32) : c);
        }
        key = k.toString();
        if (FAMILIES.containsKey(key)) {
            return FAMILIES.get(key);
        }
        int face = (bold ? 1 : 0) + (italic ? 2 : 0);
        PdfFont found = null;
        for (int r = 0; r < familyFiles.length && found == null; r++) {
            String[] row = familyFiles[r];
            if (row[0].equalsIgnoreCase(family) && face + 1 < row.length && row[face + 1] != null) {
                found = load(row[face + 1], bold, italic);
            }
        }
        FAMILIES.put(key, found);
        return found;
    }

    /// Replaces the family table, for tests; null restores the system's.
    ///
    /// #### Parameters
    ///
    /// - `rows`: each a family name, then its regular, bold, italic and bold italic files
    public static void setFamilyFiles(String[][] rows) {
        familyFiles = rows == null ? FAMILY_FILES : rows;
        FAMILIES.clear();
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

    // a font the platform rebuilds from its tables (iOS), null where it cannot
    private static PdfFont loadSystem(String postScriptName, boolean bold, boolean italic) {
        try {
            byte[] data = Font.getSystemFontData(postScriptName);
            return data == null ? null : PdfFont.loadTrueType(data, bold, italic);
        } catch (IOException e) {
            Log.p("PDF system font skipped " + postScriptName + ": " + e.getMessage());
            return null;
        }
    }

    private static PdfFont load(String path, boolean bold, boolean italic) {
        if (path.startsWith("ps:")) {
            return loadSystem(path.substring(3), bold, italic);
        }
        FileSystemStorage fs = FileSystemStorage.getInstance();
        String url = path.startsWith("/") ? "file://" + path : "file:///" + path;
        try {
            if (!fs.exists(url)) {
                return null;
            }
            InputStream in = fs.openInputStream(url);
            try {
                return PdfFont.loadTrueType(Util.readInputStream(in), bold, italic);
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
