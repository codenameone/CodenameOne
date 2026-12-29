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
package com.codename1.builders;

import com.codename1.builders.util.JSONParser;
import com.codename1.util.IOSWidgetExtensionBuilder;
import com.codename1.util.SurfaceKindFamilies;

import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/// The surfaces.json of an application as the iOS build reads it, which is
/// `{appGroup?, liveActivities?, kinds:[{id, name, description, iosFamilies?, preview?}]}`.
///
/// The build and the review of its permissions share it, so both refuse the same files.
final class SurfacesManifest {
    private final List<IOSWidgetExtensionBuilder.Kind> kinds = new ArrayList<IOSWidgetExtensionBuilder.Kind>();
    private final boolean liveActivities;
    private final String appGroup;

    private SurfacesManifest(boolean liveActivities, String appGroup) {
        this.liveActivities = liveActivities;
        this.appGroup = appGroup;
    }

    /// Reads the file from the application's resources, or says why nothing can be built from it.
    static SurfacesManifest read(File resDir, BuildRequest request) throws BuildException {
        File manifest = new File(resDir, "surfaces.json");
        if (!manifest.exists()) {
            throw new BuildException("This app uses com.codename1.surfaces but the project has "
                    + "no surfaces.json resource. Widget kinds must be declared at build time; "
                    + "add surfaces.json to src/main/resources, e.g.\n"
                    + "{\"appGroup\": \"group." + request.getPackageName() + "\",\n"
                    + " \"liveActivities\": true,\n"
                    + " \"kinds\": [{\"id\": \"delivery\", \"name\": \"Delivery\", "
                    + "\"description\": \"Track your order\", "
                    + "\"iosFamilies\": [\"small\", \"medium\"]}]}\n"
                    + "or disable the iOS widget extension with ios.surfaces.extension=false.");
        }
        Map<String, Object> parsed;
        try (InputStreamReader reader = new InputStreamReader(Files.newInputStream(manifest.toPath()),
                StandardCharsets.UTF_8)) {
            parsed = new JSONParser().parseJSON(reader);
        } catch (IOException ex) {
            throw new BuildException("Failed to parse surfaces.json", ex);
        }
        Object live = parsed.get("liveActivities");
        SurfacesManifest m = new SurfacesManifest(Boolean.TRUE.equals(live) || "true".equals(live),
                appGroup(request, parsed));
        Object kinds = parsed.get("kinds");
        if (kinds instanceof List) {
            for (Object kind : (List<?>) kinds) {
                if (kind instanceof Map) {
                    @SuppressWarnings("unchecked")
                    Map<String, Object> declared = (Map<String, Object>) kind;
                    m.kinds.add(kind(declared));
                }
            }
        }
        if (m.kinds.isEmpty() && !m.liveActivities) {
            throw new BuildException("surfaces.json declares neither widget kinds nor "
                    + "\"liveActivities\": true; there is nothing to build");
        }
        return m;
    }

    private static IOSWidgetExtensionBuilder.Kind kind(Map<String, Object> declared) throws BuildException {
        Object id = declared.get("id");
        if (!(id instanceof String) || !((String) id).matches("[a-z][a-z0-9_]*")) {
            throw new BuildException("surfaces.json widget kind ids must match "
                    + "[a-z][a-z0-9_]*; found: " + id);
        }
        IOSWidgetExtensionBuilder.Kind kind = new IOSWidgetExtensionBuilder.Kind((String) id);
        if (declared.get("name") instanceof String) {
            kind.setName((String) declared.get("name"));
        }
        if (declared.get("description") instanceof String) {
            kind.setDescription((String) declared.get("description"));
        }
        if (declared.get("preview") instanceof String) {
            kind.setPreviewName((String) declared.get("preview"));
        }
        // "families" is the portable spelling and "iosFamilies" the legacy one; the
        // shared reader picks between them so Android resolves a kind's families the
        // same way rather than parsing a key with "ios" in its name.
        List<String> families = SurfaceKindFamilies.read(declared);
        // Refused here as well as on Android, and for a worse failure than the one there.
        // A name this framework does not know is not a watch family, so the kind reads as
        // an iPhone surface -- and familiesSwift cannot map it either, so it falls back to
        // all three home-screen sizes. A typo therefore SHIPS three widgets the manifest
        // never asked for, rather than shipping none.
        for (String family : families) {
            if (!SurfaceKindFamilies.isKnown(family)) {
                throw new BuildException("Widget kind '" + kind.getId()
                        + "' in surfaces.json declares the family '" + family
                        + "', which is not one this framework knows. The watch families "
                        + "are watchCircular, watchRectangular, watchInline and "
                        + "watchCorner; the phone families are small, medium, large and "
                        + "lockscreen.");
            }
        }
        if (!families.isEmpty()) {
            kind.setIosFamilies(families);
        }
        return kind;
    }

    /// The app group: what the file says, else the hint, else the package's own.
    private static String appGroup(BuildRequest request, Map<String, Object> parsed) {
        Object own = parsed.get("appGroup");
        if (own instanceof String && ((String) own).length() > 0) {
            return (String) own;
        }
        String hint = request.getArg("ios.surfaces.appGroup", null);
        return hint != null && hint.length() > 0 ? hint : "group." + request.getPackageName();
    }

    List<IOSWidgetExtensionBuilder.Kind> kinds() {
        return kinds;
    }

    boolean liveActivities() {
        return liveActivities;
    }

    /// The app group as it is declared. Nothing uses it when no surface reaches a device, so a
    /// build asks for [#usableAppGroup] once it knows that one does.
    String appGroup() {
        return appGroup;
    }

    String usableAppGroup() throws BuildException {
        if (!appGroup.startsWith("group.")) {
            throw new BuildException("The surfaces app group must start with 'group.' (Apple "
                    + "requirement); found '" + appGroup + "' (from surfaces.json "
                    + "appGroup or the ios.surfaces.appGroup build hint)");
        }
        return appGroup;
    }

    /// Whether anything in the file can appear on an iPhone.
    boolean hasPhoneSurface() {
        boolean any = liveActivities;
        for (IOSWidgetExtensionBuilder.Kind kind : kinds) {
            any |= !IOSWidgetExtensionBuilder.isWatchOnly(kind);
        }
        return any;
    }

    /// Whether anything in the file can appear on a watch.
    boolean hasWatchSurface() {
        boolean any = false;
        for (IOSWidgetExtensionBuilder.Kind kind : kinds) {
            any |= IOSWidgetExtensionBuilder.hasWatchFamily(kind);
        }
        return any;
    }
}
