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
package com.codename1.tools.advisor;

import com.codename1.builders.BuildException;
import com.codename1.maven.AppIcon;
import com.codename1.maven.StoreMetadata;

import java.awt.image.BufferedImage;
import java.io.File;
import java.io.FilenameFilter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.TreeMap;
import java.util.regex.Pattern;
import javax.imageio.ImageIO;

/// The rules on what goes beside the application: its icon, its listing, the review notes.
final class ListingRules {
    /// MD5 of the icons that ship in the Codename One templates.
    private static final List<String> STOCK_ICONS = Collections.singletonList("1873c801d63b3df99ca247cb2c8cb0e2");
    private static final String FEATURE = "featureGraphic";
    private static final long MOST_BYTES = 10L * 1024 * 1024;
    /// The sizes each kind of picture can have, `width, height` after each other.
    private static final Map<String, int[]> EXACT = exact();
    private static final String ANSWERS = "AGE-RATING-DECLARATIONS";
    private static final String AGE_FILE = "AGE-RATING-FILE";
    /// `{store, file, most characters the store takes}`.
    private static final String[][] LIMITS = {
        {"apple", "name.txt", "30"}, {"apple", "subtitle.txt", "30"}, {"apple", "keywords.txt", "100"},
        {"apple", "promotional_text.txt", "170"}, {"apple", "description.txt", "4000"},
        {"apple", "whats_new.txt", "4000"},
        {"google", "name.txt", "30"}, {"google", "subtitle.txt", "80"}, {"google", "description.txt", "4000"},
        {"google", "whats_new.txt", "500"},
    };

    private final Findings out;
    private final Project project;
    private final Hints hints;

    ListingRules(Findings out, Project project, Hints hints) {
        this.out = out;
        this.project = project;
        this.hints = hints;
    }

    void run() throws IOException {
        icon();
        ageRating();
        listing();
        video();
    }

    private void icon() throws IOException {
        String named = hints.setting("codename1.icon");
        File icon = new File(named == null ? "" : named.trim());
        if (!icon.isAbsolute()) {
            icon = new File(project.module(), named == null || named.trim().isEmpty() ? "icon.png" : named.trim());
        }
        boolean own = named != null && !named.trim().isEmpty();
        if (!icon.isFile() && !own) {
            icon = new File(project.root(), "icon.png");
        }
        if (!icon.isFile()) {
            // The build takes the one the settings name and no other.
            File missing = own ? icon : new File(project.module(), "icon.png");
            out.blocker("ICON-MISSING", project.path(missing), own ? "The settings name " + named.trim()
                    + " as the icon, and it is not there." : "The project has no icon.png.",
                    "Add a square, opaque PNG of 1024 by 1024 pixels, or 512 by 512.");
            for (String id : new String[] {"ICON-FORMAT", "ICON-SIZE", "ICON-ALPHA", "DEFAULT-ICON"}) {
                out.notApplicable(id, "There is no icon.");
            }
            return;
        }
        String where = project.path(icon);
        out.settle("ICON-MISSING", where);
        picture(icon, where);
        if (STOCK_ICONS.contains(md5(Files.readAllBytes(icon.toPath())))) {
            out.blocker("DEFAULT-ICON", where, "The icon is the one every new project starts with.",
                    "Make one for this application.");
        }
        out.settle("DEFAULT-ICON", "Compared " + where + " with the icons of the templates.");
    }

    private void picture(File file, String where) {
        AppIcon icon;
        try {
            icon = AppIcon.read(file);
        } catch (IOException e) {
            out.blocker("ICON-FORMAT", where, "The build cannot use the icon: " + e.getMessage() + '.',
                    "Export it as a PNG. Renaming another format does not convert it.");
            out.notApplicable("ICON-SIZE", "The icon cannot be read.");
            out.notApplicable("ICON-ALPHA", "The icon cannot be read.");
            return;
        }
        out.settle("ICON-FORMAT", where + " is a PNG.");
        if (!icon.isSizeAccepted()) {
            out.blocker("ICON-SIZE", where, "The icon is " + icon.size() + ", and the build takes " + AppIcon.SIZES + '.',
                    "Export it again as a square of 1024 by 1024, the size the App Store shows, or 512 by 512.");
        }
        out.settle("ICON-SIZE", where + " is " + icon.size() + '.');
        if (icon.isTransparent()) {
            out.blocker("ICON-ALPHA", where, "The icon has transparent pixels, and App Store Connect refuses the upload.",
                    "Fill the background up to the corners, without rounding them: the system cuts the shape.");
        }
        out.settle("ICON-ALPHA", "Every pixel of " + where + " is opaque.");
    }

