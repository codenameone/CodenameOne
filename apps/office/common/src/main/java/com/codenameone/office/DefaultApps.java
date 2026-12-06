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
package com.codenameone.office;

import com.codename1.io.Preferences;
import com.codename1.ui.CN;
import com.codenameone.office.commands.Ask;

import java.util.ArrayList;
import java.util.List;

/// Offers to make Codename One Office the default app for the formats it edits: once on a
/// desktop's first launch, and whenever the person opens Default App in the Office menu.
///
/// The formats are named by uniform type identifier, the same identifiers the macOS build
/// declares in `CFBundleDocumentTypes` (`codenameone_settings.properties`); `DefaultAppsTest`
/// fails when the two drift apart. A platform without the API is never asked anything.
public final class DefaultApps {
    /// Set once the launch offer was answered with Make Default or Don't Ask Again.
    static final String NEVER_KEY = "office.defaultApp.dontAsk";
    static final String TITLE = "Default App";

    /// What the operating system can do; the real one is `CN`, tests install a fake.
    public interface Platform {
        /// Whether default-handler requests are possible here.
        ///
        /// #### Returns
        ///
        /// true when supported
        boolean supported();

        /// Whether this app opens a type by default.
        ///
        /// #### Parameters
        ///
        /// - `uti`: the type
        ///
        /// #### Returns
        ///
        /// true when it does
        boolean isDefault(String uti);

        /// Asks to become the default for the types.
        ///
        /// #### Parameters
        ///
        /// - `utis`: the types
        ///
        /// #### Returns
        ///
        /// true when the request was made
        boolean makeDefault(String[] utis);
    }

    /// One format the app edits, as the Settings list shows it.
    public static final class Format {
        private final String label;
        private final String uti;
        private final String extensions;

        Format(String label, String uti, String extensions) {
            this.label = label;
            this.uti = uti;
            this.extensions = extensions;
        }

        /// The format's name.
        ///
        /// #### Returns
        ///
        /// the label
        public String getLabel() {
            return label;
        }

        /// The format's uniform type identifier.
        ///
        /// #### Returns
        ///
        /// the identifier
        public String getUti() {
            return uti;
        }

        /// The file extensions, comma separated, as shown to the person.
        ///
        /// #### Returns
        ///
        /// the extensions
        public String getExtensions() {
            return extensions;
        }
    }

    private static final Format[] FORMATS = {
        new Format("Word document", "org.openxmlformats.wordprocessingml.document", "docx"),
        new Format("Word macro document", "org.openxmlformats.wordprocessingml.document.macroenabled", "docm"),
        new Format("Word template", "org.openxmlformats.wordprocessingml.template", "dotx"),
        new Format("Word 97-2003 document", "com.microsoft.word.doc", "doc"),
        new Format("OpenDocument text", "org.oasis-open.opendocument.text", "odt"),
        new Format("Rich text", "public.rtf", "rtf"),
        new Format("Plain text", "public.plain-text", "txt"),
        new Format("Markdown", "net.daringfireball.markdown", "md, markdown"),
        new Format("AsciiDoc", "org.asciidoc.asciidoc", "adoc, asciidoc"),
        new Format("LaTeX", "org.tug.tex", "tex, latex"),
        new Format("HTML", "public.html", "html, htm"),
        new Format("Excel workbook", "org.openxmlformats.spreadsheetml.sheet", "xlsx"),
        new Format("Excel macro workbook", "org.openxmlformats.spreadsheetml.sheet.macroenabled", "xlsm"),
        new Format("Excel 97-2003 workbook", "com.microsoft.excel.xls", "xls"),
        new Format("OpenDocument spreadsheet", "org.oasis-open.opendocument.spreadsheet", "ods"),
        new Format("Comma-separated values", "public.comma-separated-values-text", "csv"),
        new Format("Tab-separated values", "public.tab-separated-values-text", "tsv"),
        new Format("PowerPoint presentation", "org.openxmlformats.presentationml.presentation", "pptx"),
        new Format("PowerPoint macro presentation", "org.openxmlformats.presentationml.presentation.macroenabled",
                "pptm"),
        new Format("PowerPoint 97-2003 presentation", "com.microsoft.powerpoint.ppt", "ppt"),
        new Format("OpenDocument presentation", "org.oasis-open.opendocument.presentation", "odp"),
        new Format("Codename One Office file", "com.codenameone.office.document", "cn1office"),
    };

