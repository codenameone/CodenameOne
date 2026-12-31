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
package com.codename1.gradle;

import com.codename1.build.BuildExecutionException;
import com.codename1.gradle.tasks.Cn1Task;
import com.codename1.maven.CodenameOneLogin;
import com.codename1.maven.DesktopTool;
import com.codename1.project.ProjectDescriptor;
import com.codename1.project.ProjectLayout;
import org.gradle.api.GradleException;
import org.gradle.api.Project;
import org.gradle.api.artifacts.Configuration;
import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.provider.Property;
import org.gradle.api.provider.Provider;
import org.gradle.api.tasks.Classpath;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.Optional;
import org.gradle.api.tasks.SourceSet;
import org.gradle.api.tasks.TaskAction;
import org.gradle.work.DisableCachingByDefault;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Properties;

/// `settings`, `guibuilder`, `gameBuilder` and `certificateWizard`: the desktop
/// tools, bound to this project.
///
/// The same tools, launched the same way ([DesktopTool]), as the Maven goals.
/// The binding they read is the project descriptor with the tool's own keys
/// added, so each tool knows it is editing a Gradle project -- which is how
/// Settings, for one, adds a cn1lib to `build.gradle.kts` rather than a pom.
final class ToolSupport {
    private ToolSupport() {
    }

    /// The device push tasks. The tool jar is a detached configuration: its
    /// file collection resolves when the task runs, never at configuration.
    private static void registerPush(Project project, SourceSet main, String name, boolean stop,
                                     String description) {
        org.gradle.api.artifacts.Configuration tool = project.getConfigurations().detachedConfiguration(
                project.getDependencies().create(
                        PluginInfo.GROUP + ":codenameone-parparvm:" + PluginInfo.version()));
        tool.setTransitive(false);
        project.getTasks().register(name, com.codename1.gradle.tasks.PushToDeviceTask.class, t -> {
            t.setGroup(AppSupport.GROUP);
            t.setDescription(description);
            t.getStop().set(stop);
            t.getFrameworkVersion().set(PluginInfo.version());
            t.getToolClasspath().from(tool);
            t.getPort().set(project.getProviders().gradleProperty("cn1.push.port"));
            t.getDevice().set(project.getProviders().gradleProperty("cn1.push.device"));
            t.getLan().set(project.getProviders().gradleProperty("cn1.push.lan"));
            if (!stop) {
                t.dependsOn(main.getClassesTaskName());
                t.getClassDirs().from(main.getOutput().getClassesDirs());
                t.getSourceDirs().from(project.provider(() -> main.getAllJava().getSrcDirs()));
                // A Python application's .py files, shown and edited on the
                // device; the generated Java beside them is in the source set.
                t.getSourceDirs().from(project.provider(() -> AppSupport.pythonDirectory(
                        project.findProperty(AppSupport.PYTHON_SOURCE_DIR_PROPERTY), project.getProjectDir())));
                t.getMainClass().set(project.getProviders().gradleProperty("cn1.push.main"));
                t.getLibraries().set(project.provider(() -> pushLibraries(project, false)));
                t.getLibrarySources().set(project.provider(() -> pushLibraries(project, true)));
            }
        });
    }

    /// The store listing tasks, the twins of `cn1:metadata-init` and `cn1:metadata-push`.
    private static void registerMetadata(Project project, ProjectLayout layout, String name, boolean push,
                                         String description) {
        project.getTasks().register(name, com.codename1.gradle.tasks.StoreMetadataTask.class, t -> {
            t.setGroup(AppSupport.GROUP);
            t.setDescription(description);
            t.getPush().set(push);
            t.getStore().set(project.getProviders().gradleProperty("store"));
            t.getLocale().set(project.getProviders().gradleProperty("locale"));
            t.getMetadataDir().set(project.getProviders().gradleProperty("metadataDir").map(project::file)
                    .orElse(new File(layout.projectDir(), "cn1-metadata")));
            t.getPackageName().set(project.getProviders().gradleProperty("package")
                    .orElse(project.provider(() -> AppSettings.read(layout.settingsFile())
                            .getProperty("codename1.packageName"))));
            t.getToken().set(project.getProviders().gradleProperty("token"));
            t.getBaseUrl().set(project.getProviders().gradleProperty("baseUrl"));
            t.getOutputs().upToDateWhen(x -> false);
        });
    }

    /// The App Store Optimization tasks, the twins of `cn1:aso-track` and `cn1:aso-report`.
    private static void registerAso(Project project, ProjectLayout layout, String name, boolean track,
                                    String description) {
        project.getTasks().register(name, com.codename1.gradle.tasks.StoreAsoTask.class, t -> {
            t.setGroup(AppSupport.GROUP);
            t.setDescription(description);
            t.getTrack().set(track);
            t.getStore().set(project.getProviders().gradleProperty("store"));
            t.getCountry().set(project.getProviders().gradleProperty("country"));
            t.getTerms().set(project.getProviders().gradleProperty("terms"));
            t.getCompetitors().set(project.getProviders().gradleProperty("competitors"));
            t.getDays().set(project.getProviders().gradleProperty("days"));
            t.getOutputFile().set(project.getLayout().getBuildDirectory().file("cn1-aso/insights.json")
                    .map(f -> f.getAsFile()));
            t.getPackageName().set(project.getProviders().gradleProperty("package")
                    .orElse(project.provider(() -> AppSettings.read(layout.settingsFile())
                            .getProperty("codename1.packageName"))));
            t.getToken().set(project.getProviders().gradleProperty("token"));
            t.getBaseUrl().set(project.getProviders().gradleProperty("baseUrl"));
            t.getOutputs().upToDateWhen(x -> false);
        });
    }

