/*
 * Copyright (c) 2012, Codename One and/or its affiliates. All rights reserved.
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
package com.codename1.maven;

import org.apache.commons.io.IOUtils;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugin.MojoFailureException;
import org.apache.maven.plugins.annotations.Mojo;
import org.apache.maven.plugins.annotations.ResolutionScope;

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Properties;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import static com.codename1.maven.PathUtil.path;

/**
 * Generates the desktop SE wrapper (the {@code <MainName>Stub} class containing
 * the {@code main(String[])} that boots the Swing JFrame and instantiates the
 * Codename One {@code Lifecycle} subclass). This Mojo is the JavaSE analogue of
 * the stub generation that {@link com.codename1.builders.AndroidGradleBuilder}
 * and {@link com.codename1.builders.IPhoneBuilder} do for their respective
 * targets - taking values from {@code codenameone_settings.properties} (and
 * {@code codename1.arg.desktop.*} build hints) and emitting the platform's
 * entry-point class so the app-level project does not have to ship a
 * hand-maintained stub.
 *
 * <p>If the developer drops {@code javase/src/desktop/java/<pkg>/<MainName>Stub.java}
 * by hand it wins: this Mojo will skip generation, and the existing source-root
 * registration below picks it up. That makes the static file a complete
 * override - useful when an app needs custom Swing setup that's outside what
 * the build-hint surface covers.
 */
// COMPILE resolution, because the build hints declared as annotations on the main class
// are read off the compile classpath: the application's common module, compiled and
// annotation-processed before this platform module generates its sources.
@Mojo(name="generate-desktop-app-wrapper", requiresDependencyResolution = ResolutionScope.COMPILE)
public class GenerateDesktopAppWrapperMojo extends AbstractCN1Mojo {
    private static final String GENERATED_SOURCES_DIR = "cn1-desktop";

    @Override
    protected void executeImpl() throws MojoExecutionException, MojoFailureException {
        applyAnnotationBuildHints();
        warnAboutHostOnlyMedia();
        generateIcons();
        generateThemeConfiguration();
        generateStub();
        registerCustomStubSourceRoot();
    }

    /// Says, once per desktop jar build, that the jar will play media on this machine's
    /// platform alone.
    ///
    /// The project's class path carries ffmpeg for the machine that resolves it. A
    /// project with a `javase` module packages its desktop jar with the dependency and
    /// jar plugins straight from that class path, and its launch commands predate the
    /// property that widens it -- so nothing else would tell its author. A project
    /// without that module is packaged by `javase-executable-jar`, which resolves the
    /// other platforms itself.
    private void warnAboutHostOnlyMedia() {
        if (isHosting() || project == null) {
            return;
        }
        // An IDE's embedded Maven passes a launcher's properties to the session and
        // sets no system property, so both are asked.
        Properties user = getSession() == null ? null : getSession().getUserProperties();
        if ("true".equals(System.getProperty("cn1.ffmpeg.allPlatforms"))
                || (user != null && "true".equals(user.getProperty("cn1.ffmpeg.allPlatforms")))) {
            return;
        }
        boolean packaging = false;
        for (Object profile : project.getActiveProfiles()) {
            if (profile instanceof org.apache.maven.model.Profile
                    && "executable-jar".equals(((org.apache.maven.model.Profile) profile).getId())) {
                packaging = true;
            }
        }
        if (packaging) {
            getLog().warn("This desktop jar bundles ffmpeg for the platform it is being built on only. To play"
                    + " media on the other desktop platforms too, add -Dcn1.ffmpeg.allPlatforms=true to this"
                    + " command.");
        }
    }

    /// Overlays the hints declared as annotations (`@DesktopBuild(themeMode = ...)`,
    /// `@Build(nativeTheme = ...)`) onto the settings every value below is read from.
    ///
    /// The device builds and `cn1:run` have always applied them; this is the packaged
    /// desktop app's only chance to, because the app carries no settings file of its
    /// own -- whatever this goal bakes into the stub and codenameone-desktop.properties
    /// is all it ever reads. Without it every annotated desktop hint was silently
    /// dropped from a packaged app while the same project previewed correctly in the
    /// simulator. The merge is the device build's, so the precedence is too: -D over
    /// the annotation, and an annotation declared again in the properties file fails.
    void applyAnnotationBuildHints() throws MojoFailureException {
        if (properties == null || project == null) {
            return;
        }
        try {
            mergeAnnotationBuildHints(properties, project.getCompileClasspathElements());
        } catch (org.apache.maven.artifact.DependencyResolutionRequiredException ex) {
            throw new MojoFailureException("Cannot read the build hints declared as annotations: "
                    + ex.getMessage(), ex);
        }
    }

