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
package com.codename1.initializr.model;

import com.codename1.io.Util;
import com.codename1.testing.AbstractTest;
import com.codename1.ui.css.CSSThemeCompiler;
import com.codename1.ui.util.MutableResource;
import com.codename1.util.StringUtil;
import net.sf.zipme.ZipEntry;
import net.sf.zipme.ZipInputStream;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

public class GeneratorModelMatrixTest extends AbstractTest {
    /// Every template is generated for every project type and IDE, and every
    /// complete app's whole project once more for its README, all in memory. That
    /// is CPU bound: under load it ran past the two minutes a test gets by default
    /// (timed out at 120 s with the load average above 100), where nothing hung.
    @Override
    public int getTimeoutMillis() {
        return 10 * 60 * 1000;
    }

    /// Whether any non-comment line of a .bat runs PowerShell. Comments may
    /// mention it (they explain why it is not used).
    private static boolean spawnsPowerShell(String bat) {
        String[] lines = bat.split("\n");
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i].trim();
            if (line.toUpperCase().startsWith("REM") || line.startsWith("::")) {
                continue;
            }
            if (line.toLowerCase().indexOf("powershell") >= 0) {
                return true;
            }
        }
        return false;
    }

    // BuildCloud's /api/v2/funnel/initializr-steps accepts exactly these IDE
    // names (InitializrStepsService.IDES) and treats anything else as "no IDE",
    // which drops the IDE-specific step from the email. VS_CODE.name() lower-
    // cased is "vs_code", which it would not recognise.
    private void validateIdeIdsMatchTheStepsEndpoint() {
        String[] expected = {"intellij", "eclipse", "netbeans", "vscode"};
        IDE[] ides = {IDE.INTELLIJ, IDE.ECLIPSE, IDE.NETBEANS, IDE.VS_CODE};
        for (int i = 0; i < ides.length; i++) {
            String id = GeneratorModel.create(ides[i], Template.BAREBONES, "IdeIds", "com.acme.ideids").ideId();
            assertEqual(expected[i], id, "ideId for " + ides[i]);
        }
        assertEqual(ides.length, IDE.values().length, "a new IDE needs a name BuildCloud's steps email knows");

        // buildKind() names which of nextSteps()' four sets BuildCloud emails;
        // its endpoint knows exactly these four.
        assertEqual("maven", GeneratorModel.create(IDE.INTELLIJ, Template.BAREBONES, "Kinds", "com.acme.kinds")
                .buildKind(), "Maven app");
        assertEqual("gradle", GeneratorModel.create(IDE.INTELLIJ, Template.BAREBONES, "Kinds", "com.acme.kinds",
                ProjectOptions.defaults().withBuild(ProjectOptions.BuildTool.GRADLE, ProjectOptions.ProjectType.APP))
                .buildKind(), "Gradle app");
        assertEqual("gradle-backend", GeneratorModel.create(IDE.INTELLIJ, Template.BAREBONES, "Kinds", "com.acme.kinds",
                ProjectOptions.defaults().withBuild(ProjectOptions.BuildTool.GRADLE,
                        ProjectOptions.ProjectType.BACKEND_ONLY)).buildKind(), "Gradle backend-only");
        String mavenBackend = GeneratorModel.create(IDE.INTELLIJ, Template.BAREBONES, "Kinds", "com.acme.kinds",
                ProjectOptions.defaults().withBuild(ProjectOptions.BuildTool.MAVEN,
                        ProjectOptions.ProjectType.BACKEND_ONLY)).buildKind();
        // Maven backend-only depends on the plugin-version gate (mavenLayoutsEnabled).
        assertTrue("maven-backend".equals(mavenBackend) || "maven".equals(mavenBackend),
                "Maven backend-only: " + mavenBackend);
    }

    /// A command-line project is the backend module with a command in place of the
    /// routes, on both build tools.
    private void validateCommandLineProject() throws Exception {
        ProjectOptions.BuildTool[] tools = {ProjectOptions.BuildTool.GRADLE, ProjectOptions.BuildTool.MAVEN};
        for (ProjectOptions.BuildTool tool : tools) {
            String label = "[cli " + tool + "] ";
            ProjectOptions options = ProjectOptions.defaults().withBuild(tool, ProjectOptions.ProjectType.COMMAND_LINE);
            Map<String, byte[]> entries = tool == ProjectOptions.BuildTool.GRADLE
                    ? readZipEntries(createProjectZip(IDE.INTELLIJ, Template.BAREBONES, "Hello", "com.acme.hello", options))
                    : mavenEntries(GeneratorModel.cn1PluginVersion(), Template.BAREBONES, IDE.INTELLIJ, "Hello",
                            "com.acme.hello", options);
            String hello = null;
            for (String path : entries.keySet()) {
                assertFalse(path.endsWith("/Api.java") || path.endsWith("/ApiTest.java"),
                        label + "server source in a command-line project: " + path);
                if (path.endsWith("com/acme/hello/Hello.java")) {
                    hello = path;
                }
            }
            assertNotNull(hello, label + "missing Hello.java");
            assertContains(getText(entries, hello), "@Command", label + "Hello.java is not a command");
            assertFalse(getText(entries, hello).indexOf("__") >= 0, label + "unreplaced placeholder in Hello.java");
        }
    }

    @Override
    public boolean runTest() throws Exception {
        // Run the targeted regression checks first so they don't get masked when an
        // earlier broad assertion in validateCombination(...) fails first.
        validateClaudeSkillBundled();
        validateSha256Vectors();
        validateLauncherTelemetry();
        validateNextSteps();
        validateIdeIdsMatchTheStepsEndpoint();
        validateJava17DefaultRegressionFixes();
        validateLegacyJava8Generation();
        validateCoordinateGuardRejectsBrokenArtifacts();
        validateLocaleIndependentArtifactIds();
        validateGradleRefusesUnsupportedCombinations();
        validateVersionGate();
        validateMavenProjectTypeBeforeTheGate();
        validateMavenRefusals();
        validateMainClassClashes();
        validateFullStackTemplate();
        validateReelGate();
        validateSplatGate();
        validateSlateGate();
        validateFieldlineGate();
        validateLingoGate();
        validatePlazaGate();
        validateTellsGate();
        validatePythonEditionGate();
        validateBazaarGate();
        validateCommandLineProject();
        validatePythonProject();
        validatePipEditions();
        for (Template template : Template.values()) {
            if (template.isPython()) {
                continue; // no Maven or Gradle build: validatePythonProject
            }
            for (ProjectOptions.ProjectType type : ProjectOptions.ProjectType.values()) {
                if (template.isFullStack() && type == ProjectOptions.ProjectType.APP) {
                    // An app with its server is not offered without the server. Maven is asked for
                    // outright: a Python edition first offered after the pip floor is a pip project
                    // otherwise, which has its server whatever the options say.
                    assertRefused(GeneratorModel.createForPluginVersion(IDE.INTELLIJ, template, "NoServer",
                            "com.acme.noserver", mavenOptions(type, false),
                            GeneratorModel.templateSince(template)).withLayout(GeneratorModel.LAYOUT_MAVEN),
                            "an app and its server", template + " must refuse to leave its server out");
                    continue;
                }
                for (IDE ide : IDE.values()) {
                    validateMavenLayoutCombination(template, type, false, ide);
                    if (!type.hasNoClient()) {
                        validateMavenLayoutCombination(template, type, true, ide);
                    }
                }
            }
        }
        validateGradleTemplateDependencies();
        validateAgentsMdMatchesBuildTool();
        validateGradleLocalization();
        for (Template template : Template.values()) {
            if (template.isPython()) {
                continue; // no Maven or Gradle build: validatePythonProject
            }
            if (!template.supportsGradle()) {
                continue;
            }
            for (ProjectOptions.ProjectType type : ProjectOptions.ProjectType.values()) {
                for (IDE ide : IDE.values()) {
                    validateGradleCombination(template, type, ide);
                }
            }
        }
        for (Template template : Template.values()) {
            if (template.isPython()) {
                continue; // no Maven or Gradle build: validatePythonProject
            }
            if (template.isFullStack()) {
                // Not generated against a plugin from before the layouts, which is
                // what this loop uses; the layout loop above covers it for every IDE.
                continue;
            }
            for (IDE ide : IDE.values()) {
                validateCombination(template, ide);
            }
        }
        validateAppendedCustomCssGeneration();
        validateCustomCssWithoutPresetOverrides();
        validateThemeCssCompilesForAllVariants();
        return true;
    }



    private static ProjectOptions gradleOptions(ProjectOptions.ProjectType type) {
        return ProjectOptions.defaults().withBuild(ProjectOptions.BuildTool.GRADLE, type);
    }

    /// Every Gradle download, per template, project type and IDE: a single project
    /// at the root with the shared template's build files, and nothing of Maven's.
    private void validateGradleCombination(Template template, ProjectOptions.ProjectType type, IDE ide) throws Exception {
        String mainClassName = "Grd" + template.ordinal() + type.ordinal() + ide.ordinal() + "App";
        String packageName = "com.acme.g" + template.ordinal() + ".t" + type.ordinal() + ".i" + ide.ordinal();
        String packagePath = packageName.replace('.', '/');
        String label = template + "/" + type + "/" + ide + ": ";
        byte[] zipData = createProjectZip(ide, template, mainClassName, packageName, gradleOptions(type));
        Map<String, byte[]> entries = readZipEntries(zipData);

        for (String path : entries.keySet()) {
            assertFalse(path.startsWith("common/"), label + "Gradle projects have no common/ module: " + path);
            assertFalse(path.endsWith("pom.xml"), label + "Gradle projects carry no pom: " + path);
            assertFalse(path.startsWith("mvnw") || path.startsWith(".mvn/"), label + "Maven wrapper leaked: " + path);
            assertFalse(path.equals("build.sh") || path.equals("run.sh") || path.equals("build.bat")
                    || path.equals("run.bat"), label + "Maven launcher leaked: " + path);
            String[] mavenModules = {"android/", "ios/", "javase/", "javascript/", "linux/", "win/"};
            for (int i = 0; i < mavenModules.length; i++) {
                assertFalse(path.startsWith(mavenModules[i]), label + "Maven module leaked: " + path);
            }
            // Native directories (src/<platform>/<lang>) are created on demand by
            // generateNativeInterfaces, never shipped empty or pre-populated.
            // The server is the exception: its @BackendTest samples go along, as
            // they do in every other backend layout. A backend-only project is
            // the server, so there they sit at the root.
            if (path.startsWith("src/")) {
                boolean serverTest = type.hasNoClient()
                        && path.startsWith("src/test/java/");
                assertTrue(path.startsWith("src/main/") || serverTest, label + "unexpected source set: " + path);
            } else if (path.startsWith("backend/src/")) {
                assertTrue(path.startsWith("backend/src/main/") || path.startsWith("backend/src/test/java/"),
                        label + "unexpected source set: " + path);
            }
            assertFalse(path.indexOf("com/example/myapp") >= 0, label + "Unrefactored placeholder path found: " + path);
        }

        assertNotNull(entries.get("gradlew"), label + "missing gradlew");
        assertNotNull(entries.get("gradlew.bat"), label + "missing gradlew.bat");
        assertNotNull(entries.get("gradle/wrapper/gradle-wrapper.jar"), label + "missing wrapper jar");
        assertNotNull(entries.get("gradle/wrapper/gradle-wrapper.properties"), label + "missing wrapper properties");
        assertTrue(unixMode(zipData, "gradlew") == 0100755, label + "gradlew must extract executable");
        assertTrue(unixMode(zipData, "gradlew.bat") == 0100644, label + "gradlew.bat is not a Unix executable");

        String settings = getText(entries, "settings.gradle.kts");
        assertContains(settings, "id(\"com.codenameone\") version \"" + GeneratorModel.cn1PluginVersion() + "\"",
                label + "settings.gradle.kts should apply the Codename One plugin at the generated version");
        assertContains(settings, "rootProject.name = \"" + GeneratorModel.toLowerCaseInvariant(mainClassName) + "\"",
                label + "settings.gradle.kts should name the project like the Maven artifactId");
        assertContains(getText(entries, "gradle.properties"), "org.gradle.configuration-cache=true",
                label + "gradle.properties should come from the shared template");
        // Gradle builds -- from the IDE or ./gradlew -- report through the plugin's
        // settings half; a backend-only project has no client build to report.
        String gradleProperties = getText(entries, "gradle.properties");
        // No build property names a database engine: the build reads the URLs.
        assertFalse(gradleProperties.indexOf("cn1.backend.database") >= 0,
                label + "no database engine property");
        assertNull(entries.get("backend/gradle.properties"), label + "a backend needs no gradle.properties");
        if (type.hasNoClient()) {
            assertFalse(gradleProperties.indexOf("cn1.telemetry.") >= 0,
                    label + "a backend-only project does not report builds");
        } else {
            assertContains(gradleProperties, "cn1.telemetry.project=" + Sha256.hex(packageName) + "\n",
                    label + "gradle.properties should opt in with the hashed package");
            assertContains(gradleProperties, "cn1.telemetry.events=" + GeneratorModel.LAUNCHER_EVENTS_URL + "\n",
                    label + "gradle.properties should name the events URL");
            assertContains(getText(entries, "README.md"), "## Build progress reporting",
                    label + "README should explain the reporting");
        }
        String gitIgnore = getText(entries, ".gitignore");
        assertContains(gitIgnore, ".gradle/", label + ".gitignore should ignore the Gradle cache");
        assertContains(gitIgnore, "build/", label + ".gitignore should ignore build outputs");
        for (Map.Entry<String, byte[]> e : entries.entrySet()) {
            if (e.getKey().endsWith(".kts") || e.getKey().endsWith(".properties") || e.getKey().endsWith(".java")) {
                String text = StringUtil.newString(e.getValue());
                assertFalse(text.indexOf("__CN1_VERSION__") >= 0 || text.indexOf("__PROJECT_NAME__") >= 0
                        || text.indexOf("__BACKEND__") >= 0 || text.indexOf("${package}") >= 0,
                        label + "unrendered template token in " + e.getKey());
            }
        }

        String readme = getText(entries, "README.md");
        assertContains(readme, "./gradlew", label + "README should document Gradle commands");
        assertFalse(readme.indexOf("mvn") >= 0, label + "Gradle README must not mention Maven commands");
        assertFalse(readme.indexOf("build.sh") >= 0, label + "Gradle README must not mention the Maven launchers");

        String apiPath;
        if (type.hasNoClient()) {
            assertNull(entries.get("codenameone_settings.properties"),
                    label + "a backend has no Codename One app settings");
            assertNull(entries.get("icon.png"), label + "a backend has no icon");
            assertNull(entries.get("src/main/css/theme.css"), label + "a backend has no theme");
            assertNull(entries.get("AGENTS.md"), label + "the UI authoring skill is not shipped with a backend");
            assertNull(entries.get(".mcp.json"), label + "the BuildCloud MCP server is for apps, not a backend");
            assertNotNull(entries.get("application.properties"), label + "backend settings belong at the root");
            assertContains(getText(entries, "build.gradle.kts"), "runBackend",
                    label + "a backend-only root build script is the backend template");
        }
        if (type == ProjectOptions.ProjectType.COMMAND_LINE) {
            // The backend's module and build script, holding a tool instead of a server.
            apiPath = null;
            assertContains(getText(entries, "src/main/java/" + packagePath + "/Hello.java"),
                    "package " + packageName + ";", label + "Hello.java in the chosen package");
            assertNull(entries.get("application-dev.properties"), label + "a tool has no dev profile");
        } else if (type == ProjectOptions.ProjectType.BACKEND_ONLY) {
            assertNotNull(entries.get("application-dev.properties"), label + "backend dev profile belongs at the root");
            apiPath = "src/main/java/" + packagePath + "/Api.java";
            String api = getText(entries, apiPath);
            assertContains(api, "./gradlew runBackend", label + "backend-only tasks are addressed from the root");
            assertFalse(api.indexOf(":backend:") >= 0, label + "backend-only has no :backend: subproject");
            assertContains(getText(entries, "src/main/java/" + packagePath + "/Greeter.java"),
                    "package " + packageName + ";", label + "the service the Api is given ships beside it");
            assertContains(readme, "./gradlew runBackend", label + "backend README should say how to run it");
        } else {
            String settingsProps = getText(entries, "codenameone_settings.properties");
            assertContains(settingsProps, "codename1.packageName=" + packageName, label + "settings package");
            assertContains(settingsProps, "codename1.mainName=" + mainClassName, label + "settings main class");
            assertContains(settingsProps, "codename1.kotlin=" + template.IS_KOTLIN, label + "settings kotlin flag");
            assertContains(settingsProps, "codename1.arg.java.version=17", label + "Gradle projects are Java 17");
            assertNotNull(entries.get("icon.png"), label + "icon belongs at the root");
            String themeCss = getText(entries, "src/main/css/theme.css");
            assertContains(themeCss, "useLargerTextScaleBool: true;", label + "theme defaults apply at the root too");
            String mainPath = template.IS_KOTLIN
                    ? "src/main/kotlin/" + packagePath + "/" + mainClassName + ".kt"
                    : "src/main/java/" + packagePath + "/" + mainClassName + ".java";
            assertContains(getText(entries, mainPath), "package " + packageName, label + "main source package");
            String buildScript = getText(entries, "build.gradle.kts");
            if (template.IS_KOTLIN) {
                assertContains(buildScript, "kotlin(\"jvm\") version \"" + GeneratorModel.KOTLIN_VERSION + "\"",
                        label + "Kotlin projects apply the Kotlin Gradle plugin");
                assertContains(buildScript, "org.jetbrains.kotlin:kotlin-stdlib:" + GeneratorModel.KOTLIN_VERSION,
                        label + "Kotlin projects declare kotlin-stdlib, as the Maven template does");
                assertTrue(buildScript.indexOf("plugins {") < buildScript.indexOf("dependencies {"),
                        label + "plugins {} must precede every other block");
            } else {
                assertFalse(buildScript.indexOf("kotlin(") >= 0, label + "Java projects do not apply Kotlin");
            }
            assertContains(getText(entries, "AGENTS.md"), "./gradlew run", label + "AGENTS.md should use Gradle");
            assertNotNull(entries.get(".agent-skills/codename-one/SKILL.md"), label + "the skill ships with Gradle apps");
            assertContains(getText(entries, ".mcp.json"), "https://cloud.codenameone.com/api/v1/mcp",
                    label + "apps name the BuildCloud MCP server for agents");
            apiPath = "backend/src/main/java/" + packagePath + "/Api.java";
            if (type == ProjectOptions.ProjectType.APP_WITH_BACKEND) {
                assertNotNull(entries.get("backend/application.properties"), label + "backend settings");
                assertNotNull(entries.get("backend/application-dev.properties"), label + "backend dev profile");
                assertNotNull(entries.get("backend/build.gradle.kts"), label + "backend build script");
                String api = getText(entries, apiPath);
                assertContains(api, "package " + packageName + ";", label + "backend shares the app package");
                assertContains(api, "./gradlew :backend:runBackend", label + "backend tasks are addressed as a subproject");
                assertContains(getText(entries, "backend/src/main/java/" + packagePath + "/Greeter.java"),
                        "package " + packageName + ";", label + "the service the Api is given ships beside it");
                assertContains(getText(entries, "backend/application.properties"), ":backend:runBackend",
                        label + "backend settings comment should name the subproject task");
            } else {
                for (String path : entries.keySet()) {
                    assertFalse(path.startsWith("backend/"), label + "an App project has no backend: " + path);
                }
                assertContains(readme, "./gradlew addBackend", label + "README should say how to add a backend");
            }
        }

        if (ide == IDE.INTELLIJ) {
            assertContains(getText(entries, ".idea/gradle.xml"), "GradleProjectSettings",
                    label + "IntelliJ should link the Gradle build");
            assertNull(entries.get(".idea/workspace.xml"), label + "Maven run configurations must not ship with Gradle");
            if (type.hasNoClient()) {
                assertContains(getText(entries, ".idea/runConfigurations/Run_Backend.xml"),
                        "<option value=\"runBackend\" />", label + "IntelliJ backend run configuration");
            } else {
                String[][] expected = {
                        {"Run_in_Simulator", "run"}, {"Debug_in_Simulator", "debug"},
                        {"Android_Build", "buildAndroid"}, {"iOS_Debug_Build", "buildIos"}
                };
                for (int i = 0; i < expected.length; i++) {
                    String xml = getText(entries, ".idea/runConfigurations/" + expected[i][0] + ".xml");
                    assertContains(xml, "type=\"GradleRunConfiguration\"", label + "IntelliJ Gradle run configuration");
                    assertContains(xml, "<option value=\"" + expected[i][1] + "\" />", label + "IntelliJ task " + expected[i][1]);
                }
            }
        } else if (ide == IDE.VS_CODE) {
            String tasks = getText(entries, ".vscode/tasks.json");
            assertContains(tasks, "\"command\": \"./gradlew\"", label + "VS Code tasks run the wrapper");
            assertContains(tasks, type.hasNoClient() ? "[\"runBackend\"]" : "[\"run\"]",
                    label + "VS Code should have a run task");
            assertContains(getText(entries, ".vscode/extensions.json"), "vscjava.vscode-gradle",
                    label + "VS Code should recommend the Gradle extension");
            assertNull(entries.get(".vscode/settings.json"), label + "Maven favorites must not ship with Gradle");
        } else if (ide == IDE.ECLIPSE) {
            for (String path : entries.keySet()) {
                assertFalse(path.endsWith(".launch"), label + "Maven launch files must not ship with Gradle: " + path);
            }
            assertContains(readme, "Existing Gradle Project", label + "README should explain the Eclipse import");
        } else {
            assertNull(entries.get("nbactions.xml"), label + "Maven actions must not ship with Gradle");
            assertNull(entries.get("nb-configuration.xml"), label + "Maven configuration must not ship with Gradle");
            assertContains(readme, "File > Open Project", label + "README should explain the NetBeans import");
        }
    }

    private void validateGradleRefusesUnsupportedCombinations() throws Exception {
        ProjectOptions java8 = new ProjectOptions(ProjectOptions.ThemeMode.LIGHT, ProjectOptions.Accent.DEFAULT,
                true, false, ProjectOptions.PreviewLanguage.ENGLISH, ProjectOptions.JavaVersion.JAVA_8, null,
                ProjectOptions.BuildTool.GRADLE, ProjectOptions.ProjectType.APP);
        assertRefused(GeneratorModel.create(IDE.INTELLIJ, Template.BAREBONES, "NoJava8", "com.acme.nojava8", java8),
                "Java 17", "Gradle projects must refuse Java 8");
        for (Template template : Template.values()) {
            if (template.isPython()) {
                continue; // no Maven or Gradle build: validatePythonProject
            }
            if (template.supportsGradle()) {
                continue;
            }
            assertRefused(GeneratorModel.create(IDE.INTELLIJ, template, "NoGradle", "com.acme.nogradle",
                    gradleOptions(ProjectOptions.ProjectType.APP)), template.GRADLE_UNSUPPORTED_REASON,
                    template + " cannot be generated for Gradle and must say why");
        }
    }

    /// Maven refusals on each side of the version gate.
    private void validateMavenRefusals() {
        ProjectOptions backendOnly = ProjectOptions.defaults().withBuild(ProjectOptions.BuildTool.MAVEN,
                ProjectOptions.ProjectType.BACKEND_ONLY);
        assertRefused(GeneratorModel.createForPluginVersion(IDE.INTELLIJ, Template.BAREBONES, "NoMavenBackend",
                "com.acme.nomavenbackend", backendOnly, LEGACY_VERSION),
                "backend-only", "Before the gate Maven has no backend-only scaffold");
        assertRefused(GeneratorModel.createForPluginVersion(IDE.INTELLIJ, Template.BAREBONES, "NoMavenBackend",
                "com.acme.nomavenbackend", backendOnly.withPlatformModules(true), LAYOUTS_VERSION),
                "platform modules", "A backend-only project with every platform module makes no sense");
    }

    /// A Python edition is its Java template with the app in Python: the Python module and the
    /// Python server are in, the Java client is not, and the pom transpiles.
    private void assertPythonEdition(Template edition, Map<String, byte[]> entries, String packageName,
                                     String label) throws IOException {
        assertTrue(entries.containsKey("common/src/main/python/main.py"), label + "the Python main module is in");
        assertTrue(entries.containsKey("common/src/main/css/theme.css"), label + "the stylesheet is the Java template's");
        boolean server = false;
        for (String path : entries.keySet()) {
            server |= path.startsWith("python-backend/");
        }
        assertTrue(server, label + "the Python server is in");
        int javaFiles = 0;
        for (String path : entries.keySet()) {
            if (path.startsWith("common/src/main/java/") && path.endsWith(".java")) {
                javaFiles++;
            }
        }
        assertTrue(javaFiles == 1, label + "the Python edition keeps only the entry class of the Java client, not " + javaFiles);
        assertContains(getText(entries, "common/pom.xml"), "<goal>transpile-python</goal>",
                label + "the pom transpiles the Python sources");
        assertContains(getText(entries, "common/codenameone_settings.properties"), "codename1.python.mainModule=main",
                label + "the settings name the main module");
        assertContains(getText(entries, "README.md"), "written in Python", label + "the README says the app is Python");
    }

    /// What a full-stack template adds to an app with a backend: the contract
    /// module both halves compile against, the template's own server in place of
    /// the generic one, and nothing left that still carries the template's name.
    private void assertFullStackProject(Template edition, Map<String, byte[]> entries, byte[] zipData,
                                        String packageName, String mainClassName, String label) throws IOException {
        Template template = edition.base();
        if (edition.isPythonEdition()) {
            assertPythonEdition(edition, entries, packageName, label);
        }
        boolean rides = template == Template.WAYLINE;
        boolean bank = template == Template.BASTION;
        boolean game = template == Template.SKIRMISH || template == Template.DASH || template == Template.SPLAT
                || template == Template.PAPERCUT || template == Template.LEDGE || template == Template.TELLS;
        boolean runner = template == Template.DASH;
        boolean paintball = template == Template.SPLAT;
        boolean arena = template == Template.PAPERCUT;
        boolean platformer = template == Template.LEDGE;
        boolean poker = template == Template.TELLS;
        boolean video = template == Template.REEL;
        boolean studio = template == Template.PULSE;
        boolean booking = template == Template.SLATE;
        boolean field = template == Template.FIELDLINE;
        boolean lingo = template == Template.LINGO;
        boolean plaza = template == Template.PLAZA;
        boolean shop = template == Template.BAZAAR;
        String name = template.SOURCE_MAIN_CLASS;
        String upper = template.name();
        String lower = GeneratorModel.toLowerCaseInvariant(name);
        String packagePath = StringUtil.replaceAll(packageName, ".", "/");
        String artifact = GeneratorModel.toLowerCaseInvariant(mainClassName);
        String rootPom = removeWhitespace(getText(entries, "pom.xml"));
        assertContains(rootPom, "<module>shared</module><module>common</module>",
                label + "the shared module is built ahead of the app");
        assertTrue(rootPom.indexOf("<module>shared</module>") == rootPom.lastIndexOf("<module>shared</module>"),
                label + "the shared module is in the reactor once");
        // The README describes the app this template really is: a food-delivery
        // project once got the ride-hailing accounts and chapters.
        String readme = getText(entries, "README.md");
        boolean chat = template == Template.PARLEY;
        assertContains(readme, game ? (runner ? "endless runner" : paintball ? "paintball shooter" : arena ? "arena shooter" : platformer ? "platformer" : poker ? "poker game" : "card battler") : rides ? "ride-hailing app" : chat ? "messaging app" : bank ? "working bank" : studio ? "fitness studio app" : field ? "field service app" : lingo ? "language learning app" : plaza ? "social network" : shop ? "commerce platform" : booking ? "appointment booking app" : video ? "video streaming service" : "food-delivery app",
                label + "README names the app");
        if (!game) {
            assertContains(readme, (rides ? "`rider@" : chat ? "`alice@" : bank ? "`customer2@" : studio ? "`member@" : field ? "`tech@" : lingo ? "`learner@" : plaza ? "`member@" : shop ? "`shopper@" : booking ? "`client@" : video ? "`viewer@" : "`customer@") + artifact + ".example`",
                    label + "README lists the template's own demo accounts");
            assertFalse(readme.indexOf(rides || chat || bank || video || studio || booking || field || lingo || plaza || shop ? "courier@" : "rider@") >= 0,
                    label + "README carries no other template's accounts");
            assertFalse(chat && readme.indexOf("rider@") >= 0, label + "README carries no ride-hailing accounts");
        }
        assertFalse(rootPom.indexOf("<module>rules</module>") >= 0,
                label + "code both halves run is in shared, not a module of its own");
        String sharedPom = getText(entries, "shared/pom.xml");
        assertContains(sharedPom, "<artifactId>" + artifact + "-shared</artifactId>", label + "shared module id");
        assertContains(getText(entries, "common/pom.xml"), "<artifactId>" + artifact + "-shared</artifactId>",
                label + "the app depends on the contract");
        assertContains(getText(entries, "backend/pom.xml"), "<artifactId>" + artifact + "-shared</artifactId>",
                label + "the server depends on the contract");
        assertFalse(getText(entries, "backend/pom.xml").indexOf("cn1.backend.database") >= 0,
                label + "the template's server declares no engine property");
        assertContains(getText(entries, "backend/pom.xml"), "<goal>generate-annotation-stubs</goal>",
                label + "the server generates its half of the contract");

        assertContains(getText(entries, "shared/src/main/java/" + packagePath + (game ? "/api/AccountApi.java" : rides ? "/api/RiderApi.java" : chat ? "/api/MessageApi.java" : bank ? "/api/BankingApi.java" : video ? "/api/CatalogApi.java" : studio ? "/api/BookingApi.java" : field ? "/api/FieldApi.java" : lingo ? "/api/LearnApi.java" : plaza ? "/api/AccountApi.java" : booking ? "/api/AppointmentApi.java" : "/api/OrderApi.java")),
                "package " + packageName + ".api;", label + "the contract moves to the project's package");
        assertContains(getText(entries, "backend/src/main/java/" + packagePath + "/SecurityConfig.java"),
                "package " + packageName + ";", label + "the server moves to the project's package");
        assertNotNull(entries.get("backend/src/main/resources/db/migration/" + (game ? "V1__game.sql" : bank ? "V4__accounts.sql" : studio || booking ? "V2__accounts.sql" : "V1__accounts.sql")),
                label + "the server keeps its migrations");
        assertNotNull(entries.get("backend/src/test/java/" + packagePath + (arena || platformer || poker ? "/RunTest.java" : game ? "/GameSocketTest.java" : rides ? "/RideFlowTest.java" : chat ? "/MessagingTest.java" : bank ? "/LedgerTest.java" : video ? "/PlaybackTest.java" : studio ? "/StudioTest.java" : field ? "/FieldTest.java" : lingo ? "/LearningTest.java" : plaza ? "/FeedFlowTest.java" : shop ? "/AccountTest.java" : booking ? "/booking/BookingFlowTest.java" : "/OrderFlowTest.java")),
                label + "the server keeps its tests");
        // A Python edition has no Java screens: its Python sources are checked in assertPythonEdition.
        if (!edition.isPythonEdition()) {
            assertNotNull(entries.get("common/src/main/java/" + packagePath + (game ? "/ui/HomeForm.java" : rides ? "/rider/RiderForm.java" : chat ? "/ui/ChatForm.java" : bank ? "/ui/HomeForm.java" : video ? "/ui/WelcomeForm.java" : studio ? "/member/MemberForm.java" : field ? "/field/TodayForm.java" : lingo ? "/learn/LearnHome.java" : plaza ? "/feed/FeedForm.java" : shop ? "/shop/CheckoutForm.java" : booking ? "/client/ClientForm.java" : "/customer/CustomerForm.java")),
                    label + "the app's screens move to the project's package");
        }
        if (!game) {
            assertNotNull(entries.get("common/src/main/l10n/Bundle.properties"), label + "the app keeps its bundle");
        }
        // The generic server every other project gets, which this one replaces.
        assertNull(entries.get("backend/src/main/java/" + packagePath + "/Greeter.java"),
                label + "the generic server's sources were left beside the template's");
        assertNull(entries.get("backend/src/test/java/" + packagePath + "/ApiTest.java"),
                label + "the generic server's tests were left beside the template's");
        assertTrue(unixMode(zipData, "backend/server.sh") == 0100755, label + "server.sh must extract executable");

        String settings = getText(entries, "common/codenameone_settings.properties");
        if (bank) {
            // The bank needs no location and no cleartext exception; its hints are
            // the hardening ones.
            assertContains(settings, "codename1.arg.ios.detectJailbreak=true", label + "the template's iOS hardening");
            assertContains(settings, "codename1.arg.android.playIntegrity=true", label + "the template's Android hint");
        } else {
            assertContains(settings, "codename1.arg.android.xapplication_attr=", label + "the template's Android hint");
            if (video) {
                // Streaming asks for no location; a creator picks videos and posters
                // from the library.
                assertContains(settings, "codename1.arg.ios.NSPhotoLibraryUsageDescription=",
                        label + "the template's iOS photo library prompt");
            } else if (studio) {
                // The studio asks for no location; it reads workouts from Health
                // and scans the door pass with the camera.
                assertContains(settings, "codename1.arg.ios.NSHealthShareUsageDescription=",
                        label + "the template's iOS Health prompt");
            } else if (booking) {
                // Booking asks for no location; it reads the phone's calendars
                // for busy time and writes appointments into them.
                assertContains(settings, "codename1.arg.ios.NSCalendarsFullAccessUsageDescription=",
                        label + "the template's iOS calendar prompt");
            } else if (lingo) {
                // Lingo asks for no location; it listens to the learner's speech
                // to score pronunciation, and records video lessons.
                assertContains(settings, "codename1.arg.ios.NSMicrophoneUsageDescription=",
                        label + "the template's iOS microphone prompt");
            } else if (plaza) {
                // Plaza asks for no location; members photograph what they post.
                assertContains(settings, "codename1.arg.ios.NSCameraUsageDescription=",
                        label + "the template's iOS camera prompt");
            } else if (shop) {
                // The shop asks for no location; the camera scans product codes.
                assertContains(settings, "codename1.arg.ios.NSCameraUsageDescription=",
                        label + "the template's iOS camera prompt");
            } else if (chat) {
                // The messenger asks for no location; it records voice and video
                // for chats and calls.
                assertContains(settings, "codename1.arg.ios.NSMicrophoneUsageDescription=",
                        label + "the template's iOS microphone prompt");
            } else if (!game) {
                assertContains(settings, "codename1.arg.ios.NSLocationWhenInUseUsageDescription=",
                        label + "the template's iOS location prompt");
            }
            assertContains(settings, "codename1.arg.ios.includePush=", label + "the template's iOS push hint");
        }
        assertContains(settings, "codename1.arg.java.version=17", label + "a full-stack project is Java 17");
        assertContains(getText(entries, "README.md"), game ? "## The game and its server" : "## The app and its server",
                label + "README should explain the app and its server");

        // The demo template ships the agent skill like every app, and the skill's
        // demo guide is how an agent finds this very demo's upstream source, so the
        // template's name survives there -- and only there.
        assertNotNull(entries.get(".agent-skills/codename-one/references/demos.md"),
                label + "a demo project ships the skill's demo guide");
        assertNotNull(entries.get(".agent-skills/codename-one/references/compatibility.md"),
                label + "a demo project ships the skill's compatibility guide");
        assertContains(getText(entries, ".agent-skills/codename-one/references/demos.md"), "scripts/" + lower,
                label + "the demo guide still points at this demo's source");
        for (Map.Entry<String, byte[]> entry : entries.entrySet()) {
            String path = entry.getKey();
            if (GeneratorModel.isAgentSkillPath(path)) {
                continue;
            }
            // A Python edition's package is its module name (`ledge/ui/...`, `import ledge.net`),
            // spelled in lower case in every import and directory, and the generator leaves
            // lower case alone (only the capitalised name and the package are the project's).
            // Renaming the directories without the imports would break the app, so the lower
            // case name stays throughout the Python trees; the capitalised name must still go.
            boolean pythonModule = edition.isPythonEdition()
                    && (path.startsWith("python-backend/") || path.contains("/src/main/python/")
                    || path.contains("/src/test/python/"));
            assertFalse((!pythonModule && path.indexOf(lower) >= 0) || path.indexOf(name) >= 0,
                    label + "the template's name is still in the path " + path);
            if (path.endsWith(".png") || path.endsWith(".jar") || path.endsWith(".res") || path.endsWith(".ttf")
                    || path.endsWith(".glb")) {
                continue;
            }
            String text = StringUtil.newString(entry.getValue());
            assertFalse(text.indexOf(name) >= 0 || (!pythonModule && (text.indexOf(lower) >= 0 || text.indexOf(upper) >= 0)),
                    label + "the template's name is still in " + path);
            assertFalse(text.indexOf("myappname") >= 0 || text.indexOf("MyAppName") >= 0
                            || text.indexOf("MYAPPNAME") >= 0,
                    label + "an unreplaced placeholder is in " + path);
        }
    }

    /// The choices a full-stack template adds -- a colour scheme and an icon -- and
    /// the combinations it refuses.
    private void validateFullStackTemplate() throws Exception {
        ProjectOptions base = mavenOptions(ProjectOptions.ProjectType.APP_WITH_BACKEND, false);
        assertRefused(GeneratorModel.createForPluginVersion(IDE.INTELLIJ, Template.WAYLINE, "TooEarly",
                "com.acme.tooearly", base, LEGACY_VERSION),
                "contract module", "A full-stack template needs a plugin that builds its shared module");
        assertFalse(GeneratorModel.isVersionAtLeast(LEGACY_VERSION, GeneratorModel.FULL_STACK_SINCE),
                "The gate should be closed before the release that builds a shared module");
        assertFalse(GeneratorModel.isVersionAtLeast(LAYOUTS_VERSION, GeneratorModel.FULL_STACK_SINCE),
                "The layouts alone should not open the gate");
        assertTrue(GeneratorModel.isVersionAtLeast(FULL_STACK_VERSION, GeneratorModel.FULL_STACK_SINCE),
                "The gate should be open from the release that builds a shared module");
        ProjectOptions java8 = new ProjectOptions(ProjectOptions.ThemeMode.LIGHT, ProjectOptions.Accent.DEFAULT,
                true, false, ProjectOptions.PreviewLanguage.ENGLISH, ProjectOptions.JavaVersion.JAVA_8, null,
                ProjectOptions.BuildTool.MAVEN, ProjectOptions.ProjectType.APP_WITH_BACKEND);
        assertRefused(GeneratorModel.createForPluginVersion(IDE.INTELLIJ, Template.WAYLINE, "NoJava8",
                "com.acme.nojava8", java8, WAYLINE_VERSION), "Java 17", "A full-stack template is Java 17");
        // Bastion's app calls framework API newer than the other templates need.
        assertRefused(GeneratorModel.createForPluginVersion(IDE.INTELLIJ, Template.BASTION, "TooOld",
                "com.acme.tooold", mavenOptions(ProjectOptions.ProjectType.APP_WITH_BACKEND, false),
                FULL_STACK_VERSION), GeneratorModel.BASTION_SINCE, "Bastion must refuse a release before its own");
        assertRefused(GeneratorModel.createForPluginVersion(IDE.INTELLIJ, Template.WAYLINE, "OldTime",
                "com.acme.oldtime", base, FULL_STACK_VERSION), GeneratorModel.JAVA_TIME_ENTITIES_SINCE,
                "Wayline's server stores java.time entity fields, which a release before its gate cannot map");
        ProjectOptions forced = java8.withBuild(ProjectOptions.BuildTool.GRADLE, ProjectOptions.ProjectType.APP)
                .forFullStack();
        assertTrue(!forced.isGradle() && forced.projectType == ProjectOptions.ProjectType.APP_WITH_BACKEND
                        && forced.javaVersion == ProjectOptions.JavaVersion.JAVA_17,
                "forFullStack should settle the build, the project type and the Java level");

        String themePath = "common/src/main/css/theme.css";
        String stock = getText(mavenEntries(WAYLINE_VERSION, Template.WAYLINE, IDE.INTELLIJ, "StockApp",
                "com.acme.stock", base), themePath);
        String brand = Integer.toHexString(GeneratorModel.FULL_STACK_BRAND);
        assertContains(stock, "--brand: #" + brand + ";",
                "GeneratorModel.FULL_STACK_BRAND should be the brand colour the template ships with");
        assertContains(stock, "--radius: 2.4mm;", "The stock scheme keeps the template's corners");
        assertTrue(stock.equals(GeneratorModel.applyThemeVariables(stock, base)),
                "The stock scheme must leave the stylesheet exactly as the template has it");

        byte[] icon = new byte[] {(byte) 0x89, 'P', 'N', 'G', 1, 2, 3};
        Map<String, byte[]> styled = mavenEntries(WAYLINE_VERSION, Template.WAYLINE, IDE.INTELLIJ, "StyledApp",
                "com.acme.styled", base.withScheme(0x0f766e, false).withIcon(icon));
        String css = getText(styled, themePath);
        assertContains(css, "--brand: #0f766e;", "The chosen brand colour should be the theme's");
        assertFalse(css.indexOf("#" + brand) >= 0, "The template's own brand colour should be gone from the theme");
        assertFalse(css.indexOf("#edf2ff") >= 0 || css.indexOf("#1a2440") >= 0,
                "The brand's tints should follow the chosen colour in both modes");
        assertContains(css, "--radius: 0.6mm;", "Square corners should set the radius");
        assertContains(css, "--radius-small: 0.4mm;", "Square corners should set the small radius");
        assertContains(css, "@media (prefers-color-scheme: dark)", "The theme keeps its dark mode");
        assertFalse(css.indexOf("Initializr Theme Overrides") >= 0,
                "A scheme is set through the variables, never appended as overrides");
        assertTrue(css.length() > stock.length() - 64 && css.length() < stock.length() + 64,
                "Choosing a scheme should rewrite declarations and add no rules");
        assertTrue(java.util.Arrays.equals(icon, styled.get("common/icon.png")),
                "The chosen icon should replace the stock one");
        assertFalse(java.util.Arrays.equals(icon, mavenEntries(WAYLINE_VERSION, Template.WAYLINE, IDE.INTELLIJ,
                        "StockApp", "com.acme.stock", base).get("common/icon.png")),
                "Without a chosen icon the project keeps the stock one");

        String missing = null;
        try {
            GeneratorModel.applyThemeVariables("Button { color: red; }", base.withScheme(0x0f766e, true));
        } catch (IOException expected) {
            missing = expected.getMessage();
        }
        assertNotNull(missing, "A stylesheet without the variables must fail the generation, not drop the choice");
    }

    /// A main class named after something the template's code already names fails the first
    /// build, so the generator refuses it; a name the code does not use is fine, even one
    /// that a package the code imports on demand also has.
    private void validateMainClassClashes() throws Exception {
        ProjectOptions defaults = ProjectOptions.defaults();
        assertRefused(GeneratorModel.create(IDE.INTELLIJ, Template.BAREBONES, "Form", "com.acme.clash", defaults),
                "Main class cannot be Form", "the main class makes a com.codename1.ui.Form");
        assertRefused(GeneratorModel.create(IDE.INTELLIJ, Template.BAREBONES, "Lifecycle", "com.acme.clash", defaults),
                "Main class cannot be Lifecycle", "the main class imports and extends Lifecycle");
        assertRefused(GeneratorModel.create(IDE.INTELLIJ, Template.KOTLIN, "Form", "com.acme.clash", defaults),
                "Main class cannot be Form", "the Kotlin main class imports Form");
        ProjectOptions fullStack = mavenOptions(ProjectOptions.ProjectType.APP_WITH_BACKEND, false);
        assertRefused(GeneratorModel.createForPluginVersion(IDE.INTELLIJ, Template.WAYLINE, "Prefs", "com.acme.clash",
                        fullStack, WAYLINE_VERSION),
                "in common/src/main/java/com/acme/clash/Prefs.java", "Prefs is a class of Wayline's own package");
        assertRefused(GeneratorModel.createForPluginVersion(IDE.INTELLIJ, Template.WAYLINE, "Account", "com.acme.clash",
                        fullStack, WAYLINE_VERSION),
                "uses Account for something else. Choose", "Wayline's main class names an Account of its own");
        // The server's SecurityConfig, in the main class's package, takes a Config; the server is
        // compiled apart from the application, so the two never meet.
        assertNotNull(GeneratorModel.createForPluginVersion(IDE.INTELLIJ, Template.WAYLINE, "Config", "com.acme.clash",
                fullStack, WAYLINE_VERSION).collectProjectEntries(), "a name only the server uses is free");
        assertNotNull(GeneratorModel.create(IDE.INTELLIJ, Template.BAREBONES, "Calendar", "com.acme.clash", defaults)
                .collectProjectEntries(), "com.codename1.ui has a Calendar, but the main class never names it");
        // The localization bootstrap is added to the main class after the template's code was
        // read, and names types of its own.
        ProjectOptions localized = new ProjectOptions(ProjectOptions.ThemeMode.LIGHT, ProjectOptions.Accent.DEFAULT,
                true, true, ProjectOptions.PreviewLanguage.ENGLISH, ProjectOptions.JavaVersion.JAVA_17);
        assertRefused(GeneratorModel.create(IDE.INTELLIJ, Template.BAREBONES, "Hashtable", "com.acme.clash", localized),
                "with localization bundles", "the bootstrap imports java.util.Hashtable");
        assertRefused(GeneratorModel.create(IDE.INTELLIJ, Template.KOTLIN, "UIManager", "com.acme.clash", localized),
                "with localization bundles", "the Kotlin bootstrap imports UIManager");
        assertRefused(GeneratorModel.create(IDE.INTELLIJ, Template.KOTLIN, "Any", "com.acme.clash", localized),
                "with localization bundles", "the Kotlin bootstrap's init takes an Any");
        assertNotNull(GeneratorModel.create(IDE.INTELLIJ, Template.BAREBONES, "Hashtable", "com.acme.clash", defaults)
                .collectProjectEntries(), "without the bundles there is no bootstrap to clash with");
        assertNotNull(GeneratorModel.create(IDE.INTELLIJ, Template.BAREBONES, "bundle", "com.acme.clash", localized)
                .collectProjectEntries(), "a class beside the bootstrap's local of that name compiles");

        assertTrue(ProjectNames.usesName("import com.codename1.io.Log;\nclass A {}", "Log"), "an import brings Log in");
        assertFalse(ProjectNames.usesName("import com.codename1.io.Log.Level;\n", "Log"), "an import of Log's member");
        assertTrue(ProjectNames.usesName("import a.B as Log\n", "Log"), "a Kotlin import's alias");
        assertFalse(ProjectNames.usesName("import a.Log as B\n", "Log"), "a Kotlin import's aliased name");
        assertFalse(ProjectNames.usesName("// Log\n/* Log */ String s = \"Log\"; char c = '\\'';", "Log"),
                "comments and literals");
        assertFalse(ProjectNames.usesName("String t = \"\"\"\n  Log\n\"\"\";", "Log"), "a text block");
        assertFalse(ProjectNames.usesName("x = java.util.Log.get(); y = a . Log;", "Log"), "a name after a dot");
        assertFalse(ProjectNames.usesName("package com.Log.app;", "Log"), "the package declaration");
        assertFalse(ProjectNames.usesName("LogView v = new XLog();", "Log"), "part of a longer name");
        assertTrue(ProjectNames.usesName("@Override void a() {}", "Override"), "an annotation");
        assertFalse(ProjectNames.usesName("class A { void start() { start (); } }", "start"),
                "a Java method's name, declared and called");
        assertTrue(ProjectNames.usesName("Object o = new start();", "start"), "a constructor names the type");
        assertTrue(ProjectNames.usesName("@start(1) class A {}", "start"), "an annotation with arguments");
        assertTrue(ProjectNames.usesName("if (o instanceof start(int x)) {}", "start"), "a record pattern");
        assertTrue(ProjectNames.usesName("record start(int x) {}", "start"), "a record declaration");
        assertTrue(ProjectNames.usesName("Form start = f; start.show();", "start"), "a variable obscures the type");
        assertTrue(ProjectNames.usesName("val o = start()", "start", true), "in Kotlin a call may construct");
        assertTrue(ProjectNames.usesName("Object o = new @Deprecated start();", "start"), "an annotated constructor call");
        assertTrue(ProjectNames.usesName("Object o = new @a.B(1) start();", "start"), "an annotation with arguments before the type");
        assertTrue(ProjectNames.usesName("Object o = new <String>start();", "start"), "a constructor's type arguments");
        assertTrue(ProjectNames.usesName("Object o = new /* c */ start();", "start"), "a comment after new");
        assertTrue(ProjectNames.usesName("Object o = new // c\n start();", "start"), "a line comment after new");
        assertTrue(ProjectNames.usesName("enum E { A(1), start(2); int v; E(int v) { this.v = v; } }", "start"), "an enum constant is a field");
        assertTrue(ProjectNames.usesName("enum E { @Deprecated start(1) }", "start"), "an annotated enum constant");
        assertTrue(ProjectNames.usesName("enum E { A { enum F { B } }, start(1) }", "start"), "a constant after a nested enum");
        assertTrue(ProjectNames.usesName("Object o = new @A({1}) start();", "start"), "a statement the tokens cannot settle counts");
        assertFalse(ProjectNames.usesName("enum E { A(start()); }", "start"), "a call in a constant's arguments");
        assertFalse(ProjectNames.usesName("enum E { A; void f() { start(); } }", "start"), "a call after the constants");
        assertFalse(ProjectNames.usesName("void f() { for (int i = 0; i < 3; i++) start(); }", "start"), "a call after a for header");
        assertFalse(ProjectNames.usesName("Runnable r = () -> start();", "start"), "a call in a lambda");
        assertFalse(ProjectNames.usesName("List<String> l = Collections.<String>start();", "start"), "a call with type arguments");
        assertFalse(ProjectNames.usesName("if (ok) start(); Object o = (Object) start();", "start"), "a call after a condition or a cast");
        assertFalse(ProjectNames.usesName("List<List<String>> start() { return null; }", "start"), "a method returning a generic type");
        assertFalse(ProjectNames.usesName("@Override public void start() {} int f() { return start /* c */ (); }", "start"), "a declaration and a return");
        assertFalse(ProjectNames.usesName("Runnable r = this::start; Runnable s = A::start;", "start"), "a method reference");
        assertTrue(ProjectNames.usesName("Supplier<Object> s = start::new;", "start"), "a constructor reference names the type");
        assertTrue(ProjectNames.usesName("String s = \"\"\"\n  a \\\"\"\" b\n  \"\"\"; Object o = new start();", "start"),
                "a text block's escaped quotes do not end it");
        assertFalse(ProjectNames.usesName("String s = \"\"\"\n  \\\"\"\" new start()\n  \"\"\";", "start"),
                "a text block holds text");
        assertTrue(ProjectNames.usesName("String s = \"a\"; Log.p(s);", "Log"), "a name after a literal");
        // Kotlin: a string's templates are code, block comments nest, an import may end in a comment.
        assertTrue(ProjectNames.usesName("val s = \"${Log.x}\"", "Log", true), "a Kotlin template expression");
        assertTrue(ProjectNames.usesName("val s = \"a $Log b\"", "Log", true), "a Kotlin simple template");
        assertTrue(ProjectNames.usesName("val s = \"\"\"\n${Log.x}\n\"\"\"", "Log", true), "a raw string's template");
        assertFalse(ProjectNames.usesName("val s = \"${\"Log\"}\"", "Log", true),
                "a quote inside a template opens a string of its own");
        assertFalse(ProjectNames.usesName("val s = \"\\$Log ${'$'}Log\"", "Log", true), "an escaped dollar is text");
        assertFalse(ProjectNames.usesName("val s = \"${Log.x}\"", "Log"), "in Java the same string is text");
        assertFalse(ProjectNames.usesName("/* a /* b */ Log */ val x = 1", "Log", true), "a nested Kotlin comment");
        assertTrue(ProjectNames.usesName("/* a /* b */ Log */ int x;", "Log"), "Java's comments do not nest");
        assertTrue(ProjectNames.importsName("import a.b.Log // the logger\nval x = 1", "Log"),
                "a Kotlin import with a comment after it");
        assertFalse(ProjectNames.importsName("// import a.b.Log;\nclass X { Log l; }", "Log"),
                "an import in a line comment brings nothing in");
        assertFalse(ProjectNames.importsName("/*\nimport a.b.Log;\n*/\nclass X { Log l; }", "Log"),
                "nor one in a block comment");
        assertFalse(ProjectNames.importsName("class X { String s = \"\"\"\nimport a.b.Log;\n\"\"\"; }", "Log"),
                "nor one in a text block");
        assertFalse(ProjectNames.importsName("/* a /* b */\nimport a.b.Log\n*/\nval x = Log()", "Log", true),
                "nor one in a nested Kotlin comment");
        assertTrue(ProjectNames.importsName("/* a */ import a.b.Log;\nclass X {}", "Log"),
                "an import after a comment");
        assertTrue(ProjectNames.importsName("import static java.util.Map.Log;\nclass X {}", "Log"),
                "a static import of a member type");
        assertTrue(ProjectNames.importsName("import a.b.C as Log\nval x = Log()", "Log", true), "a Kotlin alias");
        assertFalse(ProjectNames.importsName("import a.b.Log as C\nval x = Log()", "Log", true),
                "an alias brings in its own name");
        assertFalse(ProjectNames.importsName("import a.b.*;\nclass X { Log l; }", "Log"), "a use is not an import");
        assertFalse(ProjectNames.importsName("val s = \"$Log\"", "Log", true), "nor is a template");
        // Kotlin's import is a soft keyword: only a statement's first word opens an import.
        assertTrue(ProjectNames.usesName("fun f() { val x = repo.import(Log)\n}", "Log", true),
                "a Kotlin call named import");
        assertFalse(ProjectNames.importsName("val y = repo.import(x) ?: Log\n", "Log", true),
                "a Kotlin call named import imports nothing");
        assertTrue(ProjectNames.importsName("/* x */ import a.b.Log\nval x = Log()", "Log", true),
                "an import after a comment on its line");
        assertTrue(ProjectNames.importsName("package p; import a.b.Log;\nclass X { Log l; }", "Log"),
                "an import after a package declaration on its line");
    }

    private void assertRefused(GeneratorModel model, String expectedReason, String message) {
        String reason = null;
        try {
            model.collectProjectEntries();
        } catch (IOException expected) {
            reason = expected.getMessage();
        }
        assertNotNull(reason, message);
        assertContains(reason, expectedReason, message);
    }

    /// The last plugin without the Maven layouts, and the first with them. Fixed
    /// rather than read from GeneratorModel so both sides stay covered whatever
    /// release the initializr generates against.
    private static final String LEGACY_VERSION = "7.0.274";
    private static final String LAYOUTS_VERSION = "7.0.275";
    /// The version the full-stack combinations are generated for.
    private static final String FULL_STACK_VERSION = GeneratorModel.FULL_STACK_SINCE;
    /// The version Wayline is generated for: its own gate, past the contract module's.
    private static final String WAYLINE_VERSION = GeneratorModel.templateSince(Template.WAYLINE);

    /// The streaming template needs a newer core than the other complete apps:
    /// below its own gate it is refused, and the page does not list it.
    private void validateReelGate() throws Exception {
        assertFalse(GeneratorModel.isVersionAtLeast(FULL_STACK_VERSION, GeneratorModel.REEL_SINCE),
                "Reel's gate is past the other complete apps'");
        assertRefused(GeneratorModel.createForPluginVersion(IDE.INTELLIJ, Template.REEL, "OldReel",
                "com.acme.oldreel", ProjectOptions.defaults().forFullStack(), FULL_STACK_VERSION),
                GeneratorModel.REEL_SINCE, "Reel is not generated before its gate");
        assertEqual(Boolean.valueOf(GeneratorModel.isVersionAtLeast(GeneratorModel.cn1PluginVersion(),
                GeneratorModel.REEL_SINCE)), Boolean.valueOf(GeneratorModel.isTemplateOffered(Template.REEL)), "The page offers Reel from its gate on");
    }

    /// The shooter template needs the 3D engine of a newer core: below its own
    /// gate it is refused, and the page does not list it.
    private void validateSplatGate() throws Exception {
        assertFalse(GeneratorModel.isVersionAtLeast(FULL_STACK_VERSION, GeneratorModel.SPLAT_SINCE),
                "Splat's gate is past the other complete apps'");
        assertRefused(GeneratorModel.createForPluginVersion(IDE.INTELLIJ, Template.SPLAT, "OldSplat",
                "com.acme.oldsplat", ProjectOptions.defaults().forFullStack(), FULL_STACK_VERSION),
                GeneratorModel.SPLAT_SINCE, "Splat is not generated before its gate");
        assertEqual(Boolean.valueOf(GeneratorModel.isVersionAtLeast(GeneratorModel.cn1PluginVersion(),
                GeneratorModel.SPLAT_SINCE)), Boolean.valueOf(GeneratorModel.isTemplateOffered(Template.SPLAT)), "The page offers Splat from its gate on");
    }

    /// The booking template needs the scheduling views of a newer core: below
    /// its own gate it is refused, and the page does not list it.
    private void validateSlateGate() throws Exception {
        assertFalse(GeneratorModel.isVersionAtLeast(FULL_STACK_VERSION, GeneratorModel.SLATE_SINCE),
                "Slate's gate is past the other complete apps'");
        assertRefused(GeneratorModel.createForPluginVersion(IDE.INTELLIJ, Template.SLATE, "OldSlate",
                "com.acme.oldslate", ProjectOptions.defaults().forFullStack(), FULL_STACK_VERSION),
                GeneratorModel.SLATE_SINCE, "Slate is not generated before its gate");
        assertEqual(Boolean.valueOf(GeneratorModel.isVersionAtLeast(GeneratorModel.cn1PluginVersion(),
                GeneratorModel.SLATE_SINCE)), Boolean.valueOf(GeneratorModel.isTemplateOffered(Template.SLATE)), "The page offers Slate from its gate on");
    }

    /// The field service template needs the scheduler, calendar and camera
    /// APIs of a newer core: below its own gate it is refused, and the page
    /// does not list it.
    private void validateFieldlineGate() throws Exception {
        assertFalse(GeneratorModel.isVersionAtLeast(FULL_STACK_VERSION, GeneratorModel.FIELDLINE_SINCE),
                "Fieldline's gate is past the other complete apps'");
        assertRefused(GeneratorModel.createForPluginVersion(IDE.INTELLIJ, Template.FIELDLINE, "OldFieldline",
                "com.acme.oldfieldline", ProjectOptions.defaults().forFullStack(), FULL_STACK_VERSION),
                GeneratorModel.FIELDLINE_SINCE, "Fieldline is not generated before its gate");
        assertEqual(Boolean.valueOf(GeneratorModel.isVersionAtLeast(GeneratorModel.cn1PluginVersion(),
                GeneratorModel.FIELDLINE_SINCE)), Boolean.valueOf(GeneratorModel.isTemplateOffered(Template.FIELDLINE)),
                "The page offers Fieldline from its gate on");
    }

    /// The language learning template signs its certificates with the core PDF
    /// signing API: below its gate it is refused, and the page does not list it.
    private void validatePlazaGate() throws Exception {
        assertFalse(GeneratorModel.isVersionAtLeast(FULL_STACK_VERSION, GeneratorModel.PLAZA_SINCE),
                "Plaza's gate is past the other complete apps'");
        assertRefused(GeneratorModel.createForPluginVersion(IDE.INTELLIJ, Template.PLAZA, "OldPlaza",
                "com.acme.oldplaza", ProjectOptions.defaults().forFullStack(), FULL_STACK_VERSION),
                GeneratorModel.PLAZA_SINCE, "Plaza is not generated before its gate");
        assertEqual(Boolean.valueOf(GeneratorModel.isVersionAtLeast(GeneratorModel.cn1PluginVersion(),
                GeneratorModel.PLAZA_SINCE)), Boolean.valueOf(GeneratorModel.isTemplateOffered(Template.PLAZA)),
                "The page offers Plaza from its gate on");
    }

    private void validateLingoGate() throws Exception {
        assertFalse(GeneratorModel.isVersionAtLeast(FULL_STACK_VERSION, GeneratorModel.LINGO_SINCE),
                "Lingo's gate is past the other complete apps'");
        assertRefused(GeneratorModel.createForPluginVersion(IDE.INTELLIJ, Template.LINGO, "OldLingo",
                "com.acme.oldlingo", ProjectOptions.defaults().forFullStack(), FULL_STACK_VERSION),
                GeneratorModel.LINGO_SINCE, "Lingo is not generated before its gate");
        assertEqual(Boolean.valueOf(GeneratorModel.isVersionAtLeast(GeneratorModel.cn1PluginVersion(),
                GeneratorModel.LINGO_SINCE)), Boolean.valueOf(GeneratorModel.isTemplateOffered(Template.LINGO)),
                "The page offers Lingo from its gate on");
    }

    /// The poker template draws its table with Splat's 3D engine, so it shares
    /// Splat's gate: below it it is refused, and the page does not list it.
    private void validateTellsGate() throws Exception {
        assertFalse(GeneratorModel.isVersionAtLeast(FULL_STACK_VERSION, GeneratorModel.TELLS_SINCE),
                "Tells' gate is past the other complete apps'");
        assertRefused(GeneratorModel.createForPluginVersion(IDE.INTELLIJ, Template.TELLS, "OldTells",
                "com.acme.oldtells", ProjectOptions.defaults().forFullStack(), FULL_STACK_VERSION),
                GeneratorModel.TELLS_SINCE, "Tells is not generated before its gate");
        assertEqual(Boolean.valueOf(GeneratorModel.isVersionAtLeast(GeneratorModel.cn1PluginVersion(),
                GeneratorModel.TELLS_SINCE)), Boolean.valueOf(GeneratorModel.isTemplateOffered(Template.TELLS)),
                "The page offers Tells from its gate on");
    }

    /// A Python edition ships with its Java template: offered and generated from the same
    /// release, and the empty Python app at every release.
    private void validatePythonEditionGate() throws Exception {
        assertTrue(GeneratorModel.isTemplateOffered(Template.PYTHON), "The page offers the empty Python app");
        for (Template template : Template.values()) {
            if (template.isPythonEdition()) {
                assertEqual(GeneratorModel.templateSince(template.base()), GeneratorModel.templateSince(template),
                        template + " ships from the release its Java template ships from");
                assertEqual(Boolean.valueOf(GeneratorModel.isTemplateOffered(template.base())),
                        Boolean.valueOf(GeneratorModel.isTemplateOffered(template)),
                        template + " is offered with " + template.base());
                assertTrue(template.base().isFullStack() && template.BASE.MODULES_ZIP.equals(template.MODULES_ZIP),
                        template + " is the Python edition of a full-stack template");
            }
        }
    }

    /// The commerce template ships from its own gate: below it it is refused,
    /// and the page does not list it.
    private void validateBazaarGate() throws Exception {
        assertFalse(GeneratorModel.isVersionAtLeast(FULL_STACK_VERSION, GeneratorModel.BAZAAR_SINCE),
                "Bazaar's gate is past the other complete apps'");
        assertRefused(GeneratorModel.createForPluginVersion(IDE.INTELLIJ, Template.BAZAAR, "OldBazaar",
                "com.acme.oldbazaar", ProjectOptions.defaults().forFullStack(), FULL_STACK_VERSION),
                GeneratorModel.BAZAAR_SINCE, "Bazaar is not generated before its gate");
        assertEqual(Boolean.valueOf(GeneratorModel.isVersionAtLeast(GeneratorModel.cn1PluginVersion(),
                GeneratorModel.BAZAAR_SINCE)), Boolean.valueOf(GeneratorModel.isTemplateOffered(Template.BAZAAR)),
                "The page offers Bazaar from its gate on");
    }

    private static ProjectOptions mavenOptions(ProjectOptions.ProjectType type, boolean allModules) {
        return ProjectOptions.defaults().withBuild(ProjectOptions.BuildTool.MAVEN, type).withPlatformModules(allModules);
    }

    /// The full multi-module layout. Tests that read a platform module's pom ask for
    /// it, so they hold on both sides of the version gate.
    /// A Python edition as a pip project (GeneratorModel.usesPipLayout()): the version
    /// floor on both sides, `--build maven` unchanged past it, the layout, both
    /// pyprojects, and the proof that the settings `cn1` writes from pyproject.toml are
    /// the Maven edition's but for the keys it derives itself.
    private void validatePipEditions() throws Exception {
        assertTrue(GeneratorModel.layoutError(Template.BASTION_PYTHON, "pip") == null, "pip makes a Python edition");
        assertTrue(GeneratorModel.layoutError(Template.PYTHON, "PIP") == null, "pip makes the empty Python app");
        assertTrue(GeneratorModel.layoutError(Template.BASTION_PYTHON, "maven") == null, "maven makes a Python edition");
        assertTrue(GeneratorModel.layoutError(Template.BAREBONES, "pip") != null, "pip is refused for a Java app");
        assertTrue(GeneratorModel.layoutError(Template.BASTION, "pip") != null, "pip is refused for a Java edition");
        assertTrue(GeneratorModel.layoutError(Template.BASTION_PYTHON, "ant") != null, "an unknown build is refused");
        assertRefused(GeneratorModel.create(IDE.INTELLIJ, Template.BAREBONES, "NoPip", "com.acme.nopip")
                .withLayout(GeneratorModel.LAYOUT_PIP), "pip project is a Python app", "a Java app is no pip project");
        assertTrue(GeneratorModel.create(IDE.INTELLIJ, Template.PYTHON, "SnakeApp", "com.acme.snake")
                .withLayout(GeneratorModel.LAYOUT_PIP).collectProjectEntries().containsKey("pyproject.toml"),
                "--build pip makes the empty Python app");

        String pipSince = GeneratorModel.PIP_EDITIONS_SINCE;
        byte[] icon = {(byte) 0x89, 'P', 'N', 'G', 1, 2, 3};
        String[] stale = {"common/src/main/python", "run-server", "python-backend", "mvnw", "pom.xml"};
        for (Template t : Template.values()) {
            if (!t.isPythonEdition()) {
                continue;
            }
            String label = "pip " + t + ": ";
            ProjectOptions full = ProjectOptions.defaults().forFullStack();
            // An edition first offered after the pip floor is a pip project from its first release:
            // it has no Maven release to compare with.
            String since = GeneratorModel.templateSince(t);
            boolean newer = GeneratorModel.isVersionAtLeast(since, pipSince);
            String floor = newer ? since : pipSince;
            assertTrue(GeneratorModel.createForPluginVersion(IDE.VS_CODE, t, "MyBank", "com.acme.bank", full, floor)
                    .usesPipLayout(), label + "from the floor the page generates pip");
            assertTrue(GeneratorModel.createForPluginVersion(IDE.VS_CODE, t, "MyBank", "com.acme.bank", full,
                    "1.0-SNAPSHOT").usesPipLayout(), label + "a snapshot is newer than any release");
            assertFalse(GeneratorModel.createForPluginVersion(IDE.VS_CODE, t, "MyBank", "com.acme.bank", full, floor)
                    .withLayout(GeneratorModel.LAYOUT_MAVEN).usesPipLayout(), label + "--build maven stays Maven");

            if (!newer) {
                assertFalse(GeneratorModel.createForPluginVersion(IDE.VS_CODE, t, "MyBank", "com.acme.bank", full,
                        since).usesPipLayout(), label + "below the floor the page generates Maven");
                // --build maven is the project the page made before the floor, byte for byte.
                byte[] today = zipOf(GeneratorModel.createForPluginVersion(IDE.INTELLIJ, t, "MyBank",
                        "com.acme.bank", full, since));
                byte[] asked = zipOf(GeneratorModel.createForPluginVersion(IDE.INTELLIJ, t, "MyBank",
                        "com.acme.bank", full, since).withLayout(GeneratorModel.LAYOUT_MAVEN));
                assertTrue(sameEntries(today, asked), label + "--build maven is the Maven edition");
            }

            ProjectOptions styled = full.withScheme(0x2a9d8f, false).withIcon(icon);
            Map<String, byte[]> pip = readZipEntries(zipOf(GeneratorModel.createForPluginVersion(IDE.VS_CODE, t,
                    "MyBank", "com.acme.bank", styled, floor)));
            Map<String, byte[]> maven = readZipEntries(zipOf(GeneratorModel.createForPluginVersion(IDE.VS_CODE, t,
                    "MyBank", "com.acme.bank", styled, floor).withLayout(GeneratorModel.LAYOUT_MAVEN)));
            assertTrue(maven.containsKey("pom.xml") && maven.containsKey("backend/pom.xml")
                    && maven.containsKey("common/src/main/python/main.py"), label + "Maven past the floor is Maven");
            String[] present = {"pyproject.toml", "README.md", ".gitignore", "src/main.py", "css/theme.css",
                    "icon.png", "server/pyproject.toml", "server/src/main.py"};
            for (String path : present) {
                assertTrue(pip.containsKey(path), label + path + " is in");
            }
            boolean restClient = false;
            boolean backendKit = false;
            for (Map.Entry<String, byte[]> e : pip.entrySet()) {
                String path = e.getKey();
                String top = path.indexOf('/') < 0 ? path : path.substring(0, path.indexOf('/') + 1);
                assertTrue("pyproject.toml".equals(top) || "README.md".equals(top) || ".gitignore".equals(top)
                        || "icon.png".equals(top) || "src/".equals(top) || "shared/".equals(top)
                        || "css/".equals(top) || "l10n/".equals(top) || "assets/".equals(top)
                        || "server/".equals(top), label + path + " has no place in a pip project");
                assertFalse(path.startsWith("server/") && !path.startsWith("server/src/")
                        && !"server/pyproject.toml".equals(path), label + path + ": the server is its pyproject and src/");
                assertFalse(path.endsWith(".java") && !path.startsWith("shared/"),
                        label + path + ": the only Java is the shared contract");
                assertFalse(path.endsWith("pom.xml") || path.endsWith(".sh") || path.endsWith(".bat"),
                        label + path + " is Maven's");
                String text = path.endsWith(".java") || path.endsWith(".py") ? StringUtil.newString(e.getValue()) : "";
                if (path.startsWith("shared/com/acme/bank/") && text.indexOf("@RestClient") >= 0) {
                    assertContains(text, "package com.acme.bank", label + path + " is in the project's package");
                    restClient = true;
                }
                backendKit |= path.startsWith("server/src/") && text.indexOf("java.com.codename1.appkit") >= 0;
            }
            assertTrue(restClient, label + "shared/ holds the @RestClient interfaces, package dirs directly under it");
            assertEqual(getText(maven, "common/src/main/css/theme.css"), getText(pip, "css/theme.css"),
                    label + "the colour scheme reaches css/");
            assertTrue(java.util.Arrays.equals(icon, pip.get("icon.png")), label + "the chosen icon is icon.png");

            Map<String, Map<String, Object>> app = parseToml(getText(pip, "pyproject.toml"), label);
            Map<String, Object> tool = app.get("tool.codenameone");
            assertEqual("com.acme.bank", tool.get("package"), label + "the app's package");
            assertEqual("MyBank", tool.get("main-class"), label + "the app's main class");
            assertEqual("MyBank", tool.get("display-name"), label + "the app's name");
            assertEqual("main", tool.get("main"), label + "the main module");
            assertEqual(java.util.Arrays.asList("shared"), tool.get("java"), label + "the app builds shared/");
            boolean appKit = getText(maven, "common/pom.xml").indexOf("<artifactId>cn1-app-kit-lib</artifactId>") >= 0;
            assertEqual(appKit ? java.util.Arrays.asList("com.codenameone:cn1-app-kit-lib") : null,
                    tool.get("libraries"), label + "the app kit, as common/pom.xml has it");
            Map<String, Map<String, Object>> server = parseToml(getText(pip, "server/pyproject.toml"), label);
            Map<String, Object> serverTool = server.get("tool.codenameone");
            assertEqual("server", serverTool.get("kind"), label + "server/ is a server");
            assertEqual("com.acme.bank", serverTool.get("package"), label + "the server's package");
            assertEqual("main", serverTool.get("main"), label + "the server's main module");
            assertEqual(java.util.Arrays.asList("../shared"), serverTool.get("java"), label + "the server builds shared/");
            assertEqual(backendKit ? java.util.Arrays.asList("com.codenameone:cn1-app-kit-backend") : null,
                    serverTool.get("libraries"), label + "the backend kit, as the server's imports need it");
            assertTrue(server.get("tool.pytest.ini_options") == null, label + "no pytest table without the tests");

            // The proof: what cn1 writes from pyproject.toml is the Maven edition's settings.
            com.codename1.io.Properties mavenSettings = new com.codename1.io.Properties();
            mavenSettings.load(new ByteArrayInputStream(maven.get("common/codenameone_settings.properties")));
            java.util.Set<String> derived = new java.util.HashSet<String>();
            Map<String, String> cli = cliSettings(app, pip.containsKey("css/theme.css"), derived);
            java.util.Set<String> keys = new java.util.HashSet<String>(mavenSettings.keySet());
            keys.addAll(cli.keySet());
            for (String key : keys) {
                String m = mavenSettings.getProperty(key);
                String c = cli.get(key);
                if (m == null ? c != null : !m.equals(c)) {
                    assertTrue(derived.contains(key), label + key + " is " + m + " in the Maven edition and " + c
                            + " from pyproject.toml, and cn1 does not derive it");
                }
            }

            String readme = getText(pip, "README.md");
            GeneratorModel.NextSteps steps = GeneratorModel.createForPluginVersion(IDE.VS_CODE, t, "MyBank",
                    "com.acme.bank", full, floor).nextSteps();
            String said = readme + steps.unixCommands + steps.windowsCommands;
            for (String step : steps.steps) {
                said += step;
            }
            assertContains(said, "cd server", label + "the steps start the server in server/");
            for (String word : stale) {
                assertFalse(said.indexOf(word) >= 0, label + "the README and steps never say " + word);
            }
        }
    }

    private static byte[] zipOf(GeneratorModel model) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        model.writeProjectZip(output);
        return output.toByteArray();
    }

    /// The settings project.py's settings_properties() writes for a pyproject.toml,
    /// copied from it on purpose rather than read from GeneratorModel; `derived` gets
    /// the keys it fills in itself.
    private static Map<String, String> cliSettings(Map<String, Map<String, Object>> toml, boolean css,
                                                   java.util.Set<String> derived) {
        Map<String, Object> project = toml.get("project");
        Map<String, Object> tool = toml.get("tool.codenameone");
        String pkg = (String) tool.get("package");
        Map<String, String> p = new HashMap<String, String>();
        p.put("codename1.packageName", pkg);
        p.put("codename1.mainName", (String) tool.get("main-class"));
        p.put("codename1.displayName", tool.get("display-name") == null ? (String) project.get("name")
                : (String) tool.get("display-name"));
        p.put("codename1.vendor", tool.get("vendor") == null ? "CodenameOne" : (String) tool.get("vendor"));
        p.put("codename1.version", project.get("version") == null ? "1.0" : (String) project.get("version"));
        p.put("codename1.icon", "icon.png");
        p.put("codename1.languageLevel", "5");
        p.put("codename1.kotlin", "false");
        p.put("codename1.cssTheme", css ? "true" : "false");
        p.put("codename1.ios.appid", "Q5GHSKAL2F." + pkg);
        p.put("codename1.python.mainModule", tool.get("main") == null ? "main" : (String) tool.get("main"));
        p.put("codename1.arg.java.version", "17");
        p.put("codename1.arg.ios.newStorageLocation", "true");
        p.put("codename1.arg.nativeTheme", "modern");
        p.put("codename1.arg.ios.themeMode", "modern");
        p.put("codename1.arg.and.themeMode", "modern");
        p.put("codename1.arg.desktop.titleBar", "native");
        derived.addAll(p.keySet());
        Map<String, Object> settings = toml.get("tool.codenameone.settings");
        if (settings != null) {
            for (Map.Entry<String, Object> e : settings.entrySet()) {
                p.put(e.getKey(), (String) e.getValue());
            }
        }
        Map<String, Object> hints = toml.get("tool.codenameone.hints");
        if (hints != null) {
            for (Map.Entry<String, Object> e : hints.entrySet()) {
                p.put("codename1.arg." + e.getKey(), (String) e.getValue());
            }
        }
        return p;
    }

    /// A reader for the TOML a pip project holds: tables, bare or quoted keys, basic
    /// strings and arrays of them (on one line or several), other values as text. A
    /// table declared twice, or a bare dotted key -- which TOML reads as a nested table
    /// -- fails the test.
    private Map<String, Map<String, Object>> parseToml(String toml, String label) {
        Map<String, Map<String, Object>> out = new java.util.LinkedHashMap<String, Map<String, Object>>();
        Map<String, Object> table = new java.util.LinkedHashMap<String, Object>();
        out.put("", table);
        String pending = null;
        for (String raw : StringUtil.tokenize(toml, '\n')) {
            String line = raw.trim();
            if (pending != null) {
                pending += " " + line;
                if (!line.endsWith("]")) {
                    continue;
                }
                line = pending;
                pending = null;
            } else if (line.length() == 0 || line.startsWith("#")) {
                continue;
            } else if (line.startsWith("[")) {
                String name = line.substring(1, line.length() - 1).trim();
                assertFalse(out.containsKey(name), label + "[" + name + "] is declared once");
                table = new java.util.LinkedHashMap<String, Object>();
                out.put(name, table);
                continue;
            }
            int[] end = new int[1];
            String key;
            if (line.startsWith("\"")) {
                key = tomlString(line, 0, end);
                end[0] = line.indexOf('=', end[0]);
            } else {
                end[0] = line.indexOf('=');
                key = line.substring(0, end[0]).trim();
                assertFalse(key.indexOf('.') >= 0, label + "bare key " + key + " would be a nested table");
            }
            String value = line.substring(end[0] + 1).trim();
            if (value.startsWith("[") && !value.endsWith("]")) {
                pending = line;
                continue;
            }
            if (value.startsWith("\"")) {
                table.put(key, tomlString(value, 0, end));
            } else if (value.startsWith("[")) {
                java.util.List<String> items = new java.util.ArrayList<String>();
                int at = value.indexOf('"');
                while (at >= 0) {
                    items.add(tomlString(value, at, end));
                    at = value.indexOf('"', end[0]);
                }
                table.put(key, items);
            } else {
                table.put(key, value);
            }
        }
        return out;
    }

    /// The basic string starting at `at`, unescaped; `end[0]` is set past its closing quote.
    private static String tomlString(String text, int at, int[] end) {
        StringBuilder out = new StringBuilder();
        int i = at + 1;
        while (text.charAt(i) != '"') {
            char c = text.charAt(i++);
            if (c == '\\') {
                char e = text.charAt(i++);
                if (e == 'n') {
                    out.append('\n');
                } else if (e == 't') {
                    out.append('\t');
                } else if (e == 'r') {
                    out.append('\r');
                } else if (e == 'u') {
                    out.append((char) Integer.parseInt(text.substring(i, i + 4), 16));
                    i += 4;
                } else {
                    out.append(e);
                }
            } else {
                out.append(c);
            }
        }
        end[0] = i + 1;
        return out.toString();
    }

    private static ProjectOptions fullMaven(ProjectOptions options) {
        return options.withBuild(ProjectOptions.BuildTool.MAVEN, ProjectOptions.ProjectType.APP_WITH_BACKEND)
                .withPlatformModules(true);
    }

    private static Map<String, byte[]> mavenEntries(String pluginVersion, Template template, IDE ide, String appName,
                                                    String packageName, ProjectOptions options) throws IOException {
        return readZipEntries(mavenZip(pluginVersion, template, ide, appName, packageName, options));
    }

    private static byte[] mavenZip(String pluginVersion, Template template, IDE ide, String appName,
                                   String packageName, ProjectOptions options) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        // Maven by name: from GeneratorModel.PIP_EDITIONS_SINCE the page's own choice for
        // a Python edition is pip, which validatePipEditions covers.
        GeneratorModel.createForPluginVersion(ide, template, appName, packageName, options, pluginVersion)
                .withLayout(GeneratorModel.LAYOUT_MAVEN).writeProjectZip(output);
        return output.toByteArray();
    }

    private static boolean sameEntries(byte[] zip, byte[] other) throws Exception {
        Map<String, byte[]> entries = readZipEntries(zip);
        Map<String, byte[]> others = readZipEntries(other);
        if (!entries.keySet().equals(others.keySet())) {
            return false;
        }
        for (Map.Entry<String, byte[]> entry : entries.entrySet()) {
            if (!java.util.Arrays.equals(entry.getValue(), others.get(entry.getKey()))) {
                return false;
            }
        }
        return true;
    }

    private void validateVersionGate() throws Exception {
        assertTrue(GeneratorModel.isVersionAtLeast("7.0.275", "7.0.275"), "the gate's own release is in");
        assertFalse(GeneratorModel.isVersionAtLeast("7.0.274", "7.0.275"), "the release before it is not");
        assertTrue(GeneratorModel.isVersionAtLeast("7.0.1000", "7.0.275"), "parts compare as numbers");
        assertFalse(GeneratorModel.isVersionAtLeast("7.0.99", "7.0.275"), "parts compare as numbers, not text");
        assertTrue(GeneratorModel.isVersionAtLeast("7.1", "7.0.275"), "a newer minor is in");
        assertTrue(GeneratorModel.isVersionAtLeast("8.0-SNAPSHOT", "7.0.275"), "a snapshot reads as its number");
        assertFalse(GeneratorModel.isVersionAtLeast("", "7.0.275"), "no version is not newer");
        assertEqual(Boolean.valueOf(GeneratorModel.isVersionAtLeast(GeneratorModel.cn1PluginVersion(), LAYOUTS_VERSION)),
                Boolean.valueOf(GeneratorModel.isMavenLayoutChoiceOffered()),
                "the UI offers the layouts exactly when the current plugin has them");

        // Before the gate a download is exactly today's, whatever the options say.
        byte[] defaults = mavenZip(LEGACY_VERSION, Template.BAREBONES, IDE.INTELLIJ, "GateApp", "com.acme.gate",
                ProjectOptions.defaults());
        byte[] minimalAsked = mavenZip(LEGACY_VERSION, Template.BAREBONES, IDE.INTELLIJ, "GateApp", "com.acme.gate",
                mavenOptions(ProjectOptions.ProjectType.APP, false));
        byte[] fullAsked = mavenZip(LEGACY_VERSION, Template.BAREBONES, IDE.INTELLIJ, "GateApp", "com.acme.gate",
                mavenOptions(ProjectOptions.ProjectType.APP_WITH_BACKEND, true));
        // Entry by entry, not byte by byte: an entry is stamped with the time it
        // was written, to two seconds, so two archives of the same files differ
        // whenever the clock crosses one of those between them.
        assertTrue(sameEntries(defaults, minimalAsked) && sameEntries(defaults, fullAsked),
                "Before the gate the project type and modules choice must not change a Maven download");
        Map<String, byte[]> legacy = readZipEntries(defaults);
        assertNotNull(legacy.get("javase/pom.xml"), "Before the gate a Maven app keeps its platform modules");
        assertNotNull(legacy.get("backend/pom.xml"), "Before the gate a Maven app keeps its backend module");
        String legacyRoot = getText(legacy, "pom.xml");
        assertFalse(legacyRoot.indexOf("<exists>${basedir}/javase/pom.xml</exists>") >= 0,
                "Before the gate the root pom is not touched");
        assertContains(legacyRoot, "<activeByDefault>true</activeByDefault>", "Before the gate javase stays the default");
        String legacyCommon = getText(legacy, "common/pom.xml");
        assertFalse(legacyCommon.indexOf("compile-javase-natives") >= 0,
                "Before the gate common/pom.xml must not bind goals the plugin does not have");
        assertNull(legacy.get("common/src/desktop/resources/NativeTheme.res"), "Before the gate nothing moves");

        // From the gate on the default is the minimal layout.
        Map<String, byte[]> minimal = mavenEntries(LAYOUTS_VERSION, Template.BAREBONES, IDE.INTELLIJ, "GateApp",
                "com.acme.gate", ProjectOptions.defaults());
        assertNull(minimal.get("javase/pom.xml"), "From the gate a Maven app is minimal by default");
        assertNull(minimal.get("backend/pom.xml"), "From the gate the backend module is opt-in");
        assertContains(getText(minimal, "common/pom.xml"), "<goal>compile-javase-natives</goal>",
                "From the gate common/pom.xml hosts the missing platforms");
    }

    /// Before the gate Maven projects always carry the backend module, so "App" and
    /// "App + backend" are the same Maven download.
    private void validateMavenProjectTypeBeforeTheGate() throws Exception {
        Map<String, byte[]> app = mavenEntries(LEGACY_VERSION, Template.BAREBONES, IDE.INTELLIJ, "SameApp",
                "com.acme.same", ProjectOptions.defaults());
        Map<String, byte[]> withBackend = mavenEntries(LEGACY_VERSION, Template.BAREBONES, IDE.INTELLIJ, "SameApp",
                "com.acme.same", mavenOptions(ProjectOptions.ProjectType.APP_WITH_BACKEND, false));
        assertEqual(app.keySet(), withBackend.keySet(), "Maven App and App + backend should be the same download");
        assertNotNull(app.get("backend/pom.xml"), "Maven projects keep the backend module");
        assertFalse(getText(app, "backend/pom.xml").indexOf("cn1.backend.database") >= 0,
                "The generic backend module declares no engine property");

        Map<String, byte[]> minimal = mavenEntries(LAYOUTS_VERSION, Template.BAREBONES, IDE.INTELLIJ, "SameApp",
                "com.acme.same", ProjectOptions.defaults());
        Map<String, byte[]> minimalWithBackend = mavenEntries(LAYOUTS_VERSION, Template.BAREBONES, IDE.INTELLIJ,
                "SameApp", "com.acme.same", mavenOptions(ProjectOptions.ProjectType.APP_WITH_BACKEND, false));
        for (String path : minimalWithBackend.keySet()) {
            if (!minimal.containsKey(path)) {
                // The module, and the shortcuts that start it.
                assertTrue(path.startsWith("backend/") || "run-server.sh".equals(path)
                                || "run-server.bat".equals(path)
                                || ".idea/runConfigurations/Run_Server.xml".equals(path),
                        "From the gate App + backend adds only backend/ and its shortcuts: " + path);
            }
        }
        assertNotNull(minimalWithBackend.get("backend/pom.xml"), "From the gate App + backend has the backend module");
        assertNull(minimal.get("run-server.sh"), "An app with no server has no server shortcut");
        assertContains(getText(minimalWithBackend, "run-server.sh"), GeneratorModel.SERVER_MAVEN_ARGS,
                "run-server.sh starts the server through the reactor");
        assertContains(getText(minimalWithBackend, "run-server.bat"), GeneratorModel.SERVER_MAVEN_ARGS,
                "run-server.bat starts the server through the reactor");
        // Every IDE hands each goal or argument entry to Maven as ONE argument,
        // so a multi-word entry is a single unknown option and no goal runs.
        String intellij = getText(minimalWithBackend, ".idea/runConfigurations/Run_Server.xml");
        String[] words = GeneratorModel.tokens("-Dcn1.backend.jvmArgs=-Dcn1.profile=dev "
                + GeneratorModel.SERVER_MAVEN_ARGS);
        for (int i = 0; i < words.length; i++) {
            assertContains(intellij, "<option value=\"" + words[i] + "\" />",
                    "IntelliJ's Run Server passes " + words[i] + " as an argument of its own");
        }
        Map<String, byte[]> vscode = mavenEntries(LAYOUTS_VERSION, Template.BAREBONES, IDE.VS_CODE,
                "SameApp", "com.acme.same", mavenOptions(ProjectOptions.ProjectType.APP_WITH_BACKEND, false));
        assertContains(getText(vscode, ".vscode/tasks.json"), "\"-pl\", \"backend\", \"-am\"",
                "VS Code's Run Server passes each argument as an element of its own");
        Map<String, byte[]> netbeans = mavenEntries(LAYOUTS_VERSION, Template.BAREBONES, IDE.NETBEANS,
                "SameApp", "com.acme.same", mavenOptions(ProjectOptions.ProjectType.APP_WITH_BACKEND, false));
        assertContains(getText(netbeans, "nbactions.xml"), "<goal>-pl</goal>",
                "NetBeans' Run Server builds only the server and what it needs");
        assertContains(getText(minimalWithBackend, "README.md"), "./run-server.sh",
                "the README starts the server with the launcher");
    }

    private static final String[] PLATFORM_DIRS = {"android/", "ios/", "javase/", "javascript/", "linux/", "win/"};

    /// Every Maven download from the gate on, per template, project type, layout and IDE.
    private void validateMavenLayoutCombination(Template template, ProjectOptions.ProjectType type, boolean allModules,
                                                IDE ide) throws Exception {
        String mainClassName = "Mvn" + template.ordinal() + type.ordinal() + (allModules ? 1 : 0) + ide.ordinal() + "App";
        String packageName = "com.acme.m" + template.ordinal() + ".t" + type.ordinal() + ".i" + ide.ordinal();
        String label = template + "/" + type + "/" + (allModules ? "full" : "minimal") + "/" + ide + ": ";
        String version = template.isFullStack() ? GeneratorModel.templateSince(template) : LAYOUTS_VERSION;
        byte[] zipData = mavenZip(version, template, ide, mainClassName, packageName,
                mavenOptions(type, allModules));
        Map<String, byte[]> entries = readZipEntries(zipData);
        String rootPom = getText(entries, "pom.xml");
        assertContains(rootPom, "<cn1.plugin.version>" + version + "</cn1.plugin.version>",
                label + "the root pom should name the plugin the download was generated against");
        assertCodenameOneRepository(rootPom, label);
        assertNotNull(entries.get("mvnw"), label + "missing mvnw");
        assertTrue(unixMode(zipData, "mvnw") == 0100755, label + "mvnw must extract executable");
        for (String path : entries.keySet()) {
            assertFalse(path.indexOf("com/example/myapp") >= 0, label + "unrefactored placeholder path: " + path);
            assertFalse(path.startsWith("gradle") || path.endsWith(".kts"), label + "Gradle file leaked: " + path);
        }

        if (type.hasNoClient()) {
            validateMavenBackendOnly(entries, type, ide, packageName, label);
            return;
        }

        for (String path : entries.keySet()) {
            for (int i = 0; i < PLATFORM_DIRS.length; i++) {
                if (!allModules) {
                    assertFalse(path.startsWith(PLATFORM_DIRS[i]), label + "minimal app has a platform module: " + path);
                }
            }
            if (type != ProjectOptions.ProjectType.APP_WITH_BACKEND) {
                assertFalse(path.startsWith("backend/"), label + "backend module without asking: " + path);
            }
        }
        if (allModules) {
            assertGeneratedPomCoordinates(entries, packageName, mainClassName);
            assertContains(rootPom, "<activeByDefault>true</activeByDefault>", label + "full keeps javase as the default");
        } else {
            assertFalse(rootPom.indexOf("<activeByDefault>") >= 0,
                    label + "a minimal root pom must not activate a javase module it does not have");
            assertNotNull(entries.get("common/src/desktop/resources/NativeTheme.res"),
                    label + "the desktop native theme moves to common");
            assertContains(getText(entries, "README.md"), "every platform is built from it",
                    label + "README should describe the minimal layout");
            for (String ideFile : new String[] {".idea/compiler.xml", ".idea/encodings.xml"}) {
                if (entries.containsKey(ideFile)) {
                    assertFalse(getText(entries, ideFile).indexOf("javase") >= 0,
                            label + ideFile + " names a javase module the project does not have");
                }
            }
        }
        if (type == ProjectOptions.ProjectType.APP_WITH_BACKEND) {
            assertNotNull(entries.get("backend/pom.xml"), label + "App + backend has the backend module");
            assertFalse(getText(entries, "backend/pom.xml").indexOf("cn1.backend.database") >= 0,
                    label + "the backend module declares no engine property");
            assertContains(getText(entries, "README.md"), "## Backend", label + "README should explain the backend");
        }
        if (template.isFullStack()) {
            assertFullStackProject(template, entries, zipData, packageName, mainClassName, label);
        } else {
            assertNull(entries.get("shared/pom.xml"), label + "only a full-stack template has a shared module");
            assertFalse(rootPom.indexOf("<module>shared</module>") >= 0,
                    label + "the root pom names a shared module the project does not have");
        }
        String[] modules = {"javascript", "ios", "win", "linux", "backend", "android", "javase"};
        for (int i = 0; i < modules.length; i++) {
            assertContains(removeWhitespace(rootPom), "<file><exists>${basedir}/" + modules[i] + "/pom.xml</exists></file>",
                    label + "the " + modules[i] + " profile should add the module only when it exists");
        }
        String commonPom = getText(entries, "common/pom.xml");
        assertContains(commonPom, "<goal>compile-javase-natives</goal>", label + "common should host javase");
        assertContains(commonPom, "<id>cn1-host-android</id>", label + "common should host android");
        assertTrue(commonPom.indexOf("<id>simulator</id>") == commonPom.lastIndexOf("<id>simulator</id>"),
                label + "common/pom.xml must declare the simulator profile once");
        assertCommonPom(entries, template, packageName, mainClassName, true);
        assertNotNull(entries.get("build.sh"), label + "an app keeps its launchers");
        assertNotNull(entries.get("common/codenameone_settings.properties"), label + "missing app settings");
    }

    private void validateMavenBackendOnly(Map<String, byte[]> entries, ProjectOptions.ProjectType type, IDE ide, String packageName, String label) {
        assertFalse(getText(entries, "pom.xml").indexOf("cn1.backend.database") >= 0,
                label + "a backend-only pom declares no engine property");
        String packagePath = packageName.replace('.', '/');
        for (String path : entries.keySet()) {
            assertFalse(path.startsWith("common/") || path.startsWith("backend/"),
                    label + "a backend-only project is the server alone: " + path);
            assertFalse(path.endsWith("/pom.xml"), label + "a backend-only project has one pom: " + path);
            assertFalse(path.equals("build.sh") || path.equals("run.sh") || path.equals("build.bat")
                    || path.equals("run.bat") || path.equals("AGENTS.md") || path.startsWith(".agent-skills/"),
                    label + "app file leaked into a backend-only project: " + path);
            if (path.endsWith(".java") || path.endsWith(".properties") || path.endsWith(".md")
                    || path.endsWith(".xml") || path.endsWith(".json")) {
                String text = getText(entries, path);
                assertFalse(text.indexOf("gradle") >= 0 || text.indexOf("Gradle") >= 0,
                        label + path + " mentions Gradle");
                assertFalse(text.indexOf("__BACKEND__") >= 0 || text.indexOf("${package}") >= 0,
                        label + path + " has an unrendered token");
            }
        }
        String pom = removeWhitespace(getText(entries, "pom.xml"));
        assertFalse(pom.indexOf("<parent>") >= 0, label + "a backend-only pom has no parent");
        assertContains(pom, "<artifactId>codenameone-backend</artifactId>", label + "the backend runtime");
        assertContains(pom, "<goal>process-annotations</goal>", label + "the generated entry point");
        assertContains(pom, "<groupId>" + packageName + "</groupId>", label + "the chosen groupId");
        assertNotNull(entries.get("application.properties"), label + "settings at the root");
        assertNotNull(entries.get(".gitignore"), label + "missing .gitignore");
        if (type == ProjectOptions.ProjectType.COMMAND_LINE) {
            // A command-line tool shares the server's single-module layout but
            // has no server: no dev profile, no API, no cn1:backend run actions.
            String hello = getText(entries, "src/main/java/" + packagePath + "/Hello.java");
            assertContains(hello, "package " + packageName + ";", label + "Hello.java in the chosen package");
            return;
        }
        assertNotNull(entries.get("application-dev.properties"), label + "dev profile at the root");
        String api = getText(entries, "src/main/java/" + packagePath + "/Api.java");
        assertContains(api, "package " + packageName + ";", label + "Api.java in the chosen package");
        assertContains(api, "./mvnw cn1:backend", label + "Api.java should give the Maven command");
        assertNotNull(entries.get("src/main/java/" + packagePath + "/Greeter.java"), label + "missing Greeter.java");
        assertContains(getText(entries, "README.md"), "./mvnw cn1:backend-package", label + "README should give the goals");
        if (ide == IDE.INTELLIJ) {
            assertContains(getText(entries, ".idea/runConfigurations/Run_Backend.xml"), "<option value=\"cn1:backend\" />",
                    label + "IntelliJ should run the backend");
            assertNull(entries.get(".idea/workspace.xml"), label + "the app's IntelliJ workspace must not ship");
        } else if (ide == IDE.VS_CODE) {
            assertContains(getText(entries, ".vscode/tasks.json"), "cn1:backend-package", label + "VS Code tasks");
        } else if (ide == IDE.NETBEANS) {
            assertNull(entries.get("nbactions.xml"), label + "the app's NetBeans actions must not ship");
        }
    }

    /// The translation from a template's pom to build.gradle.kts, checked directly
    /// on the build script.
    private void validateGradleTemplateDependencies() {
        String script = GeneratorModel.create(IDE.INTELLIJ, Template.KOTLIN, "LibsApp", "com.acme.libs",
                gradleOptions(ProjectOptions.ProjectType.APP)).gradleAppBuildScript("// c\ndependencies {\n}\n");
        assertContains(script, "dependencies {\n    implementation(\"org.jetbrains.kotlin:kotlin-stdlib:"
                        + GeneratorModel.KOTLIN_VERSION + "\")",
                "Template libraries should become lines inside dependencies {}");
        assertContains(script, "implementation(\"org.jetbrains:annotations:13.0\")",
                "Every template library should be declared");
        String bare = GeneratorModel.create(IDE.INTELLIJ, Template.BAREBONES, "LibsApp", "com.acme.libs",
                gradleOptions(ProjectOptions.ProjectType.APP)).gradleAppBuildScript("dependencies {\n}\n");
        assertEqual("dependencies {\n}\n", bare, "A template with no libraries leaves the build script alone");
    }

    /// AGENTS.md is the one skill file that states commands outright, so it comes in
    /// a Maven and a Gradle variant; the SKILL.md body covers both layouts itself.
    private void validateAgentsMdMatchesBuildTool() throws Exception {
        Map<String, byte[]> gradle = readZipEntries(createProjectZip(IDE.INTELLIJ, Template.BAREBONES, "AgentsGradle",
                "com.acme.agents", gradleOptions(ProjectOptions.ProjectType.APP)));
        String gradleAgents = getText(gradle, "AGENTS.md");
        assertFalse(gradleAgents.indexOf("mvn ") >= 0, "A Gradle project's AGENTS.md must not give Maven commands");
        assertFalse(gradleAgents.indexOf("common/src") >= 0, "A Gradle project's AGENTS.md must not use Maven paths");
        assertContains(gradleAgents, "./gradlew run", "A Gradle project's AGENTS.md should say how to run it");
        assertContains(gradleAgents, ".agent-skills/codename-one/SKILL.md", "AGENTS.md should point at the skill");

        Map<String, byte[]> maven = readZipEntries(createProjectZip(IDE.INTELLIJ, Template.BAREBONES, "AgentsMaven",
                "com.acme.agents"));
        String mavenAgents = getText(maven, "AGENTS.md");
        assertContains(mavenAgents, "mvn -pl common cn1:run", "A Maven project's AGENTS.md keeps its Maven commands");
        assertFalse(mavenAgents.indexOf("gradlew") >= 0, "A Maven project's AGENTS.md must not give Gradle commands");

        String skill = getText(gradle, ".agent-skills/codename-one/SKILL.md");
        assertContains(skill, "settings.gradle.kts", "SKILL.md should teach an agent to recognise the Gradle layout");
    }

    private void validateGradleLocalization() throws Exception {
        ProjectOptions options = new ProjectOptions(ProjectOptions.ThemeMode.LIGHT, ProjectOptions.Accent.DEFAULT,
                true, true, ProjectOptions.PreviewLanguage.ENGLISH, ProjectOptions.JavaVersion.JAVA_17, null,
                ProjectOptions.BuildTool.GRADLE, ProjectOptions.ProjectType.APP);
        for (Template template : new Template[] {Template.BAREBONES, Template.KOTLIN}) {
            Map<String, byte[]> entries = readZipEntries(createProjectZip(IDE.INTELLIJ, template, "L10nApp",
                    "com.acme.l10n", options));
            assertNotNull(entries.get("src/main/l10n/messages.properties"),
                    "Gradle bundles belong in src/main/l10n, where the CSS compiler bakes them into theme.res");
            assertNotNull(entries.get("src/main/l10n/messages_he.properties"), "Gradle should ship every bundle");
            String main = getText(entries, template.IS_KOTLIN
                    ? "src/main/kotlin/com/acme/l10n/L10nApp.kt" : "src/main/java/com/acme/l10n/L10nApp.java");
            assertContains(main, "setBundle", "The Gradle starter should install the localization bundle too");
        }
    }

    /// The Unix mode ProjectZipPermissions stored for `name`, read from the ZIP's
    /// central directory (zipme does not expose external attributes).
    private static int unixMode(byte[] zip, String name) throws IOException {
        int end = zip.length - 22;
        int count = (zip[end + 10] & 255) | ((zip[end + 11] & 255) << 8);
        int offset = readInt(zip, end + 16);
        for (int i = 0; i < count; i++) {
            int nameLength = (zip[offset + 28] & 255) | ((zip[offset + 29] & 255) << 8);
            int extra = (zip[offset + 30] & 255) | ((zip[offset + 31] & 255) << 8);
            int comment = (zip[offset + 32] & 255) | ((zip[offset + 33] & 255) << 8);
            String entryName = new String(zip, offset + 46, nameLength, "UTF-8");
            if (entryName.equals(name)) {
                return readInt(zip, offset + 38) >>> 16;
            }
            offset += 46 + nameLength + extra + comment;
        }
        throw new IOException("No entry " + name);
    }

    private static int readInt(byte[] data, int offset) {
        return (data[offset] & 255) | ((data[offset + 1] & 255) << 8)
                | ((data[offset + 2] & 255) << 16) | ((data[offset + 3] & 255) << 24);
    }

    private void validateAppendedCustomCssGeneration() throws Exception {
        String mainClassName = "DemoAdvancedTheme";
        String packageName = "com.acme.advanced.theme";
        String customCss = "Button {\n    border-radius: 0;\n}\n";
        ProjectOptions options = new ProjectOptions(
                ProjectOptions.ThemeMode.LIGHT,
                ProjectOptions.Accent.BLUE,
                true,
                true,
                ProjectOptions.PreviewLanguage.ENGLISH,
                ProjectOptions.JavaVersion.JAVA_8,
                customCss
        );

        byte[] zipData = createProjectZip(IDE.INTELLIJ, Template.BAREBONES, mainClassName, packageName, options);
        Map<String, byte[]> entries = readZipEntries(zipData);

        String themeCss = getText(entries, "common/src/main/css/theme.css");
        assertContains(themeCss, "Initializr Theme Overrides", "Theme CSS should include generated theme overrides marker");
        assertContains(themeCss, "background-color: #1d4ed8", "Theme CSS should preserve selected accent overrides when custom CSS is appended");
        assertContains(themeCss, "Initializr Appended Custom CSS", "Theme CSS should include appended custom CSS marker");
        assertContains(themeCss, "border-radius: 0", "Theme CSS should include custom advanced CSS");
    }

    private void validateCustomCssWithoutPresetOverrides() throws Exception {
        String mainClassName = "DemoCustomOnly";
        String packageName = "com.acme.custom.only";
        String customCss = "Button {\n    border-radius: 0;\n}\n";
        ProjectOptions options = new ProjectOptions(
                ProjectOptions.ThemeMode.LIGHT,
                ProjectOptions.Accent.DEFAULT,
                true,
                true,
                ProjectOptions.PreviewLanguage.ENGLISH,
                ProjectOptions.JavaVersion.JAVA_8,
                customCss
        );

        byte[] zipData = createProjectZip(IDE.INTELLIJ, Template.BAREBONES, mainClassName, packageName, options);
        Map<String, byte[]> entries = readZipEntries(zipData);

        String themeCss = getText(entries, "common/src/main/css/theme.css");
        assertFalse(themeCss.indexOf("Initializr Theme Overrides") >= 0, "Theme CSS should not add preset overrides for light/default mode");
        assertContains(themeCss, "Initializr Appended Custom CSS", "Theme CSS should include custom CSS marker in custom-only mode");
        assertContains(themeCss, "border-radius: 0", "Theme CSS should include custom CSS in custom-only mode");
    }

    private void validateThemeCssCompilesForAllVariants() {
        for (ProjectOptions.ThemeMode mode : ProjectOptions.ThemeMode.values()) {
            for (ProjectOptions.Accent accent : ProjectOptions.Accent.values()) {
                validateThemeCssCompiles(new ProjectOptions(
                        mode,
                        accent,
                        true,
                        true,
                        ProjectOptions.PreviewLanguage.ENGLISH,
                        ProjectOptions.JavaVersion.JAVA_8
                ));
                validateThemeCssCompiles(new ProjectOptions(
                        mode,
                        accent,
                        false,
                        true,
                        ProjectOptions.PreviewLanguage.ENGLISH,
                        ProjectOptions.JavaVersion.JAVA_8,
                        "Button { border-radius: 0; }"
                ));
            }
        }
    }

    private void validateThemeCssCompiles(ProjectOptions options) {
        String css = GeneratorModel.buildThemeOverrides(options);
        if (css == null || css.trim().length() == 0) {
            return;
        }
        MutableResource resource = new MutableResource();
        new CSSThemeCompiler().compile(css, resource, "CompileCheckTheme");
        assertNotNull(resource.getTheme("CompileCheckTheme"), "Generated CSS should compile to a theme");
    }

    private void validateClaudeSkillBundled() throws Exception {
        // Every generated project ships the Codename One authoring skill under
        // .claude/skills/codename-one/ so that Claude Code in the new project picks up
        // CN1 conventions automatically. Regression: catch accidental deletion of any
        // file in the skill set, and confirm template-token rewriting still applies to
        // markdown bodies (e.g. MyAppName -> the real main class name).
        String mainClassName = "DemoSkillBundle";
        String packageName = "com.acme.skillbundle";
        byte[] zipData = createProjectZip(IDE.INTELLIJ, Template.BAREBONES, mainClassName, packageName);
        Map<String, byte[]> entries = readZipEntries(zipData);

        String[] expectedSkillEntries = new String[] {
                ".agent-skills/codename-one/SKILL.md",
                ".agent-skills/codename-one/references/build-and-run.md",
                ".agent-skills/codename-one/references/build-hints.md",
                ".agent-skills/codename-one/references/java-api-subset.md",
                ".agent-skills/codename-one/references/ui-components.md",
                ".agent-skills/codename-one/references/component-catalog.md",
                ".agent-skills/codename-one/references/capabilities/README.md",
                ".agent-skills/codename-one/references/capabilities/mcp-servers.md",
                ".agent-skills/codename-one/references/css.md",
                ".agent-skills/codename-one/references/swing-comparison.md",
                ".agent-skills/codename-one/references/html-css-cheatsheet.md",
                ".agent-skills/codename-one/references/android-to-cn1.md",
                ".agent-skills/codename-one/references/testing-and-screenshots.md",
                ".agent-skills/codename-one/references/mobile-adaptability.md",
                ".agent-skills/codename-one/references/native-interfaces.md",
                ".agent-skills/codename-one/references/cn1libs.md",
                ".agent-skills/codename-one/references/snapshot-builds.md",
                ".agent-skills/codename-one/references/debugging.md",
                ".agent-skills/codename-one/references/mcp-agent-control.md",
                ".agent-skills/codename-one/references/on-device-debugging.md",
                ".agent-skills/codename-one/references/ai-and-speech.md",
                ".agent-skills/codename-one/references/backend.md",
                ".agent-skills/codename-one/references/full-stack-loop.md",
                ".agent-skills/codename-one/references/deployment.md",
                ".agent-skills/codename-one/templates/deploy/build-linux.sh",
                ".agent-skills/codename-one/templates/deploy/myapp.service",
                ".agent-skills/codename-one/references/demos.md",
                ".agent-skills/codename-one/references/compatibility.md",
                ".agent-skills/codename-one/references/flutter-to-cn1.md",
                ".agent-skills/codename-one/tools/README.md",
                ".agent-skills/codename-one/tools/IsApiSupported.java",
                ".agent-skills/codename-one/tools/IsCssValid.java",
                ".agent-skills/codename-one/tools/UiLint.java",
                ".agent-skills/codename-one/tools/UiShots.java",
                ".agent-skills/codename-one/tools/Sim.java"
        };
        for (int i = 0; i < expectedSkillEntries.length; i++) {
            assertNotNull(entries.get(expectedSkillEntries[i]),
                    "Skill bundle missing: " + expectedSkillEntries[i]);
        }

        String skillMd = getText(entries, ".agent-skills/codename-one/SKILL.md");
        assertContains(skillMd, "name: codename-one", "SKILL.md should preserve frontmatter slug");
        assertContains(skillMd, mainClassName + " extends Lifecycle",
                "SKILL.md placeholders should be rewritten to the project's main class");

        String testingMd = getText(entries, ".agent-skills/codename-one/references/testing-and-screenshots.md");
        assertContains(testingMd, mainClassName + "().runApp()",
                "Reference samples should be rewritten with the project's main class");
        assertContains(testingMd, packageName + "." + mainClassName,
                "Reference samples should be rewritten with the project's package");

        // AGENTS.md root pointer and Claude Code stub are also bundled so vendor-specific
        // discovery flows still work without forcing every agent to learn our path layout.
        String agentsMd = getText(entries, "AGENTS.md");
        assertContains(agentsMd, ".agent-skills/codename-one/SKILL.md",
                "AGENTS.md should point agents at the canonical skill location");
        // An agent that never learns the running app is drivable will only ever look at
        // screenshots, so the pointer to the MCP loop belongs in the root file too.
        assertContains(agentsMd, "references/mcp-agent-control.md",
                "AGENTS.md should point agents at the MCP control loop");
        // Same reasoning for the device loops: an agent that never learns the Android/iOS
        // build is attachable will give up at "cannot reproduce in the simulator".
        assertContains(agentsMd, "references/on-device-debugging.md",
                "AGENTS.md should point agents at the on-device debug/MCP loops");
        // And the server: an agent that does not know the backend is there, or that
        // it can be inspected over MCP, writes a client against guesses.
        assertContains(agentsMd, "references/backend.md",
                "AGENTS.md should point agents at the backend reference");

        String claudeStub = getText(entries, ".claude/skills/codename-one/SKILL.md");
        assertContains(claudeStub, "name: codename-one", "Claude stub must keep the skill frontmatter");
        assertContains(claudeStub, ".agent-skills/codename-one/SKILL.md",
                "Claude stub should redirect to the canonical skill content");

        // The win/ module is the native win32 target (not the retired UWP module),
        // so Java 17 projects ship it just like Java 8 projects do.
        assertNotNull(entries.get("win/pom.xml"),
                "Java 17 projects should bundle the win32 (win/) module");
        String rootPom = getText(entries, "pom.xml");
        assertContains(rootPom, "<id>win</id>",
                "Java 17 root pom should retain the win32 module activation profile");
        assertCodenameOneRepository(rootPom, "Java 17");

        // The backend module ships in every download but builds only when asked for
        // by -Dcodename1.platform=backend, so a client-only app pays nothing for it.
        assertNotNull(entries.get("backend/pom.xml"),
                "projects should bundle the backend module");
        assertNotNull(entries.get("backend/src/main/java/" + packageName.replace('.', '/') + "/Api.java"),
                "the backend module should ship a working controller, not an empty module");
        assertContains(getText(entries, "backend/src/main/java/"
                        + packageName.replace('.', '/') + "/Api.java"),
                "@RestController",
                "the generated server should be annotated, not a hand-written main");
        assertContains(rootPom, "<id>backend</id>",
                "root pom should carry the backend module activation profile");
        String backendPom = getText(entries, "backend/pom.xml");
        assertContains(backendPom, "<artifactId>codenameone-backend</artifactId>",
                "the backend module should depend on the backend runtime");
        // A server has no display. Depending on the generated common module would drag
        // codenameone-core onto a classpath that cannot run it, which is the mistake the
        // module's own comment warns against -- so assert it is absent rather than trust it.
        assertFalse(backendPom.indexOf("${cn1app.name}-common") >= 0,
                "the backend module must not depend on the generated common module");
    }

    /**
     * Codename One releases are published to repo.codenameone.com, not Maven Central, so
     * a generated project must declare that repository. Losing it is invisible at
     * generation time -- Central still serves every version published before the
     * cutover -- and surfaces only as a project that never sees a new release.
     *
     * Both lists are asserted because Maven resolves dependencies through
     * &lt;repositories&gt; and build plugins through &lt;pluginRepositories&gt;: a
     * project holding only the first downloads codenameone-core and still fails to find
     * a newer codenameone-maven-plugin.
     */
    private void assertCodenameOneRepository(String rootPom, String label) {
        int repositories = rootPom.indexOf("<repositories>");
        int pluginRepositories = rootPom.indexOf("<pluginRepositories>");
        assertTrue(repositories >= 0, label + " root pom should declare <repositories>");
        assertTrue(pluginRepositories > repositories,
                label + " root pom should declare <pluginRepositories> after <repositories>");
        assertContains(rootPom.substring(repositories, pluginRepositories),
                "https://repo.codenameone.com/maven2",
                label + " root pom should resolve dependencies from the Codename One repository");
        assertContains(rootPom.substring(pluginRepositories),
                "https://repo.codenameone.com/maven2",
                label + " root pom should resolve plugins from the Codename One repository");
    }

    private void validateLegacyJava8Generation() throws Exception {
        String mainClassName = "DemoJava8";
        String packageName = "com.acme.java8";
        ProjectOptions options = new ProjectOptions(
                ProjectOptions.ThemeMode.LIGHT,
                ProjectOptions.Accent.DEFAULT,
                true,
                true,
                ProjectOptions.PreviewLanguage.ENGLISH,
                ProjectOptions.JavaVersion.JAVA_8
        );

        byte[] zipData = createProjectZip(IDE.INTELLIJ, Template.BAREBONES, mainClassName, packageName, options);
        Map<String, byte[]> entries = readZipEntries(zipData);

        assertCommonPom(entries, Template.BAREBONES, packageName, mainClassName, false);
        assertSettings(entries, Template.BAREBONES, packageName, mainClassName, false);
        assertMainSourceFile(entries, Template.BAREBONES, packageName, mainClassName, true);
        assertLocalizationBundles(entries, Template.BAREBONES, true);

        String intellijMisc = getText(entries, ".idea/misc.xml");
        assertContains(intellijMisc, "languageLevel=\"JDK_1_8\"", "Java 8 selection should write JDK_1_8 IntelliJ language level");

        // Skill is Java 17-only. Confirm we don't ship it into a Java 8 project,
        // where the skill's "use var / records / text blocks" guidance would be wrong.
        assertNull(entries.get(".agent-skills/codename-one/SKILL.md"),
                "Java 8 projects should not bundle the agent skill (Java 17-only)");
        assertNull(entries.get(".claude/skills/codename-one/SKILL.md"),
                "Java 8 projects should not bundle the Claude Code skill stub (Java 17-only)");
        assertNull(entries.get("AGENTS.md"),
                "Java 8 projects should not bundle the AGENTS.md root pointer (Java 17-only)");

        // Both Java 8 and Java 17 projects ship the native win32 (win/) module.
        assertNotNull(entries.get("win/pom.xml"),
                "Java 8 projects should retain the win32 (win/) module");
        String rootPom = getText(entries, "pom.xml");
        assertContains(rootPom, "<id>win</id>",
                "Java 8 root pom should retain the win32 module activation profile");
        assertCodenameOneRepository(rootPom, "Java 8");
    }

    /// The Python choice is the project `cn1 new` creates, placeholders filled the
    /// way cli.py fills them, with cn1's next steps and no Maven or Gradle file.
    private void validatePythonProject() throws Exception {
        GeneratorModel model = GeneratorModel.create(IDE.INTELLIJ, Template.PYTHON, "SnakeApp", "com.acme.snake",
                ProjectOptions.defaults());
        Map<String, byte[]> entries = model.collectProjectEntries();
        String pyproject = getText(entries, "pyproject.toml");
        assertContains(pyproject, "name = \"snakeapp\"", "pyproject.toml names the project");
        assertContains(pyproject, "package = \"com.acme.snake\"", "pyproject.toml carries the package");
        assertContains(pyproject, "display-name = \"SnakeApp\"", "pyproject.toml carries the display name");
        // Without it cn1 derives the class from the lower-cased project name: Snakeapp.
        assertContains(pyproject, "main-class = \"SnakeApp\"", "pyproject.toml carries the main class as typed");
        assertTrue(pyproject.indexOf("__") < 0, "no placeholder is left in pyproject.toml");
        assertTrue(entries.containsKey("src/main.py"), "the main module is src/main.py");
        assertTrue(entries.containsKey("css/theme.css"), "the theme is css/theme.css");
        assertTrue(entries.containsKey(".gitignore"), "gitignore is written as .gitignore");
        for (String name : entries.keySet()) {
            assertTrue(!name.endsWith(".txt") && !name.endsWith("pom.xml") && !name.endsWith(".gradle.kts")
                    && !name.startsWith("mvnw"), "a Python project has no " + name);
        }
        GeneratorModel.NextSteps next = model.nextSteps();
        assertContains(next.unixCommands, "pip install codenameone", "Python next steps install the cn1 command");
        assertContains(next.unixCommands, "cn1 run", "Python next steps run the app");
        assertTrue(!next.cloudBuild, "Python next steps run in the simulator, not a cloud build");
        assertTrue(model.isPython(), "the model reports a Python project");
    }

    private void validateCoordinateGuardRejectsBrokenArtifacts() throws Exception {
        String mainClassName = "CoordinateGuardApp";
        String packageName = "com.acme.coordinate.guard";
        GeneratorModel model = GeneratorModel.create(IDE.INTELLIJ, Template.BAREBONES, mainClassName, packageName,
                fullMaven(ProjectOptions.defaults()));
        Map<String, byte[]> entries = model.collectProjectEntries();
        String javascriptPom = getText(entries, "javascript/pom.xml");

        entries.put("javascript/pom.xml", StringUtil.replaceAll(
                javascriptPom,
                packageName,
                "com.codename1.initializr"
        ).getBytes("UTF-8"));
        assertCoordinateGuardRejects(model, entries,
                "Initializr application coordinates must never leak into a generated platform POM");

        entries.put("javascript/pom.xml", StringUtil.replaceAll(
                javascriptPom,
                "1.0-SNAPSHOT",
                "9.9-BROKEN"
        ).getBytes("UTF-8"));
        assertCoordinateGuardRejects(model, entries,
                "A platform POM version that differs from the generated reactor must be rejected");
    }

    private void validateLocaleIndependentArtifactIds() throws Exception {
        Locale originalLocale = Locale.getDefault();
        try {
            Locale.setDefault(new Locale("tr", "TR"));
            String mainClassName = "IntegrityIndex";
            String packageName = "com.acme.locale.guard";
            byte[] zipData = createProjectZip(IDE.INTELLIJ, Template.BAREBONES, mainClassName, packageName);
            Map<String, byte[]> entries = readZipEntries(zipData);
            assertGeneratedPomCoordinates(entries, packageName, mainClassName);
            assertContains(getText(entries, "javascript/pom.xml"),
                    "<artifactId>integrityindex-javascript</artifactId>",
                    "Artifact IDs must use locale-independent lowercase under a Turkish default locale");
        } finally {
            Locale.setDefault(originalLocale);
        }
    }

    private void assertCoordinateGuardRejects(
            GeneratorModel model,
            Map<String, byte[]> entries,
            String message
    ) throws Exception {
        boolean rejected = false;
        try {
            model.validateGeneratedPomCoordinates(entries);
        } catch (IOException expected) {
            rejected = true;
        }
        assertTrue(rejected, message);
    }

    private void validateJava17DefaultRegressionFixes() throws Exception {
        String mainClassName = "DemoJava17Regression";
        String packageName = "com.acme.java17regression";
        ProjectOptions options = new ProjectOptions(
                ProjectOptions.ThemeMode.LIGHT,
                ProjectOptions.Accent.DEFAULT,
                true,
                true,
                ProjectOptions.PreviewLanguage.ENGLISH,
                ProjectOptions.JavaVersion.JAVA_17
        );

        byte[] zipData = createProjectZip(IDE.INTELLIJ, Template.BAREBONES, mainClassName, packageName, options);
        Map<String, byte[]> entries = readZipEntries(zipData);

        String intellijMisc = getText(entries, ".idea/misc.xml");
        assertContains(intellijMisc, "languageLevel=\"JDK_17\"", "IntelliJ misc.xml should use Java 17 language level for Java 17 projects");
        assertFalse(intellijMisc.indexOf("project-jdk-name=") >= 0, "IntelliJ misc.xml should not pin a specific JDK name");
        assertFalse(intellijMisc.indexOf("project-jdk-type=") >= 0, "IntelliJ misc.xml should not pin a specific JDK type");

        String intellijWorkspace = getText(entries, ".idea/workspace.xml");
        assertContains(intellijWorkspace, "<configuration name=\"Run in Simulator\"", "IntelliJ workspace should include Run in Simulator profile");
        assertContains(intellijWorkspace, "--add-exports=java.desktop/com.apple.eawt=ALL-UNNAMED",
                "Run in Simulator profile should export com.apple.eawt for JDK 17+");

        String androidPom = getText(entries, "android/pom.xml");
        assertContains(androidPom, "<artifactId>maven-jar-plugin</artifactId>", "Android module should configure maven-jar-plugin explicitly");
        assertContains(androidPom, "<version>3.4.1</version>", "Android module should pin maven-jar-plugin version");
        assertContains(androidPom, "<id>default-jar</id>", "Android module should target default-jar execution");
        assertContains(androidPom, "<phase>none</phase>", "Android module should disable default-jar execution to avoid duplicate attach in cn1:build");

        String iosPom = getText(entries, "ios/pom.xml");
        assertContains(iosPom, "<artifactId>maven-jar-plugin</artifactId>", "iOS module should configure maven-jar-plugin explicitly");
        assertContains(iosPom, "<version>3.4.1</version>", "iOS module should pin maven-jar-plugin version");
        assertContains(iosPom, "<id>default-jar</id>", "iOS module should target default-jar execution");
        assertContains(iosPom, "<phase>none</phase>", "iOS module should disable default-jar execution to avoid duplicate attach in cn1:build");

        String javascriptPom = getText(entries, "javascript/pom.xml");
        assertContains(javascriptPom, "<artifactId>maven-jar-plugin</artifactId>", "JavaScript module should configure maven-jar-plugin explicitly");
        assertContains(javascriptPom, "<version>3.4.1</version>", "JavaScript module should pin maven-jar-plugin version");
        assertContains(javascriptPom, "<id>default-jar</id>", "JavaScript module should target default-jar execution");
        assertContains(javascriptPom, "<phase>none</phase>", "JavaScript module should disable default-jar execution to avoid duplicate attach in cn1:build");
    }

    private void validateCombination(Template template, IDE ide) throws Exception {
        String mainClassName = "Demo" + template.ordinal() + ide.ordinal() + "App";
        String packageName = "com.acme.t" + template.ordinal() + ".i" + ide.ordinal();

        byte[] zipData = createProjectZip(ide, template, mainClassName, packageName);
        Map<String, byte[]> entries = readZipEntries(zipData);

        assertIdeFiles(ide, entries, mainClassName);
        assertGitIgnore(entries);
        assertRootPom(entries, packageName, mainClassName);
        assertCommonPom(entries, template, packageName, mainClassName, true);
        assertGeneratedPomCoordinates(entries, packageName, mainClassName);
        assertSettings(entries, template, packageName, mainClassName, true);
        assertMainSourceFile(entries, template, packageName, mainClassName, false);
        assertThemeDefaults(entries, template);
        assertLocalizationBundles(entries, template, false);
        assertNoTemplatePlaceholders(entries, template);
    }

    private void assertThemeDefaults(Map<String, byte[]> entries, Template template) {
        if (template != Template.BAREBONES && template != Template.KOTLIN) {
            return;
        }
        String themeCss = getText(entries, "common/src/main/css/theme.css");
        assertContains(themeCss, "useLargerTextScaleBool: true;", "Barebones templates should default useLargerTextScaleBool to true");
        assertContains(themeCss, "@media (prefers-color-scheme: dark)", "Default theme should adapt to dark mode out of the box");
        assertFalse(themeCss.indexOf("Initializr Theme Overrides") >= 0, "Default theme must not carry baked-in top-level theme overrides");
    }

    /// The hand-written SHA-256 against the FIPS 180-2 vectors (empty, one block,
    /// and a 56-byte message that spills the padding into a second block), and
    /// the project id against the value the website beacon test pins for the
    /// same package -- the two must agree or downloads and builds stop joining.
    private static boolean isLowerHex64(String s) {
        if (s == null || s.length() != 64) {
            return false;
        }
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (!((c >= '0' && c <= '9') || (c >= 'a' && c <= 'f'))) {
                return false;
            }
        }
        return true;
    }

    private void validateSha256Vectors() {
        assertEqual("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855", Sha256.hex(""),
                "SHA-256 of the empty string");
        assertEqual("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", Sha256.hex("abc"),
                "SHA-256 of abc");
        assertEqual("248d6a61d20638b8e5c026930c3e6039a33ce45964ff2167f6ecedd419db06c1",
                Sha256.hex("abcdbcdecdefdefgefghfghighijhijkijkljklmklmnlmnomnopnopq"),
                "SHA-256 of the two-block FIPS vector");
        assertEqual("f110a249cb67c33e0d30f847bc485759068f15989484537ed28d97c7c63ecae7",
                Sha256.hex("com.example.myapp"), "SHA-256 of com.example.myapp");
        assertEqual(Sha256.hex("com.acme.myapp"),
                GeneratorModel.create(IDE.INTELLIJ, Template.BAREBONES, "MyApp", "COM.Acme.MyApp").projectId(),
                "The project id hashes the LOWER-CASED package name, like the website beacon");
        // The default package is everyone's: such a download gets its own random id,
        // stable for that download (beacon, launchers and pom agree), new for the next.
        GeneratorModel first = GeneratorModel.create(IDE.INTELLIJ, Template.BAREBONES, "MyApp", "COM.Example.MyApp");
        GeneratorModel second = GeneratorModel.create(IDE.INTELLIJ, Template.BAREBONES, "MyApp", "com.example.myapp");
        assertEqual(first.projectId(), first.projectId(), "one download keeps one id");
        assertTrue(isLowerHex64(first.projectId()), "the random id has the hash's shape");
        assertFalse(first.projectId().equals(Sha256.hex("com.example.myapp")), "not the shared hash");
        assertFalse(first.projectId().equals(second.projectId()), "each default-package download is its own");
        assertEqual("id:" + first.projectId(), first.beaconKey(), "the page is given the id, not the package");
        assertEqual("COM.Acme.MyApp",
                GeneratorModel.create(IDE.INTELLIJ, Template.BAREBONES, "MyApp", "COM.Acme.MyApp").beaconKey(),
                "any other package is still hashed by the page");
    }

    /// Initializr Maven downloads report build progress from build.sh/build.bat:
    /// the hashed package id, the events URL and the opt-out are in both, the
    /// package name itself is in neither, and every target still runs Maven.
    private void validateLauncherTelemetry() throws IOException {
        String packageName = "com.acme.telemetryprobe";
        String id = Sha256.hex(packageName);
        for (ProjectOptions.JavaVersion version : ProjectOptions.JavaVersion.values()) {
            ProjectOptions options = new ProjectOptions(ProjectOptions.ThemeMode.LIGHT, ProjectOptions.Accent.DEFAULT,
                    true, false, ProjectOptions.PreviewLanguage.ENGLISH, version);
            String min = version == ProjectOptions.JavaVersion.JAVA_17 ? "17" : "8";
            Map<String, byte[]> entries = readZipEntries(createProjectZip(IDE.INTELLIJ, Template.BAREBONES,
                    "TelemetryProbe", packageName, options));
            String label = version + ": ";

            String sh = getText(entries, "build.sh");
            assertContains(sh, "MVNW=\"cn1_mvnw\"\n", label + "build.sh should route Maven through the reporter");
            assertFalse(sh.indexOf("MVNW=\"./mvnw\"") >= 0, label + "build.sh should not bypass the reporter");
            assertContains(sh, "CN1_PROJECT_ID=\"" + id + "\"", label + "build.sh should carry the hashed package");
            assertContains(sh, "CN1_MIN_JAVA=\"" + min + "\"", label + "build.sh should know the project's Java level");
            assertContains(sh, GeneratorModel.LAUNCHER_EVENTS_URL, label + "build.sh should report to the events URL");
            assertContains(sh, "CN1_TELEMETRY", label + "build.sh should honour the opt-out");
            assertContains(sh, "Opt out with CN1_TELEMETRY=0", label + "build.sh should explain the opt-out");
            assertContains(sh, "reason=interrupted", label + "build.sh should report Ctrl+C");
            assertContains(sh, "./mvnw \"$@\"", label + "build.sh should still run the Maven wrapper");
            assertContains(sh, "function javascript_cloud", label + "build.sh keeps every target");
            assertContains(sh, "CMD=\"jar\"", label + "build.sh keeps the local default");
            assertTrue(sh.startsWith("#!/bin/bash\n"), label + "build.sh keeps its shebang");

            String rawBat = getText(entries, "build.bat");
            // Shipped as CRLF: with LF endings cmd.exe can miss a goto label that
            // straddles one of its 512-byte reads. Checked once, then folded so the
            // layout assertions below read lines.
            assertTrue(rawBat.indexOf("\r\n") > 0 && StringUtil.replaceAll(rawBat, "\r\n", "").indexOf('\n') < 0,
                    label + "build.bat must use CRLF line endings throughout");
            String bat = StringUtil.replaceAll(rawBat, "\r\n", "\n");
            assertContains(bat, "set \"CN1_PROJECT_ID=" + id + "\"", label + "build.bat should carry the hashed package");
            assertContains(bat, "set \"CN1_MIN_JAVA=" + min + "\"", label + "build.bat should know the Java level");
            assertContains(bat, GeneratorModel.LAUNCHER_EVENTS_URL, label + "build.bat should report to the events URL");
            assertContains(bat, "if \"%CN1_TELEMETRY%\"==\"0\" goto :eof", label + "build.bat should honour the opt-out");
            // A PowerShell child can wait on stdin forever when the launcher's input
            // is redirected (IDE run configurations, CI) and hang the build -- it
            // hung the windows-latest launcher job. The duration uses %TIME% instead.
            assertFalse(spawnsPowerShell(bat), label + "build.bat must not spawn PowerShell");
            assertContains(bat, ":cn1_now", label + "build.bat times the build with cmd arithmetic");
            assertContains(bat, "set CN1_TELEMETRY=0", label + "build.bat should explain the opt-out");
            int launch = bat.indexOf("call :cn1_event \"step=launch\"");
            int jump = bat.indexOf("\ngoto %CMD%\n");
            int finish = bat.indexOf(":finish\n");
            int exit = bat.indexOf("call :cn1_event \"step=exit\"");
            assertTrue(launch > 0 && launch < jump && jump < finish && finish < exit,
                    label + "build.bat should report launch before the jump and exit in :finish");
            assertTrue(bat.indexOf("exit /b %CN1_EXIT_CODE%") < bat.indexOf(":cn1_event\n"),
                    label + "build.bat should exit before falling into the reporting subroutine");
            assertContains(bat, ":javascript_cloud", label + "build.bat keeps every target");

            for (String text : new String[] {sh, bat}) {
                assertFalse(text.indexOf(packageName) >= 0, label + "a launcher must never carry the package name");
                assertFalse(text.indexOf("__CN1_") >= 0, label + "a launcher still has a template token");
            }
            assertContains(sh, "export CN1_LAUNCHER=1", label + "build.sh should tell Maven it reports the build");
            assertContains(bat, "set \"CN1_LAUNCHER=1\"", label + "build.bat should tell Maven it reports the build");

            // Builds the launchers never see -- the IDE's run configurations, mvn by
            // hand -- report through the Codename One Maven plugin, which needs the
            // opt-in properties and to be loaded as a build extension.
            String pom = getText(entries, "pom.xml");
            assertContains(pom, "<cn1.telemetry.project>" + id + "</cn1.telemetry.project>",
                    label + "pom.xml should opt IDE builds in with the hashed package");
            assertContains(pom, "<cn1.telemetry.events>" + GeneratorModel.LAUNCHER_EVENTS_URL + "</cn1.telemetry.events>",
                    label + "pom.xml should name the events URL");
            assertContains(pom, "<version>${cn1.plugin.version}</version>\n        <extensions>true</extensions>",
                    label + "pom.xml should load the plugin as a build extension");
            assertFalse(pom.indexOf("<cn1.telemetry.project>" + packageName) >= 0,
                    label + "pom.xml must report the hash, never the package");

            String readme = getText(entries, "README.md");
            assertContains(readme, "## Build progress reporting", label + "README should explain the reporting");
            assertContains(readme, "when your IDE runs the build", label + "README should say IDE builds report");
            assertContains(readme, "cn1.telemetry.project", label + "README should say how to remove the opt-in");
            assertContains(readme, "CN1_TELEMETRY=0", label + "README should give the opt-out");
            // `set` in PowerShell does not reach build.bat's environment.
            assertContains(readme, "$Env:CN1_TELEMETRY = \"0\"", label + "README should give the PowerShell opt-out");
            assertContains(readme, "create a free Codename One account", label + "README should mention the account");
        }

        // The injection is anchored on the archetype's launcher lines; a launcher of
        // another shape is shipped untouched, never half-patched.
        GeneratorModel model = GeneratorModel.create(IDE.INTELLIJ, Template.BAREBONES, "A", "com.acme.a");
        assertEqual("<project/>", model.withIdeBuildReporting("<project/>"), "An unknown pom.xml is left alone");
        assertContains(model.withIdeBuildReportingGradle("org.gradle.caching=true\n"),
                "\ncn1.telemetry.project=" + Sha256.hex("com.acme.a") + "\n", "gradle.properties opts in");
        assertEqual("#!/bin/bash\necho hi\n", model.withShellTelemetry("#!/bin/bash\necho hi\n"),
                "An unknown build.sh is left alone");
        assertEqual("@echo off\r\ngoto %CMD%\r\n", model.withBatchTelemetry("@echo off\r\ngoto %CMD%\r\n"),
                "An unknown build.bat is left alone");
    }

    /// The post-download panel's steps: per IDE, the README's own commands, and no
    /// account line for a project with no cloud build.
    private void validateNextSteps() {
        ProjectOptions maven = ProjectOptions.defaults();
        for (IDE ide : IDE.values()) {
            GeneratorModel.NextSteps steps = GeneratorModel.create(ide, Template.BAREBONES, "StepsApp", "com.acme.steps",
                    maven).nextSteps();
            assertEqual(Integer.valueOf(3), Integer.valueOf(steps.steps.length), ide + ": three steps");
            assertContains(steps.steps[0], "stepsapp.zip", ide + ": extract names the download");
            assertTrue(steps.cloudBuild, ide + ": the first Maven build is a cloud build");
            assertEqual("./mvnw -v\n./build.sh javascript_cloud", steps.unixCommands, ide + ": README's unix commands");
            assertEqual(".\\mvnw.cmd -v\n.\\build.bat javascript_cloud", steps.windowsCommands,
                    ide + ": README's Windows commands");
        }
        assertContains(GeneratorModel.create(IDE.ECLIPSE, Template.BAREBONES, "A", "com.acme.a", maven)
                .nextSteps().steps[1], "Existing Maven Projects", "Eclipse imports a Maven project");
        GeneratorModel.NextSteps gradle = GeneratorModel.create(IDE.INTELLIJ, Template.BAREBONES, "A", "com.acme.a",
                gradleOptions(ProjectOptions.ProjectType.APP)).nextSteps();
        assertEqual("./gradlew buildJavascript", gradle.unixCommands, "Gradle's first cloud build");
        assertTrue(gradle.cloudBuild, "Gradle app builds in the cloud");
        // A complete app starts its server, then the app, as its README says.
        GeneratorModel.NextSteps complete = GeneratorModel.create(IDE.INTELLIJ, Template.WAYLINE, "A", "com.acme.a",
                maven).nextSteps();
        assertEqual("./run-server.sh\n./run.sh", complete.unixCommands, "a complete app runs its server first");
        assertEqual(".\\run-server.bat\n.\\run.bat", complete.windowsCommands,
                "and the same on Windows, runnable from PowerShell too");
        assertFalse(GeneratorModel.create(IDE.INTELLIJ, Template.WAYLINE, "A", "com.acme.a", maven)
                .stepsCanBeEmailed(), "BuildCloud has no email for a complete app's steps");
        assertFalse(GeneratorModel.create(IDE.INTELLIJ, Template.PYTHON, "A", "com.acme.a")
                .stepsCanBeEmailed(), "nor for a Python project's");
        assertTrue(GeneratorModel.create(IDE.INTELLIJ, Template.BAREBONES, "A", "com.acme.a", maven)
                .stepsCanBeEmailed(), "an empty Java app's steps can be emailed");
        assertFalse(complete.cloudBuild, "a complete app runs locally first");
        // ...and every complete app's README gives the same commands first. One the
        // pinned release offers is generated at that release, as users get it; the
        // rest (the Python editions, today) at their own gate, so they are read too.
        for (Template t : Template.values()) {
            if (!t.isFullStack()) {
                continue;
            }
            GeneratorModel model = GeneratorModel.createForPluginVersion(IDE.INTELLIJ, t, "A", "com.acme.a",
                    maven.forFullStack(), GeneratorModel.isTemplateOffered(t) ? GeneratorModel.cn1PluginVersion()
                            : GeneratorModel.templateSince(t));
            if (model.usesPipLayout()) {
                validatePipNextSteps(model, t);
                // --build maven still makes the Maven edition, whose README is read below.
                model = model.withLayout(GeneratorModel.LAYOUT_MAVEN);
            }
            String readme;
            try {
                readme = getText(model.collectProjectEntries(), "README.md");
            } catch (java.io.IOException err) {
                throw new RuntimeException(t + ": " + err, err);
            }
            String gettingStarted = readme.substring(readme.indexOf("## Getting Started"));
            gettingStarted = gettingStarted.substring(0, gettingStarted.indexOf("\n## ", 4));
            GeneratorModel.NextSteps steps = model.nextSteps();
            assertContains(gettingStarted, "./mvnw -v\n" + steps.unixCommands, t + ": README starts the server, then the app");
            assertContains(gettingStarted, ".\\mvnw.cmd -v\n" + steps.windowsCommands, t + ": and the same on Windows");
            assertFalse(gettingStarted.indexOf("build.sh javascript_cloud") >= 0
                    || gettingStarted.indexOf("build.bat javascript_cloud") >= 0, t + ": and runs no client-only cloud build");
        }
        // A complete app downloaded as its server alone keeps the server's steps.
        GeneratorModel.NextSteps completeServer = GeneratorModel.create(IDE.INTELLIJ, Template.WAYLINE, "A", "com.acme.a",
                gradleOptions(ProjectOptions.ProjectType.BACKEND_ONLY)).nextSteps();
        assertEqual("./gradlew runBackend", completeServer.unixCommands, "a complete app's server alone runs as a server");
        GeneratorModel.NextSteps backend = GeneratorModel.create(IDE.INTELLIJ, Template.BAREBONES, "A", "com.acme.a",
                gradleOptions(ProjectOptions.ProjectType.BACKEND_ONLY)).nextSteps();
        assertFalse(backend.cloudBuild, "A backend-only project has no cloud build, so no account line");
        assertEqual("./gradlew runBackend", backend.unixCommands, "A backend-only project starts its server");
    }

    /// A pip edition's README and panel install the current CLI, then start the
    /// server and the app, in that order.
    private void validatePipNextSteps(GeneratorModel model, Template t) {
        String readme;
        try {
            readme = getText(model.collectProjectEntries(), "README.md");
        } catch (java.io.IOException err) {
            throw new RuntimeException(t + ": " + err, err);
        }
        String install = "pip install -U codenameone\n";
        int start = readme.indexOf("## Run it\n");
        assertTrue(start >= 0, t + ": the pip README says how to run it");
        String runIt = readme.substring(start, readme.indexOf("\n## ", start));
        int installed = runIt.indexOf("    " + install);
        int server = runIt.indexOf("    cd server\n    cn1 run\n");
        assertTrue(installed >= 0, t + ": the pip README installs the current CLI");
        assertTrue(server > installed, t + ": then starts the server");
        assertTrue(runIt.lastIndexOf("    cn1 run\n") > server + "    cd server\n".length(), t + ": then the app");
        GeneratorModel.NextSteps steps = model.nextSteps();
        assertEqual(install + "(cd server && cn1 run)\ncn1 run", steps.unixCommands, t + ": the panel's unix commands");
        assertEqual(install + "cd server\ncn1 run\ncd ..\ncn1 run", steps.windowsCommands,
                t + ": the panel's Windows commands");
        assertFalse(steps.cloudBuild, t + ": a pip edition runs locally first");
    }

    /// A download at the current plugin version. A Maven one is the full layout, which
    /// these tests read module poms from; the layouts themselves are covered by
    /// validateMavenLayoutCombination.
    private static byte[] createProjectZip(IDE ide, Template template, String appName, String packageName) throws IOException {
        return createProjectZip(ide, template, appName, packageName, ProjectOptions.defaults());
    }

    private static byte[] createProjectZip(IDE ide, Template template, String appName, String packageName, ProjectOptions options) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        GeneratorModel.create(ide, template, appName, packageName,
                options.isGradle() ? options : fullMaven(options)).writeProjectZip(output);
        return output.toByteArray();
    }

    private static Map<String, byte[]> readZipEntries(byte[] zipData) throws IOException {
        Map<String, byte[]> entries = new HashMap<String, byte[]>();
        ByteArrayInputStream input = new ByteArrayInputStream(zipData);
        ZipInputStream zis = new ZipInputStream(input);
        try {
            ZipEntry entry = zis.getNextEntry();
            while (entry != null) {
                if (!entry.isDirectory()) {
                    ByteArrayOutputStream bos = new ByteArrayOutputStream();
                    Util.copyNoClose(zis, bos, 8192);
                    entries.put(entry.getName(), bos.toByteArray());
                    bos.close();
                }
                zis.closeEntry();
                entry = zis.getNextEntry();
            }
        } finally {
            zis.close();
            input.close();
        }
        return entries;
    }

    private void assertIdeFiles(IDE ide, Map<String, byte[]> entries, String mainClassName) {
        String runSh = getText(entries, "run.sh");
        assertContains(runSh, "certificatewizard",
                "Generated shell launcher should include Certificate Wizard command");
        assertContains(runSh, "cn1:certificatewizard",
                "Generated shell launcher should launch cn1:certificatewizard");

        String runBat = getText(entries, "run.bat");
        assertContains(runBat, "certificatewizard",
                "Generated Windows launcher should include Certificate Wizard command");
        assertContains(runBat, "cn1:certificatewizard",
                "Generated Windows launcher should launch cn1:certificatewizard");

        String readme = getText(entries, "README.md");
        assertContains(readme, "mvn cn1:certificatewizard",
                "Generated README should document the Certificate Wizard");

        String buildSh = getText(entries, "build.sh");
        assertContains(buildSh, "-Dcodename1.buildTarget=local-javascript",
                "Generated shell build launcher should build JavaScript locally");
        assertContains(buildSh, "function javascript_cloud",
                "Generated shell build launcher should retain the cloud JavaScript target");

        String buildBat = getText(entries, "build.bat");
        assertContains(buildBat, "-Dcodename1.buildTarget^=local-javascript",
                "Generated Windows build launcher should build JavaScript locally");
        assertContains(buildBat, ":javascript_cloud",
                "Generated Windows build launcher should retain the cloud JavaScript target");

        String javascriptPom = getText(entries, "javascript/pom.xml");
        assertContains(javascriptPom, "<codename1.defaultBuildTarget>local-javascript</codename1.defaultBuildTarget>",
                "Generated JavaScript module should default to a local build");

        if (ide == IDE.INTELLIJ) {
            String workspaceXml = getText(entries, ".idea/workspace.xml");
            assertContains(workspaceXml, "<configuration name=\"Certificate Wizard\"",
                    "IntelliJ workspace should include Certificate Wizard run configuration");
            assertContains(workspaceXml, "<option value=\"cn1:certificatewizard\"",
                    "IntelliJ Certificate Wizard run configuration should launch cn1:certificatewizard");
            assertContains(workspaceXml, "<configuration name=\"JavaScript Local Build\"",
                    "IntelliJ workspace should include a local JavaScript build configuration");
            assertContains(workspaceXml, "value=\"local-javascript\"",
                    "IntelliJ local JavaScript configuration should use the local builder");
            return;
        }
        if (ide == IDE.ECLIPSE) {
            assertNotNull(entries.get(mainClassName + " - Run Simulator.launch"), "Missing Eclipse launch file");
            String launchXml = getText(entries, mainClassName + " - Certificate Wizard.launch");
            assertContains(launchXml, "cn1:certificatewizard",
                    "Eclipse launch files should include Certificate Wizard");
            String localJavaScriptLaunch = getText(entries, mainClassName + " - Build Javascript Locally.launch");
            assertContains(localJavaScriptLaunch, "codename1.buildTarget=local-javascript",
                    "Eclipse launch files should include a local JavaScript build");
            return;
        }
        if (ide == IDE.NETBEANS) {
            String nbActions = getText(entries, "nbactions.xml");
            assertContains(nbActions, "CUSTOM-Open Certificate Wizard",
                    "NetBeans actions should include Certificate Wizard");
            assertContains(nbActions, "<goal>cn1:certificatewizard</goal>",
                    "NetBeans Certificate Wizard action should launch cn1:certificatewizard");
            String nbConfiguration = getText(entries, "nb-configuration.xml");
            assertContains(nbConfiguration, "<configuration id=\"Local JavaScript App\"",
                    "NetBeans configurations should include a local JavaScript build");
            assertContains(nbConfiguration, "<property name=\"codename1.buildTarget\">local-javascript</property>",
                    "NetBeans local JavaScript configuration should use the local builder");
            return;
        }
        if (ide == IDE.VS_CODE) {
            String settingsJson = getText(entries, ".vscode/settings.json");
            assertContains(settingsJson, "Tools > Certificate Wizard",
                    "VS Code Maven favorites should include Certificate Wizard");
            assertContains(settingsJson, "cn1:certificatewizard",
                    "VS Code Certificate Wizard favorite should launch cn1:certificatewizard");
            assertContains(settingsJson, "Local > JavaScript Build",
                    "VS Code Maven favorites should include a local JavaScript build");
            assertContains(settingsJson, "-Dcodename1.buildTarget=local-javascript",
                    "VS Code local JavaScript favorite should use the local builder");
        }
    }

    private void assertRootPom(Map<String, byte[]> entries, String packageName, String mainClassName) {
        String pom = getText(entries, "pom.xml");
        assertContains(pom, packageName, "Root pom should include package as groupId");
        assertContains(pom, GeneratorModel.toLowerCaseInvariant(mainClassName), "Root pom should include app artifact/name");
        assertContains(pom, "<cn1.plugin.version>7.0.294</cn1.plugin.version>",
                "Root pom should use current CN1 plugin version");
        assertContains(pom, "<cn1.version>7.0.294</cn1.version>",
                "Root pom should align CN1 runtime version with plugin version");
        assertFalse(pom.indexOf("com.example.myapp") >= 0, "Root pom still contains placeholder package");
        assertFalse(pom.indexOf("myappname") >= 0, "Root pom still contains placeholder app name");
    }

    private void assertCommonPom(Map<String, byte[]> entries, Template template, String packageName, String mainClassName, boolean expectJava17) {
        String pom = getText(entries, "common/pom.xml");
        assertContains(pom, packageName, "Common pom should include package");
        assertContains(pom, GeneratorModel.toLowerCaseInvariant(mainClassName), "Common pom should include app artifact");
        assertContains(pom, "<artifactId>codenameone-javase</artifactId>", "Common pom should include codenameone-javase test dependency");
        assertContains(pom, "<artifactId>serializer</artifactId>", "Common pom should include xalan serializer for CN1 generate-gui-sources");
        assertContains(pom, "<version>2.7.3</version>", "Common pom should pin serializer version expected by CN1 plugin classpath");
        if (expectJava17) {
            assertContains(pom, "<source>17</source>", "Common pom should default to Java 17 source");
            assertContains(pom, "<target>17</target>", "Common pom should default to Java 17 target");
        } else {
            assertContains(pom, "<source>1.8</source>", "Common pom should use Java 8 source when legacy Java 8 is selected");
            assertContains(pom, "<target>1.8</target>", "Common pom should use Java 8 target when legacy Java 8 is selected");
        }
        if (template == Template.BAREBONES || template == Template.KOTLIN || template.isFullStack()) {
            // Without the goal a @Route, a @RestClient interface or a @Mapped class
            // compiles and then does nothing: no dispatcher, client or mapper is
            // generated, and the app finds that out when it runs.
            assertContains(pom, "<goal>process-annotations</goal>",
                    "Common pom should generate what the project's annotations ask for");
            assertTrue(pom.indexOf("<goal>css</goal>") < pom.indexOf("<goal>process-annotations</goal>"),
                    "process-annotations should run in the process-classes execution, after css");
        }
        assertFalse(pom.indexOf("com.example.myapp") >= 0, "Common pom still contains placeholder package");
        assertFalse(pom.indexOf("myappname") >= 0, "Common pom still contains placeholder app name");
    }

    private void assertGeneratedPomCoordinates(Map<String, byte[]> entries, String packageName, String mainClassName) {
        String rootArtifactId = GeneratorModel.toLowerCaseInvariant(mainClassName);
        String version = "1.0-SNAPSHOT";
        String[] modules = new String[] {"common", "android", "ios", "javase", "javascript", "linux", "win"};

        for (int i = 0; i < modules.length; i++) {
            String module = modules[i];
            String pom = removeWhitespace(getText(entries, module + "/pom.xml"));
            String expectedCoordinates =
                    "</modelVersion><parent>"
                            + "<groupId>" + packageName + "</groupId>"
                            + "<artifactId>" + rootArtifactId + "</artifactId>"
                            + "<version>" + version + "</version>"
                            + "</parent>"
                            + "<groupId>" + packageName + "</groupId>"
                            + "<artifactId>" + rootArtifactId + "-" + module + "</artifactId>"
                            + "<version>" + version + "</version>";
            assertContains(pom, expectedCoordinates,
                    module + "/pom.xml must belong to the generated Maven reactor");
            assertFalse(pom.indexOf("com.codename1.initializr") >= 0,
                    module + "/pom.xml must not retain the Initializr application's groupId");
            assertFalse(pom.indexOf("<artifactId>initializr") >= 0,
                    module + "/pom.xml must not retain an Initializr application artifactId");
        }
    }

    private String removeWhitespace(String content) {
        StringBuilder out = new StringBuilder(content.length());
        for (int i = 0; i < content.length(); i++) {
            char c = content.charAt(i);
            if (!Character.isWhitespace(c)) {
                out.append(c);
            }
        }
        return out.toString();
    }

    private void assertSettings(Map<String, byte[]> entries, Template template, String packageName, String mainClassName, boolean expectJava17) {
        String settings = getText(entries, "common/codenameone_settings.properties");
        assertContains(settings, "codename1.packageName=" + packageName, "Settings should include requested package");
        assertContains(settings, "codename1.mainName=" + mainClassName, "Settings should include requested main class");
        assertContains(settings, "codename1.displayName=" + mainClassName, "Settings should include requested display name");
        assertContains(settings, "codename1.kotlin=" + String.valueOf(template.IS_KOTLIN), "Settings should include template kotlin flag");
        if (expectJava17) {
            assertContains(settings, "codename1.arg.java.version=17", "Settings should include Java 17 version by default");
        } else {
            assertFalse(settings.indexOf("codename1.arg.java.version=17") >= 0, "Settings should not force Java 17 when legacy Java 8 was selected");
        }
    }

    private void assertMainSourceFile(Map<String, byte[]> entries, Template template, String packageName, String mainClassName, boolean expectLocalizationBundles) {
        String packagePath = StringUtil.replaceAll(packageName, ".", "/");
        String path;
        if (template.IS_KOTLIN) {
            path = "common/src/main/kotlin/" + packagePath + "/" + mainClassName + ".kt";
        } else {
            path = "common/src/main/java/" + packagePath + "/" + mainClassName + ".java";
        }
        String mainSource = getText(entries, path);
        assertContains(mainSource, "package " + packageName, "Main source package was not refactored");
        assertContains(mainSource, mainClassName, "Main source class was not renamed");
        if (template == Template.BAREBONES || template == Template.KOTLIN) {
            if (expectLocalizationBundles) {
                assertContains(mainSource, "setBundle", "Barebones starter should install localization bundle");
                assertContains(mainSource, "messages", "Barebones starter should load i18n messages properties");
                if (template == Template.BAREBONES) {
                    assertContains(mainSource, "super.init(context);", "Java starter should call Lifecycle init before localization bootstrap");
                } else {
                    assertContains(mainSource, "super.init(context)", "Kotlin starter should call Lifecycle init before localization bootstrap");
                }
            } else {
                assertFalse(mainSource.indexOf("setBundle") >= 0, "Barebones starter should not install localization bundle by default");
            }
        }
    }


    private void assertLocalizationBundles(Map<String, byte[]> entries, Template template, boolean expectLocalizationBundles) {
        // Bundles MUST live under common/src/main/l10n -- that's where the CN1 maven plugin's
        // CSS compiler scans for properties files to bake into theme.res. Placing them under
        // src/main/resources causes Resources.getGlobalResources().getL10N("messages", lang)
        // to return null at runtime (see CompileCSSMojo.findLocalizationDirectory).
        if (template == Template.BAREBONES || template == Template.KOTLIN) {
            if (expectLocalizationBundles) {
                assertNotNull(entries.get("common/src/main/l10n/messages.properties"), "Barebones templates should include default localization bundle under l10n");
                assertNotNull(entries.get("common/src/main/l10n/messages_ar.properties"), "Barebones templates should include Arabic localization bundle under l10n");
                assertNotNull(entries.get("common/src/main/l10n/messages_he.properties"), "Barebones templates should include Hebrew localization bundle under l10n");
                assertNull(entries.get("common/src/main/resources/messages.properties"), "Bundles must not be written to src/main/resources -- the CN1 plugin will not bake them into theme.res");
                assertNull(entries.get("common/src/main/resources/messages_ar.properties"), "Bundles must not be written to src/main/resources -- the CN1 plugin will not bake them into theme.res");
                assertNull(entries.get("common/src/main/resources/messages_he.properties"), "Bundles must not be written to src/main/resources -- the CN1 plugin will not bake them into theme.res");
            } else {
                assertNull(entries.get("common/src/main/l10n/messages.properties"), "Barebones templates should not include localization bundles by default");
                assertNull(entries.get("common/src/main/l10n/messages_ar.properties"), "Barebones templates should not include Arabic localization bundle by default");
                assertNull(entries.get("common/src/main/l10n/messages_he.properties"), "Barebones templates should not include Hebrew localization bundle by default");
                assertNull(entries.get("common/src/main/resources/messages.properties"), "Barebones templates should not include localization bundles by default");
            }
            return;
        }
        assertNull(entries.get("common/src/main/l10n/messages.properties"), "Non-bare templates should not receive default localization bundle");
        assertNull(entries.get("common/src/main/resources/messages.properties"), "Non-bare templates should not receive default localization bundle");
    }

    private void assertNoTemplatePlaceholders(Map<String, byte[]> entries, Template template) {
        for (String path : entries.keySet()) {
            assertFalse(path.indexOf("com/example/myapp") >= 0, "Unrefactored placeholder path found: " + path);
        }
        String javasePom = getText(entries, "javase/pom.xml");
        // The top-level provided codenameone-core/codenameone-javase blocks are stripped by
        // GeneratorModel.normalizeJavasePom. Match the exact removed shape so we don't get
        // false positives from the legitimate nested <scope>provided</scope> blocks in the
        // build server activation profile further down the same pom.
        String topLevelProvidedCore =
                "<dependency>\n" +
                "          <groupId>com.codenameone</groupId>\n" +
                "          <artifactId>codenameone-core</artifactId>\n" +
                "          <scope>provided</scope>\n" +
                "      </dependency>";
        String topLevelProvidedJavase =
                "<dependency>\n" +
                "          <groupId>com.codenameone</groupId>\n" +
                "          <artifactId>codenameone-javase</artifactId>\n" +
                "          <scope>provided</scope>\n" +
                "      </dependency>";
        assertFalse(javasePom.indexOf(topLevelProvidedCore) >= 0,
                "javase/pom.xml should not contain duplicate provided codenameone-core dependency");
        assertFalse(javasePom.indexOf(topLevelProvidedJavase) >= 0,
                "javase/pom.xml should not contain duplicate provided codenameone-javase dependency");
    }

    private String getText(Map<String, byte[]> entries, String path) {
        byte[] data = entries.get(path);
        assertNotNull(data, "Missing expected entry: " + path);
        return StringUtil.newString(data);
    }

    private void assertContains(String content, String expected, String message) {
        assertTrue(content.indexOf(expected) >= 0, message + " | expected: " + expected);
    }

    private void assertGitIgnore(Map<String, byte[]> entries) {
        String gitIgnore = getText(entries, ".gitignore");
        assertContains(gitIgnore, "**/target/", "Generated project should ignore Maven targets");
        assertContains(gitIgnore, ".idea/", "Generated project should ignore IntelliJ metadata");
        assertContains(gitIgnore, "*.iml", "Generated project should ignore IntelliJ module files");
    }
}