    static void register(Project project, ProjectLayout layout, SourceSet main, CodenameOneExtension ext,
                         Provider<Map<String, String>> userProperties) {
        // Evaluated when the task runs, after the build script has had its say
        // about the source directories.
        Provider<List<String>> roots = project.provider(() -> sourceRoots(main));
        Provider<String> javaRoot = project.provider(() -> primaryJavaRoot(main, layout).getAbsolutePath());
        Provider<String> encoding = AppSupport.javaEncoding(project, main);
        project.getTasks().register("cn1DeployDevice", com.codename1.gradle.tasks.DeployDeviceTask.class, t -> {
            t.setGroup(AppSupport.GROUP);
            t.setDescription("Copies the native Linux build to a device over SSH and runs it as a service.");
        });
        project.getTasks().register("cn1RunOnDevice", com.codename1.gradle.tasks.DeployDeviceTask.class, t -> {
            t.setGroup(AppSupport.GROUP);
            t.setDescription("Builds the native Linux executable locally, deploys it to a device over SSH and"
                    + " follows its log.");
            t.dependsOn(AppSupport.LINUX_LOCAL_BUILD_TASK);
            t.setFollowLogsByDefault(true);
        });
        registerPush(project, main, "cn1Push", false,
                "Runs the compiled app in Codename One Instant on a device (-Pcn1.push.lan for Wi-Fi).");
        registerPush(project, main, "cn1PushStop", true,
                "Stops the program Codename One Instant is running on a device.");
        registerMetadata(project, layout, "cn1MetadataInit", false,
                "Scaffolds cn1-metadata, the store listing text and screenshots (-Pstore, -Plocale).");
        registerMetadata(project, layout, "cn1MetadataPush", true,
                "Sends cn1-metadata to the build cloud; the next store submission applies it.");
        project.getTasks().register("cn1LaunchpadPublish", com.codename1.gradle.tasks.LaunchpadPublishTask.class, t -> {
            t.setGroup(AppSupport.GROUP);
            t.setDescription("Sends launchpad/site.json to the build cloud as a launch site (-Plive=true publishes).");
            t.getSiteFile().set(project.getProviders().gradleProperty("siteFile").map(project::file)
                    .orElse(new File(layout.projectDir(), com.codename1.maven.LaunchpadPublisher.SITE_FILE)));
            t.getTitle().set(project.provider(() -> AppSettings.read(layout.settingsFile())
                    .getProperty("codename1.displayName")));
            t.getPackageName().set(project.provider(() -> AppSettings.read(layout.settingsFile())
                    .getProperty("codename1.packageName")));
            // A bare -Plive is an empty string; it means true, as a bare -Dlive does for Maven.
            t.getLive().set(project.getProviders().gradleProperty("live")
                    .map(v -> v.trim().isEmpty() || Boolean.parseBoolean(v.trim())));
            t.getToken().set(project.getProviders().gradleProperty("token"));
            t.getBaseUrl().set(project.getProviders().gradleProperty("baseUrl"));
            t.getOutputs().upToDateWhen(x -> false);
        });
        project.getTasks().register("cn1InstallLink", com.codename1.gradle.tasks.InstallLinkTask.class, t -> {
            t.setGroup(AppSupport.GROUP);
            t.setDescription("Updates the app's cn1.co install link from its install.* build hints and saves the QR"
                    + " code.");
            t.getSettingsFile().set(layout.settingsFile());
            t.getUserProperties().set(userProperties);
            t.getQrFile().set(project.getProviders().gradleProperty("qrFile").map(project::file)
                    .orElse(project.getLayout().getBuildDirectory()
                            .file(com.codename1.maven.InstallLinkPublisher.QR_FILE)
                            .map(f -> f.getAsFile())));
            t.getToken().set(project.getProviders().gradleProperty("token"));
            t.getBaseUrl().set(project.getProviders().gradleProperty("baseUrl"));
            t.getOutputs().upToDateWhen(x -> false);
        });
        registerAso(project, layout, "cn1AsoTrack", true,
                "Tracks store search keywords and competitors in the build cloud (-Pterms, -Pcompetitors).");
        registerAso(project, layout, "cn1AsoReport", false,
                "Prints the App Store Optimization report and writes build/cn1-aso/insights.json.");
        project.getTasks().register("cn1DeviceLogs", com.codename1.gradle.tasks.DeviceLogsTask.class, t -> {
            t.setGroup(AppSupport.GROUP);
            t.setDescription("Follows the log of the app's service on a device.");
        });
        register(project, layout, ext, userProperties, roots, javaRoot, encoding, "settings",
                DesktopTool.SETTINGS, "Opens Codename One Settings for this project");
        register(project, layout, ext, userProperties, roots, javaRoot, encoding, "guibuilder",
                DesktopTool.GUI_BUILDER, "Opens the Codename One GUI Builder for this project");
        register(project, layout, ext, userProperties, roots, javaRoot, encoding, "gameBuilder",
                DesktopTool.GAME_BUILDER, "Opens the Codename One Game Builder for this project");
        register(project, layout, ext, userProperties, roots, javaRoot, encoding, "certificateWizard",
                DesktopTool.CERTIFICATE_WIZARD,
                "Opens the iOS Certificate Wizard for this project");
        register(project, layout, ext, userProperties, roots, javaRoot, encoding, "visualize",
                DesktopTool.CODE_VISUALIZER,
                "Opens the Code Visualizer on this project; -Pcodevisualizer.base=<rev> also shows the branch's changes");
        register(project, layout, ext, userProperties, roots, javaRoot, encoding, "dbstudio",
                DesktopTool.DB_STUDIO,
                "Opens DB Studio on this project's ORM mapping; -Pdbstudio.url=<jdbc-url> adds the database");
        project.getTasks().withType(ToolTask.class).named("dbstudio").configure(t -> {
            t.dependsOn(main.getClassesTaskName());
            t.getClassDirs().from(main.getOutput().getClassesDirs());
            t.getCompileClasspath().from(main.getCompileClasspath());
            t.getDbUrl().set(project.getProviders().gradleProperty("dbstudio.url"));
            t.getDbUser().set(project.getProviders().gradleProperty("dbstudio.user"));
            t.getDialects().set(project.getProviders().gradleProperty("dbstudio.dialects"));
            t.getToolClasspath().from(driver(project));
        });
        register(project, layout, ext, userProperties, roots, javaRoot, encoding, "advisor",
                DesktopTool.APP_ADVISOR,
                "Opens the App Advisor: permissions, build hints and store rules; -Padvisor.headless=true prints the"
                        + " review and fails at -Padvisor.failOn=blocker|warning|note|never");
        project.getTasks().withType(ToolTask.class).named("advisor")
                .configure(t -> configureAdvisor(project, main, t));
        registerUiDiff(project, main);
        project.getTasks().register("cn1DbCheck", DbCheckTask.class, t -> {
            t.setGroup(AppSupport.GROUP);
            t.setDescription("Checks the ORM mapping against every target engine and fails on findings"
                    + " (-Pdbstudio.failOn=error|warning|info|never)");
            t.dependsOn(main.getClassesTaskName());
            t.getClassDirs().from(main.getOutput().getClassesDirs());
            t.getCompileClasspath().from(main.getCompileClasspath());
            t.getProjectDir().set(project.getProjectDir().getAbsolutePath());
            org.gradle.api.artifacts.Configuration analyzer = project.getConfigurations().detachedConfiguration(
                    project.getDependencies().create(PluginInfo.GROUP + ":"
                            + com.codename1.maven.DbStudioSupport.ANALYZER_ARTIFACT + ":" + PluginInfo.version()));
            t.getAnalyzerClasspath().from(analyzer);
            t.getAnalyzerClasspath().from(driver(project));
            t.getDbUrl().set(project.getProviders().gradleProperty("dbstudio.url"));
            t.getDbUser().set(project.getProviders().gradleProperty("dbstudio.user"));
            t.getDialects().set(project.getProviders().gradleProperty("dbstudio.dialects"));
            t.getFailOn().set(project.getProviders().gradleProperty("dbstudio.failOn").orElse("error"));
            t.getOutputs().upToDateWhen(x -> false);
        });
    }