    // Written even when a custom/archetype stub suppresses source generation. Packaged apps
    // have no source settings file; JavaSEPort reads this beside the bundled NativeTheme.res.
    void generateThemeConfiguration() throws MojoExecutionException {
        Properties theme = new Properties();
        theme.setProperty("desktop.themeMode", arg("desktop.themeMode", sharedThemeModeDefault()));
        // Here and not in the stub, because the stub of the archetype is a custom one.
        if (Boolean.parseBoolean(arg("modernDefaults", "false").trim())) {
            theme.setProperty("modernDefaults", "true");
        }
        File output = new File(outputDirectory(), "codenameone-desktop.properties");
        try {
            Files.createDirectories(output.toPath().getParent());
            try (OutputStream stream = Files.newOutputStream(output.toPath())) {
                theme.store(stream, "Packaged desktop theme selection");
            }
        } catch (IOException ex) {
            throw new MojoExecutionException("Failed to write desktop theme configuration", ex);
        }
    }

    private void generateIcons() throws MojoExecutionException {
        String iconPath = properties.getProperty("codename1.icon");
        if (iconPath == null) {
            getLog().warn("codename1.icon not set in codenameone_settings.properties.  Skipping desktop app icon generation.");
            return;
        }
        File iconFile = new File(iconPath);
        if (!iconFile.isAbsolute()) {
            iconFile = new File(getCN1ProjectDir(), iconFile.getPath());
        }
        if (!iconFile.exists()) {
            getLog().warn("Icon file "+iconFile+" not found.  Skipping desktop app icon generation.");
            return;
        }
        File outputDir = outputDirectory();
        if (!outputDir.exists()) {
            outputDir.mkdirs();
        }
        try (FileInputStream fis = new FileInputStream(iconFile)) {
            getLog().debug("Creating Application Icons");
            BufferedImage iconImage = ImageIO.read(fis);
            createIconFile(new File(outputDir, "applicationIconImage_16x16.png"), iconImage, 16, 16);
            createIconFile(new File(outputDir, "applicationIconImage_20x20.png"), iconImage, 20, 20);
            createIconFile(new File(outputDir, "applicationIconImage_32x32.png"), iconImage, 32, 32);
            createIconFile(new File(outputDir, "applicationIconImage_40x40.png"), iconImage, 40, 40);
            createIconFile(new File(outputDir, "applicationIconImage_64x64.png"), iconImage, 64, 64);
        } catch (IOException ex) {
            throw new MojoExecutionException("Failed to generate icons", ex);
        }
    }

    /// Where the icons and the desktop properties go: the module's classes, or, when
    /// `common` stands in for a missing `javase` module, a directory of their own that
    /// the desktop jar and the desktop run add. Never `common`'s own classes, which
    /// every device build uploads.
    private File outputDirectory() {
        return isHosting() ? hostedDesktopResourcesDir() : new File(project.getBuild().getOutputDirectory());
    }

    /// The directory a hand-written stub is read from: `src/desktop/java` of the
    /// `javase` module, which a hosted build finds at the same place under the root.
    private File customStubSourceRoot() {
        File base = isHosting() ? new File(getCN1ProjectDir().getParentFile(), "javase") : project.getBasedir();
        return new File(base, path("src", "desktop", "java"));
    }

    private void registerCustomStubSourceRoot() {
        File wrapperSources = customStubSourceRoot();
        // A hosted build compiles the stub with the rest of the JavaSE native code
        // (compile-javase-natives); in common's own compile it would need the JavaSE port.
        if (wrapperSources.exists() && !isHosting()) {
            project.addCompileSourceRoot(wrapperSources.getAbsolutePath());
        }
    }