    private static Platform platform;

    private DefaultApps() {
    }

    /// The formats offered, in the order they are listed.
    ///
    /// #### Returns
    ///
    /// a fresh array
    public static Format[] formats() {
        Format[] out = new Format[FORMATS.length];
        System.arraycopy(FORMATS, 0, out, 0, FORMATS.length);
        return out;
    }

    /// Replaces the operating system, for tests.
    ///
    /// #### Parameters
    ///
    /// - `p`: the fake, or null for the real one
    public static void setPlatform(Platform p) {
        platform = p;
    }

    private static Platform platform() {
        if (platform != null) {
            return platform;
        }
        return new Platform() {
            @Override
            public boolean supported() {
                return CN.isDefaultHandlerSupported();
            }

            @Override
            public boolean isDefault(String uti) {
                return CN.isDefaultHandler(uti);
            }

            @Override
            public boolean makeDefault(String[] utis) {
                return CN.setDefaultHandler(utis);
            }
        };
    }

    /// The formats this app is not yet the default for.
    ///
    /// #### Returns
    ///
    /// those formats, empty when it opens all of them or the platform cannot tell
    public static List<Format> notDefault() {
        List<Format> out = new ArrayList<Format>();
        Platform p = platform();
        if (!p.supported()) {
            return out;
        }
        for (Format f : FORMATS) {
            if (!p.isDefault(f.uti)) {
                out.add(f);
            }
        }
        return out;
    }

    /// Whether the launch offer should be shown: a supporting platform, the person never
    /// settled it, and some format still opens elsewhere.
    ///
    /// #### Returns
    ///
    /// true to offer
    public static boolean shouldOfferOnLaunch() {
        return !Preferences.get(NEVER_KEY, false) && !notDefault().isEmpty();
    }

    /// Shows the launch offer when `shouldOfferOnLaunch()` says so. Make Default and Don't Ask
    /// Again settle it for good; dismissing it asks again on the next launch.
    public static void offerOnLaunch() {
        if (!shouldOfferOnLaunch()) {
            return;
        }
        List<Format> missing = notDefault();
        int answer = Ask.pick(TITLE, "Open " + describe(missing)
                + " with Codename One Office? You can change this later in Default App, in the Office menu.",
                new String[] {"Make Default", "Don't Ask Again"});
        if (answer == 0) {
            Preferences.set(NEVER_KEY, true);
            makeDefault(missing);
        } else if (answer == 1) {
            Preferences.set(NEVER_KEY, true);
        }
    }

    /// The Settings entry: lists every format with whether this app opens it, and offers to
    /// take the rest. Available however the launch offer was answered.
    public static void showSettings() {
        Platform p = platform();
        if (!p.supported()) {
            Ask.tell(TITLE, "This system does not let an app make itself the default. "
                    + "Choose Codename One Office in the system's Open With settings instead.");
            return;
        }
        StringBuilder text = new StringBuilder();
        List<Format> missing = new ArrayList<Format>();
        for (Format f : FORMATS) {
            boolean mine = p.isDefault(f.uti);
            if (!mine) {
                missing.add(f);
            }
            text.append(f.label).append(" (").append(f.extensions).append("): ")
                    .append(mine ? "Codename One Office" : "another app").append('\n');
        }
        if (missing.isEmpty()) {
            Ask.tell(TITLE, text.append("Codename One Office opens all of these.").toString());
            return;
        }
        if (Ask.pick(TITLE, text.toString(), new String[] {"Make Default for All"}) == 0) {
            makeDefault(missing);
        }
    }

    private static void makeDefault(List<Format> formats) {
        String[] utis = new String[formats.size()];
        for (int i = 0; i < utis.length; i++) {
            utis[i] = formats.get(i).uti;
        }
        platform().makeDefault(utis);
    }

    private static String describe(List<Format> formats) {
        if (formats.size() > 4) {
            return "Word, Excel, PowerPoint, OpenDocument, Markdown and other documents";
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < formats.size(); i++) {
            if (i > 0) {
                sb.append(i == formats.size() - 1 ? " and " : ", ");
            }
            sb.append(formats.get(i).label).append(" files");
        }
        return sb.toString();
    }
}