    /// `cn1UiDiff`, the twin of `cn1:ui-diff`. The current side is compiled by this build, whose
    /// class path is handed on: a second Gradle in the same project directory would wait for the
    /// first one's locks. The base revision is a directory of its own and builds itself.
    private static void registerUiDiff(Project project, SourceSet main) {
        project.getTasks().register("cn1UiDiff", UiDiffTask.class, t -> {
            t.setGroup(AppSupport.GROUP);
            t.setDescription("Compares every screen with a base revision, side by side"
                    + " (-Pcn1.uidiff.base=<rev>, -Pcn1.uidiff.expect=<screens>|none)");
            boolean marks = com.codename1.maven.UiDiffSupport.isOfCaptures(
                    project.getProviders().gradleProperty("cn1.uidiff.before").getOrNull(),
                    project.getProviders().gradleProperty("cn1.uidiff.after").getOrNull());
            t.getCapturesOnly().set(marks);
            // Two captures that exist are compared as they are, also while the sources do not compile.
            if (!marks) {
                t.dependsOn(main.getClassesTaskName());
                t.getClassDirs().from(main.getOutput().getClassesDirs());
                t.getAppClasspath().from(main.getRuntimeClasspath(), main.getCompileClasspath(),
                        project.getConfigurations().getByName("cn1Simulator"));
            }
            t.getRootDir().set(project.getRootDir().getAbsolutePath());
            t.getWorkDir().set(project.getLayout().getBuildDirectory().dir("cn1-ui-diff-task")
                    .map(d -> d.getAsFile().getAbsolutePath()));
            t.getEngineClasspath().from(project.getConfigurations().detachedConfiguration(
                    project.getDependencies().create(PluginInfo.GROUP + ":"
                            + com.codename1.maven.UiDiffSupport.ENGINE_ARTIFACT + ":" + PluginInfo.version())));
            for (String name : com.codename1.maven.UiDiffSupport.OPTIONS) {
                t.getOptions().put(name, project.getProviders().gradleProperty("cn1.uidiff." + name).orElse(""));
            }
            // Of several applications in one build, this task is about the one it belongs to.
            String own = project.getRootDir().toPath().relativize(project.getProjectDir().toPath()).toString();
            if (own.length() > 0 && !own.startsWith("..")
                    && new File(project.getProjectDir(), "codenameone_settings.properties").isFile()) {
                t.getOptions().put("module", own);
            }
            // The base is built by a Gradle of its own, which is to do what this one does.
            List<String> args = new ArrayList<String>();
            org.gradle.StartParameter given = project.getGradle().getStartParameter();
            if (given.isOffline()) {
                args.add("--offline");
            }
            args.add("--gradle-user-home");
            args.add(given.getGradleUserHomeDir().getAbsolutePath());
            for (File script : given.getInitScripts()) {
                args.add("--init-script");
                args.add(script.getAbsolutePath());
            }
            for (Map.Entry<String, String> p : given.getSystemPropertiesArgs().entrySet()) {
                args.add("-D" + p.getKey() + "=" + p.getValue());
            }
            for (Map.Entry<String, String> p : given.getProjectProperties().entrySet()) {
                if (!p.getKey().startsWith("cn1.uidiff.")) {
                    args.add("-P" + p.getKey() + "=" + p.getValue());
                }
            }
            t.getBuildArgs().set(args);
            t.getOutputs().upToDateWhen(x -> false);
        });
    }