    private void generateStub() throws MojoExecutionException {
        String packageName = properties.getProperty("codename1.packageName");
        String mainName = properties.getProperty("codename1.mainName");
        if (packageName == null || mainName == null) {
            getLog().warn("codename1.packageName or codename1.mainName not set in codenameone_settings.properties. Skipping desktop stub generation.");
            return;
        }

        // If the developer hand-rolls a stub under src/desktop/java/<pkg>/<MainName>Stub.java
        // treat it as a full override and skip generation - the source root that
        // registerCustomStubSourceRoot adds will pick it up.
        String packagePath = packageName.replace('.', File.separatorChar);
        File customStub = new File(customStubSourceRoot(), path(packagePath, mainName + "Stub.java"));
        File generatedRoot = new File(project.getBuild().getDirectory(),
                path("generated-sources", GENERATED_SOURCES_DIR));
        if (customStub.exists()) {
            getLog().info("Custom desktop stub found at " + customStub.getAbsolutePath() + " - skipping generation.");
            // A stub generated before the custom one appeared would otherwise still be
            // compiled beside it (compile-javase-natives reads the generated directory),
            // two definitions of one class, until a clean.
            File stale = new File(generatedRoot, path(packagePath, mainName + "Stub.java"));
            if (stale.isFile() && !stale.delete()) {
                throw new MojoExecutionException("Could not delete the obsolete generated stub " + stale);
            }
            return;
        }
        File generatedPkgDir = new File(generatedRoot, packagePath);
        generatedPkgDir.mkdirs();
        File generatedStub = new File(generatedPkgDir, mainName + "Stub.java");

        String template;
        try (InputStream in = getClass().getResourceAsStream("desktop-app-stub-template.java")) {
            if (in == null) {
                throw new MojoExecutionException("Could not load desktop-app-stub-template.java resource from plugin jar.");
            }
            template = IOUtils.toString(in, StandardCharsets.UTF_8);
        } catch (IOException ex) {
            throw new MojoExecutionException("Failed to read desktop stub template", ex);
        }

        String stubSource = applyTemplate(template, packageName, mainName);

        try {
            Files.write(generatedStub.toPath(), stubSource.getBytes(StandardCharsets.UTF_8));
            getLog().info("Generated desktop stub: " + generatedStub.getAbsolutePath());
        } catch (IOException ex) {
            throw new MojoExecutionException("Failed to write generated desktop stub " + generatedStub, ex);
        }

        if (!isHosting()) {
            project.addCompileSourceRoot(generatedRoot.getAbsolutePath());
        }
    }

    // package-private for unit testing the build-hint -> generated-stub substitution
    String applyTemplate(String template, String packageName, String mainName) {
        // Default APP_TITLE to displayName; fall back to mainName so we never inject an empty literal.
        String displayName = properties.getProperty("codename1.displayName", mainName);
        String appTitle = arg("desktop.title", displayName);
        String appVersion = properties.getProperty("codename1.version", "1.0");

        String width = arg("desktop.width", "800");
        String height = arg("desktop.height", "600");
        String resizable = arg("desktop.resizable", "true");
        String fullscreen = arg("desktop.fullscreen", "false");
        String adaptToRetina = arg("desktop.adaptToRetina", "true");
        String titleBar = arg("desktop.titleBar", "native");
        String interactiveScrollbars = arg("desktop.interactiveScrollbars", "true");

        String result = template;
        result = result.replace("__PACKAGE__", packageName);
        result = result.replace("__MAIN_NAME__", mainName);
        result = result.replace("__APP_TITLE__", escapeJavaStringLiteral(appTitle));
        result = result.replace("__APP_VERSION__", escapeJavaStringLiteral(appVersion));
        result = result.replace("__APP_WIDTH__", sanitizeInt(width, "800"));
        result = result.replace("__APP_HEIGHT__", sanitizeInt(height, "600"));
        result = result.replace("__APP_RESIZEABLE__", sanitizeBoolean(resizable, true));
        result = result.replace("__APP_FULLSCREEN__", sanitizeBoolean(fullscreen, false));
        result = result.replace("__APP_ADAPT_TO_RETINA__", sanitizeBoolean(adaptToRetina, true));
        result = result.replace("__APP_DESKTOP_TITLEBAR__", sanitizeTitleBarMode(titleBar));
        result = result.replace("__APP_DESKTOP_INTERACTIVE_SCROLLBARS__", sanitizeBoolean(interactiveScrollbars, true));
        // A desktop wrapper is only ever generated from a Maven project, so the compatibility
        // default for Ant projects does not apply here: the portable contract is the default and
        // the hint is only carried through when it was set explicitly.
        result = result.replace("__DB_LEGACY__", sanitizeBoolean(
                properties.getProperty("codename1.arg.db.legacy"), false));
        return result;
    }