    private static String md5(byte[] b) {
        try {
            StringBuilder sb = new StringBuilder();
            for (byte x : MessageDigest.getInstance("MD5").digest(b)) {
                sb.append(String.format("%02x", x));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /// The answers are facts about the application that the developer gives. This checks that
    /// they were given, never what they are.
    private void ageRating() throws IOException {
        File file = new File(project.metadata(), "apple/" + StoreMetadata.APPLE_AGE_RATING_FILE);
        String where = project.path(file);
        Properties p;
        try {
            p = Hints.load(file);
        } catch (IllegalArgumentException e) {
            out.warning(AGE_FILE, where, "The file cannot be read: " + e.getMessage(),
                    "Write each line as key=true or key=false.");
            out.notChecked(ANSWERS, "The age rating file cannot be read.", "Fix the file.");
            return;
        }
        List<String> unknown = new ArrayList<String>();
        for (String key : p.stringPropertyNames()) {
            if (!StoreMetadata.APPLE_AGE_RATING_KEYS.contains(key)) {
                unknown.add(key);
            }
        }
        Collections.sort(unknown);
        List<String> missing = new ArrayList<String>();
        List<String> invalid = new ArrayList<String>();
        for (String key : StoreMetadata.APPLE_AGE_RATING_KEYS) {
            String v = p.getProperty(key, "").trim();
            if (v.isEmpty()) {
                missing.add(key);
            } else if (!"true".equalsIgnoreCase(v) && !"false".equalsIgnoreCase(v)) {
                invalid.add(key + '=' + v);
            }
        }
        if (!unknown.isEmpty()) {
            out.warning(AGE_FILE, where, "Unknown keys " + unknown + ", which cn1:metadata-push refuses.",
                    "Use only " + StoreMetadata.APPLE_AGE_RATING_KEYS + '.');
        }
        if (!invalid.isEmpty()) {
            out.warning(AGE_FILE, where, "Answers that are neither true nor false: " + invalid + '.',
                    "Set each to true or false.");
        }
        if (!missing.isEmpty()) {
            out.warning(ANSWERS, where, "Not answered: " + missing + ". Every application has to declare both from "
                    + "2027-01-12." + (out.has("location")
                    ? " This one uses location: sharedLocation is true if users see where others are." : ""),
                    "Set each to true or false in this file, or answer in App Store Connect and dismiss this finding.");
        }
        if (file.isFile()) {
            out.settle(AGE_FILE, where);
        } else {
            out.notApplicable(AGE_FILE, "There is no " + where + '.');
        }
        out.settle(ANSWERS, "Both are answered in " + where + '.');
    }

    private void listing() throws IOException {
        File dir = project.metadata();
        if (!dir.isDirectory()) {
            String why = "There is no " + project.path(dir) + ", so the listing is written in the store consoles.";
            out.notChecked("LISTING-INVALID", why, "Run cn1:metadata-init to keep the listing with the project.");
            out.notChecked("LISTING-IMAGES", why, "Check the pictures against the sizes the stores list.");
            out.notChecked("LISTING-URLS", why, "Check that the listing links the privacy policy and a support page.");
            return;
        }
        try {
            StoreMetadata.validate(hints.setting("codename1.packageName"), "both", dir);
        } catch (BuildException e) {
            out.warning("LISTING-INVALID", project.path(dir), e.getMessage(), "Fix it as the message says.");
        }
        for (String[] limit : LIMITS) {
            for (File locale : locales(new File(dir, limit[0]))) {
                File f = new File(locale, limit[1]);
                String text = text(f);
                int length = text.codePointCount(0, text.length());
                int most = Integer.parseInt(limit[2]);
                if (length > most) {
                    out.warning("LISTING-INVALID", project.path(f), length + " characters, and the store takes " + most
                            + '.', "Shorten it by " + (length - most) + '.');
                }
                words("apple".equals(limit[0]), f, text);
            }
        }
        out.settle("LISTING-INVALID", "Measured the texts in " + project.path(dir) + '.');
        images(dir);
        List<File> apple = locales(new File(dir, "apple"));
        for (File locale : apple) {
            for (String name : new String[] {"privacy_url.txt", "support_url.txt"}) {
                File f = new File(locale, name);
                if (!text(f).startsWith("https://")) {
                    out.warning("LISTING-URLS", project.path(f), "There is no https address in it.",
                            "Publish the page, and put its address here.");
                }
            }
        }
        if (apple.isEmpty()) {
            out.notApplicable("LISTING-URLS", "There is no listing for the App Store.");
        }
        out.settle("LISTING-URLS", "Every App Store listing has both.");
    }

    /// The pictures cn1:metadata-push uploads, held to the limits ListingCopy of the agent skill has.
    private void images(File dir) {
        int seen = 0;
        for (String store : new String[] {"apple", "google"}) {
            for (File locale : locales(new File(dir, store))) {
                Map<String, Integer> counts = new TreeMap<String, Integer>();
                for (String root : new String[] {"screenshots", "images"}) {
                    for (File type : locales(new File(locale, root))) {
                        for (File f : pictures(type)) {
                            Integer n = counts.get(type.getName());
                            counts.put(type.getName(), n == null ? 1 : n + 1);
                            seen++;
                            String problem = problem(store, type.getName(), f);
                            if (problem != null) {
                                out.warning("LISTING-IMAGES", project.path(f), problem, "Export it again. The stores take PNG "
                                        + "without an alpha channel, or JPEG.");
                            }
                        }
                    }
                }
                for (Map.Entry<String, Integer> e : counts.entrySet()) {
                    int most = FEATURE.equals(e.getKey()) ? 1 : "google".equals(store) ? 8 : 10;
                    int least = "phoneScreenshots".equals(e.getKey()) ? 2 : 1;
                    if (e.getValue() > most || e.getValue() < least) {
                        out.warning("LISTING-IMAGES", project.path(new File(locale, "screenshots")), e.getKey() + " has "
                                + e.getValue() + (e.getValue() == 1 ? " picture" : " pictures") + ", and the store takes "
                                + (least == most ? "" : least + " to ") + most + '.', "Add or remove some.").about(
                                        store + '/' + locale.getName() + '/' + e.getKey());
                    }
                }
            }
        }
        if (seen == 0) {
            out.notChecked("LISTING-IMAGES", "There are no pictures in " + project.path(dir) + '.',
                    "Check those in the store consoles.");
        }
        out.settle("LISTING-IMAGES", "Measured " + seen + (seen == 1 ? " picture." : " pictures."));
    }

    private static List<File> pictures(File type) {
        File[] all = type.listFiles();
        List<File> out = new ArrayList<File>();
        if (all != null) {
            Arrays.sort(all);
            for (File f : all) {
                if (f.getName().matches("(?i).*\\.(png|jpe?g)")) {
                    out.add(f);
                }
            }
        }
        return out;
    }

    /// Whether the file is what its name says it can be: the stores look at the file and not at its name.
    private static boolean isPngOrJpeg(File f) throws IOException {
        byte[] b = new byte[4];
        try (java.io.DataInputStream in = new java.io.DataInputStream(Files.newInputStream(f.toPath()))) {
            in.readFully(b);
        }
        return b[0] == (byte) 0x89 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G'
                || b[0] == (byte) 0xff && b[1] == (byte) 0xd8 && b[2] == (byte) 0xff;
    }

    private static String problem(String store, String type, File f) {
        BufferedImage img;
        try {
            img = isPngOrJpeg(f) ? ImageIO.read(f) : null;
        } catch (IOException | RuntimeException e) {
            img = null;
        }
        if (img == null) {
            return "It is not a PNG or JPEG that can be read.";
        }
        if (f.length() > MOST_BYTES) {
            return "It is over 10 MB.";
        }
        if (img.getColorModel().hasAlpha()) {
            return "It has an alpha channel, which both stores refuse.";
        }
        int w = img.getWidth();
        int h = img.getHeight();
        int[] sizes = EXACT.get(type);
        if (sizes != null) {
            StringBuilder takes = new StringBuilder();
            for (int i = 0; i < sizes.length; i += 2) {
                // A screenshot can lie on its side; the feature graphic cannot.
                if (sizes[i] == w && sizes[i + 1] == h || !FEATURE.equals(type) && sizes[i] == h && sizes[i + 1] == w) {
                    return null;
                }
                takes.append(i == 0 ? "" : " or ").append(sizes[i]).append('x').append(sizes[i + 1]);
            }
            return "It is " + w + 'x' + h + ", and " + type + " takes " + takes + '.';
        }
        int low = Math.min(w, h);
        int high = Math.max(w, h);
        return "google".equals(store) && (low < 320 || high > 3840 || high > 2 * low)
                ? "It is " + w + 'x' + h + ", and Play takes sides of 320 to 3840, the long one at most twice the short." : null;
    }

    private static Map<String, int[]> exact() {
        Map<String, int[]> m = new HashMap<String, int[]>();
        m.put("APP_IPHONE_67", new int[] {1290, 2796, 1320, 2868});
        m.put("APP_IPHONE_65", new int[] {1242, 2688, 1284, 2778});
        m.put("APP_IPAD_PRO_3GEN_129", new int[] {2048, 2732, 2064, 2752});
        m.put("APP_IPAD_PRO_129", new int[] {2048, 2732, 2064, 2752});
        m.put(FEATURE, new int[] {1024, 500});
        return m;
    }

    private void words(boolean apple, File f, String text) {
        String[] others = apple ? new String[] {"android", "google play"} : new String[] {"app store", "iphone", "ipad"};
        for (String other : others) {
            if (Pattern.compile("(?i)(?<![\\w-])" + other + "\\b").matcher(text).find()) {
                out.warning("OTHER-PLATFORM", project.path(f), "The listing says \"" + other + "\".",
                        "Write the listing of each store without the other.");
                return;
            }
        }
    }

    private static String text(File f) throws IOException {
        return f.isFile() ? new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8).trim() : "";
    }

    private static List<File> locales(File store) {
        File[] dirs = store.listFiles();
        List<File> out = new ArrayList<File>();
        if (dirs != null) {
            Arrays.sort(dirs);
            for (File d : dirs) {
                if (d.isDirectory()) {
                    out.add(d);
                }
            }
        }
        return out;
    }

    /// Every address in the App Store listing.
    static List<String> urls(Project project) throws IOException {
        List<String> urls = new ArrayList<String>();
        for (String store : new String[] {"apple", "google"}) {
            for (File locale : locales(new File(project.metadata(), store))) {
                for (String name : new String[] {"privacy_url.txt", "support_url.txt", "marketing_url.txt"}) {
                    String url = text(new File(locale, name));
                    if (url.startsWith("http") && !urls.contains(url)) {
                        urls.add(url);
                    }
                }
            }
        }
        return urls;
    }

    private void video() {
        List<String> why = new ArrayList<String>();
        if (hints.on("ios.interpHost")) {
            why.add("runs code the user writes or sends from a computer");
        }
        for (String f : new String[] {"bluetooth", "nfc", "home", "wearable"}) {
            if (out.has(f)) {
                why.add("uses " + f);
            }
        }
        if (why.isEmpty()) {
            out.notApplicable("REVIEW-VIDEO", "Nothing needs hardware or a second device.");
            return;
        }
        StringBuilder sb = new StringBuilder();
        for (String s : why) {
            sb.append(sb.length() == 0 ? "" : ", ").append(s);
        }
        if (!hasVideo(new File(project.root(), "store"))) {
            out.warning("REVIEW-VIDEO", project.path(new File(project.root(), "store/review-video-url.txt")), "The application " + sb + ", which a reviewer may not be able to try. Both "
                    + "stores ask for a recording then.", "Record it on a device and keep it under store/, or put its "
                    + "address in store/review-video-url.txt.");
        }
        out.settle("REVIEW-VIDEO", "There is a recording under store/.");
    }

    private static boolean hasVideo(File dir) {
        File[] all = dir.listFiles();
        String[] videos = dir.list(new FilenameFilter() {
            @Override
            public boolean accept(File d, String name) {
                return name.matches("(?i).*\\.(mp4|mov|m4v)|review-video-url\\.txt") && new File(d, name).length() > 0;
            }
        });
        if (videos != null && videos.length > 0) {
            return true;
        }
        if (all != null) {
            for (File f : all) {
                if (f.isDirectory() && hasVideo(f)) {
                    return true;
                }
            }
        }
        return false;
    }
}