    /// The jars of the runtime class path a build puts into the application. The provider carries the
    /// tasks that build the jars of this build's own projects. Not lenient: a library that cannot be
    /// resolved would be left out of the review without a word.
    private static Provider<List<File>> mergedLibraries(Project project, SourceSet main) {
        return project.getConfigurations().getByName(main.getRuntimeClasspathConfigurationName()).getIncoming()
                .getArtifacts().getResolvedArtifacts().map(ToolSupport::merged);
    }

    private static List<File> merged(java.util.Set<org.gradle.api.artifacts.result.ResolvedArtifactResult> artifacts) {
        List<File> out = new ArrayList<File>();
        for (org.gradle.api.artifacts.result.ResolvedArtifactResult a : artifacts) {
            org.gradle.api.artifacts.component.ComponentIdentifier id = a.getId().getComponentIdentifier();
            if (!(id instanceof org.gradle.api.artifacts.component.ModuleComponentIdentifier)
                    || com.codename1.maven.AdvisorSupport.isMerged(
                            ((org.gradle.api.artifacts.component.ModuleComponentIdentifier) id).getGroup(),
                            ((org.gradle.api.artifacts.component.ModuleComponentIdentifier) id).getModule())) {
                out.add(a.getFile());
            }
        }
        return out;
    }

    /// The App Advisor's options, and which program they need: without the window only the engine is
    /// resolved, so a CI job downloads no desktop runtime.
    private static void configureAdvisor(Project project, SourceSet main, ToolTask t) {
        t.dependsOn(main.getClassesTaskName());
        // The whole output and not only the classes: the builders read surfaces.json, and a Unity
        // project's translated scripts are in a directory of their own beside the classes.
        t.getClassDirs().from(main.getOutput());
        t.getCompileClasspath().from(mergedLibraries(project, main));
        java.util.Map<String, String> options = new java.util.HashMap<String, String>();
        for (String name : com.codename1.maven.AdvisorSupport.NAMES) {
            String v = project.getProviders().gradleProperty("advisor." + name).getOrNull();
            if (v != null) {
                options.put(name, v);
            }
        }
        t.getAdvisorOptions().set(options);
        t.getPythonSources().set(project.provider(() -> AppSupport.pythonDirectory(
                project.findProperty(AppSupport.PYTHON_SOURCE_DIR_PROPERTY), project.getProjectDir()).getAbsolutePath()));
        t.getCompiledWith().from(main.getCompileClasspath());
        boolean headless;
        try {
            headless = com.codename1.maven.AdvisorSupport.isHeadless(
                    project.getProviders().gradleProperty("advisor.headless").getOrNull(), options);
        } catch (BuildExecutionException ex) {
            throw new GradleException(ex.getMessage(), ex);
        }
        t.getHeadless().set(headless);
        if (headless) {
            t.getToolClasspath().setFrom(project.getConfigurations().detachedConfiguration(
                    project.getDependencies().create(PluginInfo.GROUP + ":"
                            + com.codename1.maven.AdvisorSupport.ENGINE_ARTIFACT + ":" + PluginInfo.version())));
        }
    }

    /// The JDBC drivers `-Pdbstudio.url` and the databases the application's own
    /// configuration names need, resolved only when a task that reads them runs.
    private static Provider<Object> driver(Project project) {
        return project.provider(() -> {
            java.util.List<String> urls = new java.util.ArrayList<String>();
            String given = project.getProviders().gradleProperty("dbstudio.url").getOrNull();
            if (given != null) {
                urls.add(given);
            }
            for (com.codename1.maven.DbDatasources.Source s
                    : com.codename1.maven.DbDatasources.discover(project.getRootDir())) {
                urls.add(s.jdbcUrl);
            }
            java.util.Map<String, org.gradle.api.artifacts.Dependency> deps
                    = new java.util.LinkedHashMap<String, org.gradle.api.artifacts.Dependency>();
            for (String u : urls) {
                String[] d = com.codename1.maven.DbStudioSupport.driverFor(u);
                if (d != null && !deps.containsKey(d[1])) {
                    deps.put(d[1], project.getDependencies().create(d[0] + ":" + d[1] + ":" + d[2]));
                }
            }
            if (deps.isEmpty()) {
                return java.util.Collections.emptyList();
            }
            return project.getConfigurations().detachedConfiguration(
                    deps.values().toArray(new org.gradle.api.artifacts.Dependency[0]));
        });
    }

    /// The Gradle property that names the port a tool serves its MCP tools on, the
    /// `-P` twin of the `-D` property `cn1:guibuilder` and `cn1:visualize` forward,
    /// or null for a tool that serves none.
    static String mcpPortProperty(DesktopTool tool) {
        if (tool == DesktopTool.GUI_BUILDER) {
            return "guibuilder.mcp.port";
        }
        if (tool == DesktopTool.CODE_VISUALIZER) {
            return "codevisualizer.mcp.port";
        }
        if (tool == DesktopTool.DB_STUDIO) {
            return "dbstudio.mcp.port";
        }
        if (tool == DesktopTool.APP_ADVISOR) {
            return "advisor.mcp.port";
        }
        return null;
    }

    /// The main source set's Java and Kotlin directories as the build resolved
    /// them, a `sourceSets { }` block included. Settings treats the descriptor's
    /// roots as the whole compiled-source set, so the conventional layout's alone
    /// would hide a relocated main class and its annotations from it.
    /// Where a tool writes the Java it generates: the conventional directory while
    /// the source set still compiles it, else the source set's first own Java
    /// directory (not one generated under the build directory), so the output is
    /// compiled.
    static File primaryJavaRoot(SourceSet main, ProjectLayout layout) {
        return primaryRoot(main.getJava().getSrcDirs(), layout.javaSourceDir(), layout);
    }