    private String sanitizeTitleBarMode(String value) {
        if (value != null) {
            String trimmed = value.trim().toLowerCase();
            if ("native".equals(trimmed) || "custom".equals(trimmed) || "toolbar".equals(trimmed)) {
                return trimmed;
            }
        }
        getLog().warn("Invalid desktop.titleBar build hint: '" + value + "'. Using 'native'.");
        return "native";
    }

    /// What `desktop.themeMode` resolves to when the project does not set it.
    ///
    /// The cross-platform `nativeTheme` hint selects the mobile themes, and only its
    /// `native` value also asks for the desktop one -- `modern` deliberately does not,
    /// because it shipped years before the desktop themes existed and an application
    /// that set it for its phone builds never asked for its desktop screens to move.
    /// Every other value, and no value at all, leaves the desktop on what it has always
    /// had.
    ///
    /// Resolved here rather than at runtime because this file IS the packaged answer:
    /// a packaged desktop app has no codenameone_settings.properties to read the shared
    /// hint back out of.
    private String sharedThemeModeDefault() {
        String shared = arg("nativeTheme", arg("cn1.nativeTheme", null));
        return "native".equalsIgnoreCase(shared) ? "native" : "legacy";
    }

    private String arg(String name, String defaultValue) {
        String v = properties.getProperty("codename1.arg." + name);
        return (v == null || v.isEmpty()) ? defaultValue : v;
    }

    private String sanitizeInt(String value, String fallback) {
        try {
            return String.valueOf(Integer.parseInt(value.trim()));
        } catch (NumberFormatException ex) {
            getLog().warn("Invalid integer in desktop build hint: '" + value + "'. Using " + fallback + ".");
            return fallback;
        }
    }

    private String sanitizeBoolean(String value, boolean fallback) {
        if (value == null) return String.valueOf(fallback);
        String trimmed = value.trim().toLowerCase();
        if ("true".equals(trimmed) || "false".equals(trimmed)) {
            return trimmed;
        }
        getLog().warn("Invalid boolean in desktop build hint: '" + value + "'. Using " + fallback + ".");
        return String.valueOf(fallback);
    }

    private String escapeJavaStringLiteral(String s) {
        if (s == null) return "";
        StringBuilder out = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '\\': out.append("\\\\"); break;
                case '"':  out.append("\\\""); break;
                case '\n': out.append("\\n"); break;
                case '\r': out.append("\\r"); break;
                case '\t': out.append("\\t"); break;
                default:
                    out.append(c);
            }
        }
        return out.toString();
    }

    private void createIconFile(File f, BufferedImage icon, int w, int h) throws IOException {
        ImageIO.write(getScaledInstance(icon, w, h), "png", f);
    }

    private BufferedImage getScaledInstance(BufferedImage img,
                                              int targetWidth,
                                              int targetHeight) {
        BufferedImage ret = (BufferedImage) img;
        int w, h;
        // Use multi-step technique: start with original size, then
        // scale down in multiple passes with drawImage()
        // until the target size is reached
        w = img.getWidth();
        h = img.getHeight();

        if (w < targetWidth && h < targetHeight) {
            BufferedImage b = new BufferedImage(targetWidth, targetHeight, img.getType());
            Graphics2D g2d = b.createGraphics();
            g2d.drawImage(img, 0, 0, targetWidth, targetHeight, null);
            g2d.dispose();
            return b;
        }

        do {
            if (w > targetWidth) {
                w /= 2;
                if (w < targetWidth) {
                    w = targetWidth;
                }
            }

            if (h > targetHeight) {
                h /= 2;
                if (h < targetHeight) {
                    h = targetHeight;
                }
            }

            BufferedImage tmp = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
            Graphics2D g2 = tmp.createGraphics();
            g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            g2.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            g2.drawImage(ret, 0, 0, w, h, null);
            g2.dispose();

            ret = tmp;
        } while (w != targetWidth || h != targetHeight);

        return ret;
    }

}