    /// Of a source set's Java directories: `conventional` while it is one of
    /// them, else the first not generated under the build directory, else
    /// `conventional`.
    static File primaryRoot(java.util.Set<File> dirs, File conventionalDir, ProjectLayout layout) {
        File conventional = conventionalDir.getAbsoluteFile();
        for (File dir : dirs) {
            if (dir.getAbsoluteFile().equals(conventional)) {
                return conventional;
            }
        }
        String build = layout.buildDir().getAbsolutePath() + File.separator;
        for (File dir : dirs) {
            if (!dir.getAbsolutePath().startsWith(build)) {
                return dir.getAbsoluteFile();
            }
        }
        return conventional;
    }

    static List<String> sourceRoots(SourceSet main) {
        java.util.LinkedHashSet<String> roots = new java.util.LinkedHashSet<String>();
        for (File dir : main.getJava().getSrcDirs()) {
            roots.add(dir.getAbsolutePath());
        }
        Object kotlin = main.getExtensions().findByName("kotlin");
        if (kotlin instanceof org.gradle.api.file.SourceDirectorySet) {
            for (File dir : ((org.gradle.api.file.SourceDirectorySet) kotlin).getSrcDirs()) {
                roots.add(dir.getAbsolutePath());
            }
        }
        return new ArrayList<String>(roots);
    }

    private static void register(Project project, ProjectLayout layout, CodenameOneExtension ext,
                                 Provider<Map<String, String>> userProperties, Provider<List<String>> sourceRoots,
                                 Provider<String> javaRoot, Provider<String> encoding, String name, DesktopTool tool,
                                 String description) {
        final Configuration classpath = AppSupport.resolvable(project, "cn1Tool"
                + name.substring(0, 1).toUpperCase(java.util.Locale.ROOT) + name.substring(1),
                "The " + tool.displayName());
        // The tools are Codename One applications, so they run on the JavaSE port,
        // but their published poms carry codenameone-javase in TEST scope only.
        // Maven's legacy resolver, which the cn1: goals use, ignores scopes and
        // picks it up by accident; Gradle honours them and would start the tool
        // without the port (NoClassDefFoundError: JavaSEPort). Declared here.
        AppSupport.addFramework(project, classpath.getName(), ext.getVersion(), tool.artifactId(),
                "codenameone-javase");
        project.getTasks().register(name, ToolTask.class, t -> {
            AppSupport.common(t, project, layout, ext, userProperties);
            t.setDescription(description);
            t.getToolName().set(name);
            t.getSourceRoots().set(sourceRoots);
            t.getJavaSourceDir().set(javaRoot);
            t.getSourceEncoding().set(encoding);
            t.getToolClasspath().from(classpath);
            t.getDetached().set(project.getProviders().gradleProperty("spawn").map(Boolean::parseBoolean)
                    .orElse(Boolean.TRUE));
            t.getInitialForm().set(project.getProviders().gradleProperty("className"));
            t.getBase().set(project.getProviders().gradleProperty("codevisualizer.base"));
            String portProperty = mcpPortProperty(tool);
            if (portProperty != null) {
                t.getMcpPort().set(project.getProviders().gradleProperty(portProperty));
            }
            t.getToken().set(project.getProviders().gradleProperty("token"));
            t.getUser().set(project.getProviders().gradleProperty("user"));
            t.getBaseUrl().set(project.getProviders().gradleProperty("baseUrl")
                    .orElse("https://cloud.codenameone.com"));
            t.getOutputs().upToDateWhen(x -> false);
        });
    }

    /// See [ToolSupport].
    @DisableCachingByDefault(because = "Opens a desktop tool")
    public abstract static class ToolTask extends Cn1Task {
        /// Which tool: settings, guibuilder, gameBuilder or certificateWizard.
        @Input
        public abstract Property<String> getToolName();

        /// The tool and its runtime.
        @Classpath
        public abstract ConfigurableFileCollection getToolClasspath();

        /// The main source set's source directories; see [ToolSupport#sourceRoots].
        @Input
        public abstract org.gradle.api.provider.ListProperty<String> getSourceRoots();

        /// compileJava's source encoding, which the tools read sources in.
        @Input
        public abstract Property<String> getSourceEncoding();

        /// Where the GUI and Game Builders write Java; see [ToolSupport#primaryJavaRoot].
        @Input
        public abstract Property<String> getJavaSourceDir();

        /// Return at once (the default) rather than wait for the window to close.
        @Input
        public abstract Property<Boolean> getDetached();

        /// The GUI Builder form, or Game Builder scene, to open first.
        @Input
        @Optional
        public abstract Property<String> getInitialForm();

        /// The revision the Code Visualizer compares the branch against.
        @Input
        @Optional
        public abstract Property<String> getBase();

        /// Where a Python application keeps its sources, for the App Advisor to read.
        @Input
        @Optional
        public abstract Property<String> getPythonSources();

        /// Whether the App Advisor prints its review instead of opening.
        @Input
        @Optional
        public abstract Property<Boolean> getHeadless();

        /// What the App Advisor's window compiles a change against.
        @Classpath
        @Optional
        public abstract ConfigurableFileCollection getCompiledWith();

        /// The App Advisor's `-Padvisor.*` properties.
        @Input
        public abstract org.gradle.api.provider.MapProperty<String, String> getAdvisorOptions();

        /// The port the tool's assistant tools are served on: `-Pcodevisualizer.mcp.port` for
        /// the Code Visualizer (8766, or a free one, when unset) and `-Pguibuilder.mcp.port`
        /// for the GUI Builder (no server when unset); see [ToolSupport#mcpPortProperty].
        @Input
        @Optional
        public abstract Property<String> getMcpPort();

        /// DB Studio's compiled entities.
        @Classpath
        public abstract ConfigurableFileCollection getClassDirs();

        /// The class path DB Studio reads the entities' supertypes from.
        @Classpath
        public abstract ConfigurableFileCollection getCompileClasspath();

        /// The database DB Studio connects to; the password comes from `CN1_DB_PASSWORD`.
        @Input
        @Optional
        public abstract Property<String> getDbUrl();

        /// The database account.
        @Input
        @Optional
        public abstract Property<String> getDbUser();

        /// The engines DB Studio checks the mapping against; all six when unset.
        @Input
        @Optional
        public abstract Property<String> getDialects();

        /// A Codename One signing API token for the Certificate Wizard.
        @Input
        @Optional
        public abstract Property<String> getToken();

        /// The account for the Certificate Wizard.
        @Input
        @Optional
        public abstract Property<String> getUser();

        /// The Codename One cloud the Certificate Wizard signs in to.
        @Input
        public abstract Property<String> getBaseUrl();

        @TaskAction
        public void open() {
            DesktopTool tool = toolFor(getToolName().get());
            ProjectLayout layout = layout();
            List<File> classpath = new ArrayList<File>(getToolClasspath().getFiles());
            if (tool == DesktopTool.APP_ADVISOR && getHeadless().getOrElse(Boolean.FALSE)) {
                advise(tool, layout, classpath, null);
                return;
            }
            File primary = tool.primaryJar(classpath);
            if (primary == null) {
                throw new GradleException("Could not resolve " + tool.displayName() + " (com.codenameone:"
                        + tool.artifactId() + ":" + getCodenameOneVersion().get() + ")");
            }
            // Before the Certificate Wizard's browser sign-in, not after it.
            try {
                tool.requireCompatibleRuntime(primary);
            } catch (com.codename1.build.BuildExecutionException ex) {
                throw new GradleException(ex.getMessage(), ex);
            }
            if (tool == DesktopTool.APP_ADVISOR) {
                advise(tool, layout, classpath, primary);
                return;
            }
            Properties effective = effectiveSettings();
            ProjectDescriptor binding = ProjectDescriptor.fromLayout(layout);
            if (!getSourceRoots().get().isEmpty()) {
                binding.set("sourceRoot", null);
                for (String root : getSourceRoots().get()) {
                    binding.add("sourceRoot", root);
                }
            }
            binding.set("sourceEncoding", getSourceEncoding().get());
            binding.set("mainName", effective.getProperty("codename1.mainName"));
            binding.set("packageName", effective.getProperty("codename1.packageName"));
            List<String> extra = new ArrayList<String>();
            try {
                if (tool == DesktopTool.GUI_BUILDER) {
                    ensureDir(layout.guiBuilderDir());
                    binding.set("guiDir", layout.guiBuilderDir().getAbsolutePath());
                    binding.set("sourceDir", getJavaSourceDir().get());
                    binding.set("cssFile", layout.themeCss().getAbsolutePath());
                    binding.set("initialForm", getInitialForm().getOrNull());
                    if (getMcpPort().isPresent()) {
                        extra.add("-Dguibuilder.mcp.port=" + getMcpPort().get());
                    }
                } else if (tool == DesktopTool.GAME_BUILDER) {
                    ensureDir(layout.gamesDir());
                    binding.set("gamesDir", layout.gamesDir().getAbsolutePath());
                    binding.set("sourceDir", getJavaSourceDir().get());
                    binding.set("output", new File(tool.runtimeDir(), java.util.UUID.randomUUID() + ".output")
                            .getAbsolutePath());
                    if (getInitialForm().isPresent()) {
                        extra.add("-Dgamebuilder.scene=" + getInitialForm().get());
                    }
                } else if (tool == DesktopTool.CODE_VISUALIZER) {
                    binding.set("root", layout.rootDir().getAbsolutePath());
                    binding.set("base", getBase().getOrNull());
                    if (getMcpPort().isPresent()) {
                        extra.add("-Dcodevisualizer.mcp.port=" + getMcpPort().get());
                    }
                } else if (tool == DesktopTool.DB_STUDIO) {
                    binding.set("root", layout.projectDir().getAbsolutePath());
                    binding.set("classes", firstExisting(getClassDirs().getFiles()));
                    binding.set("classpath", getCompileClasspath().getAsPath());
                    binding.set("url", getDbUrl().getOrNull());
                    binding.set("user", getDbUser().getOrNull());
                    binding.set("dialects", getDialects().getOrNull());
                    if (getMcpPort().isPresent()) {
                        extra.add("-Ddbstudio.mcp.port=" + getMcpPort().get());
                    }
                } else if (tool == DesktopTool.CERTIFICATE_WIZARD) {
                    File certs = new File(layout.projectDir(), "iosCerts");
                    ensureDir(certs);
                    CodenameOneLogin.LoginResult signIn = new CodenameOneLogin(log()).resolve(
                            getToken().getOrNull(), getUser().getOrNull(), true, 180, getBaseUrl().get());
                    if (signIn.token.isEmpty()) {
                        getLogger().warn("No Codename One bearer token was found. The wizard opens in offline mode "
                                + "unless you pass -Ptoken=<jwt> or sign in.");
                    }
                    binding.set("outputDir", certs.getAbsolutePath());
                    binding.set("output", new File(tool.runtimeDir(), java.util.UUID.randomUUID() + ".output")
                            .getAbsolutePath());
                    binding.set("user", signIn.user);
                    binding.set("token", signIn.token);
                    binding.set("baseUrl", getBaseUrl().get());
                }
                File input = tool.writeBinding(binding.format());
                getLogger().lifecycle("Launching " + tool.displayName() + " bound to " + layout.projectDir());
                tool.launch(classpath, primary, input, layout.projectDir(), getDetached().get(), extra, log());
            } catch (IOException ex) {
                throw new GradleException("Could not write the " + tool.displayName() + " binding", ex);
            } catch (BuildExecutionException ex) {
                throw new GradleException(ex.getMessage(), ex);
            }
        }

        private void advise(DesktopTool tool, ProjectLayout layout, List<File> classpath, File primary) {
            java.util.Map<String, String> options = getAdvisorOptions().get();
            File base = layout.rootDir();
            try {
                List<String> args = com.codename1.maven.AdvisorSupport.project(layout.projectDir(),
                        getClassDirs().getFiles(), getCompileClasspath().getFiles(), getUserProperties().get(),
                        options, base);
                List<String> roots = new ArrayList<String>(getSourceRoots().get());
                if (getPythonSources().isPresent()) {
                    // Transpiled by a task of its own, so no source set has it.
                    roots.add(getPythonSources().get());
                }
                com.codename1.maven.AdvisorSupport.sources(args, layout.projectDir(), roots,
                        layout.buildDir());
                if (primary == null) {
                    args.addAll(com.codename1.maven.AdvisorSupport.report(options, base, layout.buildDir()));
                    com.codename1.maven.AdvisorSupport.run(classpath, args, layout.projectDir(), log());
                    return;
                }
                com.codename1.maven.AdvisorSupport.compiledWith(args, getCompiledWith().getFiles());
                File input = tool.writeBinding(com.codename1.maven.AdvisorSupport.binding(args));
                tool.launch(classpath, primary, input, layout.projectDir(), getDetached().get(),
                        getMcpPort().isPresent() ? java.util.Collections.singletonList(
                                "-Dadvisor.mcp.port=" + getMcpPort().get()) : null, log());
            } catch (IOException ex) {
                throw new GradleException("Could not write the App Advisor's binding", ex);
            } catch (BuildExecutionException ex) {
                throw new GradleException(ex.getMessage(), ex);
            }
        }

        /// The Java output directory of a source set, the first that exists; Kotlin's comes after it.
        static String firstExisting(java.util.Set<File> dirs) {
            for (File d : dirs) {
                if (d.isDirectory()) {
                    return d.getAbsolutePath();
                }
            }
            return dirs.isEmpty() ? null : dirs.iterator().next().getAbsolutePath();
        }

        private static void ensureDir(File dir) throws IOException {
            if (!dir.isDirectory() && !dir.mkdirs()) {
                throw new IOException("Could not create " + dir);
            }
        }

        private static DesktopTool toolFor(String name) {
            switch (name) {
                case "settings":
                    return DesktopTool.SETTINGS;
                case "guibuilder":
                    return DesktopTool.GUI_BUILDER;
                case "gameBuilder":
                    return DesktopTool.GAME_BUILDER;
                case "visualize":
                    return DesktopTool.CODE_VISUALIZER;
                case "dbstudio":
                    return DesktopTool.DB_STUDIO;
                case "advisor":
                    return DesktopTool.APP_ADVISOR;
                default:
                    return DesktopTool.CERTIFICATE_WIZARD;
            }
        }
    }

    /// The cn1lib jars on the runtime class path for `cn1Push`, or with
    /// `sources` their sources jars where the repository has them. A cn1lib's
    /// Java half is an ordinary jar dependency, so it is on the class path and
    /// nowhere in the main source set's output.
    static List<String> pushLibraries(Project project, boolean sources) {
        List<String> out = new java.util.ArrayList<String>();
        org.gradle.api.artifacts.Configuration cp = project.getConfigurations().findByName("runtimeClasspath");
        if (cp == null) {
            return out;
        }
        List<org.gradle.api.artifacts.Dependency> sourceDeps = new java.util.ArrayList<org.gradle.api.artifacts.Dependency>();
        for (org.gradle.api.artifacts.result.ResolvedArtifactResult a
                : cp.getIncoming().artifactView(v -> v.setLenient(true)).getArtifacts().getArtifacts()) {
            if (!(a.getId().getComponentIdentifier()
                    instanceof org.gradle.api.artifacts.component.ModuleComponentIdentifier)) {
                continue;
            }
            org.gradle.api.artifacts.component.ModuleComponentIdentifier id =
                    (org.gradle.api.artifacts.component.ModuleComponentIdentifier) a.getId().getComponentIdentifier();
            File f = a.getFile();
            if (!f.getName().endsWith(".jar")
                    || !com.codename1.gradle.tasks.PushToDeviceTask.isLibrary(id.getGroup(), id.getModule())) {
                continue;
            }
            if (sources) {
                sourceDeps.add(project.getDependencies().create(
                        id.getGroup() + ":" + id.getModule() + ":" + id.getVersion() + ":sources@jar"));
            } else {
                out.add(f.getAbsolutePath());
            }
        }
        if (sources && !sourceDeps.isEmpty()) {
            org.gradle.api.artifacts.Configuration src = project.getConfigurations().detachedConfiguration(
                    sourceDeps.toArray(new org.gradle.api.artifacts.Dependency[0]));
            src.setTransitive(false);
            for (File f : src.getIncoming().artifactView(v -> v.setLenient(true)).getFiles()) {
                out.add(f.getAbsolutePath());
            }
        }
        return out;
    }

    /// `./gradlew cn1UiDiff`: captures the screens at a base revision and as they are now and
    /// reports the differences. Fails only on a screen `-Pcn1.uidiff.expect` does not name.
    @DisableCachingByDefault(because = "Compares with a git revision and prints a report")
    public abstract static class UiDiffTask extends org.gradle.api.DefaultTask {
        @Classpath
        public abstract ConfigurableFileCollection getEngineClasspath();

        @Classpath
        public abstract ConfigurableFileCollection getClassDirs();

        @Classpath
        public abstract ConfigurableFileCollection getAppClasspath();

        @Input
        public abstract Property<String> getRootDir();

        @org.gradle.api.tasks.Internal
        public abstract Property<String> getWorkDir();

        /// Whether two captures that exist are compared, for which nothing of the project is built.
        @Input
        public abstract Property<Boolean> getCapturesOnly();

        @Input
        public abstract org.gradle.api.provider.MapProperty<String, String> getOptions();

        @Input
        public abstract org.gradle.api.provider.ListProperty<String> getBuildArgs();

        @TaskAction
        public void compare() {
            // All of them: a form written in Kotlin is compiled into a directory of its own.
            List<String> dirs = new ArrayList<String>();
            for (File dir : getClassDirs().getFiles()) {
                if (dir.isDirectory()) {
                    dirs.add(dir.getAbsolutePath());
                }
            }
            if (dirs.isEmpty() && !getCapturesOnly().get()) {
                throw new GradleException("cn1UiDiff: the project has no compiled classes");
            }
            File cp = new File(getWorkDir().get(), "classpath.txt");
            List<String> build = new ArrayList<String>();
            build.add("--classpath");
            build.add(cp.getPath());
            build.add("--classes");
            build.add(String.join(File.pathSeparator, dirs));
            for (String arg : getBuildArgs().get()) {
                build.add("--build-arg");
                build.add(arg);
            }
            int status;
            try {
                java.nio.file.Files.createDirectories(cp.getParentFile().toPath());
                java.nio.file.Files.write(cp.toPath(),
                        getAppClasspath().getAsPath().getBytes(java.nio.charset.StandardCharsets.UTF_8));
                status = com.codename1.maven.UiDiffSupport.run(com.codename1.maven.UiDiffSupport.command(
                        new ArrayList<File>(getEngineClasspath().getFiles()), new File(getRootDir().get()),
                        getOptions().get(), build), line -> getLogger().lifecycle(line));
            } catch (IOException e) {
                throw new GradleException("Could not run the UI diff", e);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new GradleException("Interrupted", e);
            }
            String failure = com.codename1.maven.UiDiffSupport.failure(status, "cn1UiDiff");
            if (failure != null) {
                throw new GradleException(failure);
            }
        }
    }

    /// `./gradlew cn1DbCheck`: the twin of `mvn cn1:db-check`. Prints one finding a line and
    /// fails at or above `-Pdbstudio.failOn` (error by default).
    @DisableCachingByDefault(because = "Reports findings; may read a live database")
    public abstract static class DbCheckTask extends org.gradle.api.DefaultTask {
        @Classpath
        public abstract ConfigurableFileCollection getAnalyzerClasspath();

        @Classpath
        public abstract ConfigurableFileCollection getClassDirs();

        @Classpath
        public abstract ConfigurableFileCollection getCompileClasspath();

        @Input
        public abstract Property<String> getProjectDir();

        @Input
        @Optional
        public abstract Property<String> getDbUrl();

        @Input
        @Optional
        public abstract Property<String> getDbUser();

        @Input
        @Optional
        public abstract Property<String> getDialects();

        @Input
        public abstract Property<String> getFailOn();

        @TaskAction
        public void check() {
            String classes = ToolTask.firstExisting(getClassDirs().getFiles());
            if (classes == null || !new File(classes).isDirectory()) {
                getLogger().info("cn1DbCheck: no compiled classes; skipped");
                return;
            }
            List<String> cp = new ArrayList<String>();
            for (File f : getCompileClasspath().getFiles()) {
                cp.add(f.getAbsolutePath());
            }
            List<String> command = new ArrayList<String>();
            command.add(new File(System.getProperty("java.home"), "bin" + File.separator + "java").getAbsolutePath());
            command.add("-Djava.awt.headless=true");
            command.add("-cp");
            command.add(getAnalyzerClasspath().getAsPath());
            command.add(com.codename1.maven.DbStudioSupport.ANALYZER_MAIN);
            command.addAll(com.codename1.maven.DbStudioSupport.arguments("findings", new File(classes), cp,
                    new File(getProjectDir().get()), getDialects().getOrNull(), getDbUrl().getOrNull(),
                    getDbUser().getOrNull(), getFailOn().get(), null));
            int status;
            StringBuilder out = new StringBuilder();
            try {
                ProcessBuilder pb = new ProcessBuilder(command);
                pb.redirectError(ProcessBuilder.Redirect.INHERIT);
                Process p = pb.start();
                try (java.io.BufferedReader r = new java.io.BufferedReader(new java.io.InputStreamReader(
                        p.getInputStream(), java.nio.charset.StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = r.readLine()) != null) {
                        out.append(line).append('\n');
                    }
                }
                status = p.waitFor();
            } catch (IOException e) {
                throw new GradleException("Could not start the database analyzer", e);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new GradleException("Interrupted", e);
            }
            report(out.toString().trim());
            if (status == 2) {
                throw new GradleException("cn1DbCheck: the analyzer refused its arguments (see above)");
            }
            if (status == 3) {
                throw new GradleException("cn1DbCheck: the analysis failed (see above); this is not a finding");
            }
            if (status != 0) {
                throw new GradleException("cn1DbCheck: the mapping has findings at or above " + getFailOn().get()
                        + ". Run ./gradlew dbstudio to see them on diagrams.");
            }
        }

        private void report(String json) {
            try {
                org.json.JSONArray findings = new org.json.JSONArray(json);
                if (findings.length() == 0) {
                    getLogger().lifecycle("cn1DbCheck: no findings");
                }
                for (int i = 0; i < findings.length(); i++) {
                    org.json.JSONObject f = findings.getJSONObject(i);
                    String engines = f.getJSONArray("engines").length() == 0 ? ""
                            : " [" + f.getJSONArray("engines").join(", ").replace("\"", "") + "]";
                    String line = f.getString("severity") + " " + f.getString("rule") + " " + f.getString("subject")
                            + ": " + f.getString("message") + engines;
                    if ("ERROR".equals(f.getString("severity")) || "WARNING".equals(f.getString("severity"))) {
                        getLogger().warn(line);
                    } else {
                        getLogger().lifecycle(line);
                    }
                }
            } catch (org.json.JSONException notAnArray) {
                getLogger().lifecycle(json);
            }
        }
    }
}
