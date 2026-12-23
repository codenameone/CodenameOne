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

import com.codename1.build.BuildExecutionException;
import com.codename1.build.BuildFailureException;
import org.apache.maven.artifact.Artifact;
import org.apache.maven.artifact.repository.ArtifactRepository;
import org.apache.maven.artifact.resolver.ArtifactResolutionRequest;
import org.apache.maven.artifact.resolver.ArtifactResolutionResult;
import org.apache.maven.model.Plugin;
import org.apache.maven.plugin.AbstractMojo;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugin.MojoFailureException;
import org.apache.maven.plugins.annotations.Component;
import org.apache.maven.plugins.annotations.Execute;
import org.apache.maven.plugins.annotations.LifecyclePhase;
import org.apache.maven.plugins.annotations.Mojo;
import org.apache.maven.plugins.annotations.Parameter;
import org.apache.maven.plugins.annotations.ResolutionScope;
import org.apache.maven.project.MavenProject;
import org.apache.maven.repository.RepositorySystem;
import org.codehaus.plexus.util.xml.Xpp3Dom;

import java.io.File;
import java.util.List;

/**
 * Translates a backend module to C and compiles it to a native binary:
 * `mvn cn1:backend-package`.
 *
 * The counterpart to {@link BackendRunMojo}. That one runs the module on this JVM
 * in a couple of seconds and is what a developer uses; this one produces the
 * artifact that deploys -- a single executable with no runtime to install, which
 * is what makes a scratch container the size of the binary and a Lambda cold start
 * a process exec.
 *
 * What it does, in order:
 *
 * 1. Compiles the backend runtime at Java 8 and the module's sources at their
 *    configured Java level. Checks application bytecode against the ParparVM
 *    JavaAPI before translation so unsupported JDK API references fail early.
 * 2. Runs the translator over the result, with the runtime's C sources already in
 *    the source root -- they have to be there BEFORE it runs, because a native's
 *    Java method is kept alive by its C symbol being present.
 * 3. Compiles the generated C with the host compiler, for this machine.
 *
 * The compiler flags are not negotiable and are documented at the call site:
 * generated C relies on wrapping arithmetic, and clang -O3 miscompiles it without
 * them.
 */
//
// The packaging itself is BackendPackager, in the build engine, which the Gradle
// plugin's backendPackage task runs too. This mojo supplies the Maven answers: the
// compiler plugin's encoding, the repository to resolve the runtime from, and the
// artifact id the binary is named after.
// Forks the lifecycle up to process-classes first, so `mvn cn1:backend-package` on its
// own does the obvious thing on a clean checkout instead of failing on an empty
// target/classes.
// Not just up to compile: the fork's javac rewrites the entity classes, and the
// accessors the ORM weaves into them (process-annotations, in process-classes) are
// gone while the generated models that call them stay. The native binary is built
// from the sources and never noticed, but the same target/classes then run on the
// JVM died with NoSuchMethodError on __cn1OrmSet_<field> at the first entity read.
@Execute(phase = LifecyclePhase.PROCESS_CLASSES)
@Mojo(name = "backend-package", requiresDependencyResolution = ResolutionScope.COMPILE)
public class BackendPackageMojo extends AbstractMojo {

    @Parameter(defaultValue = "${project}", readonly = true, required = true)
    private MavenProject project;

    /// The project as the forked compile left it. A source root a goal in the
    /// fork adds -- the Python transpiler's generated sources -- is recorded on
    /// this copy only, so the packager reads it: from [#project] a Python
    /// command-line tool's program never reached the native build.
    @Parameter(defaultValue = "${executedProject}", readonly = true)
    private MavenProject executedProject;

    @Parameter(defaultValue = "${reactorProjects}", readonly = true)
    private java.util.List<MavenProject> reactorProjects;

    @Parameter(defaultValue = "${session}", readonly = true, required = true)
    private org.apache.maven.execution.MavenSession session;

    @Parameter(defaultValue = "${localRepository}", readonly = true, required = true)
    private ArtifactRepository localRepository;

    @Component
    private RepositorySystem repositorySystem;

    @Component
    private org.eclipse.aether.RepositorySystem processorRepositorySystem;

    /**
     * The class whose main() becomes the program's entry point.
     *
     * Optional. A module whose server is written as `@RestController` classes has no
     * main of its own -- one is generated from them -- and naming a class that does
     * not exist is worse than leaving this out.
     */
    @Parameter(property = "cn1.backend.mainClass")
    private String mainClass;

    /**
     * Where the binary goes. Defaults to target/&lt;artifactId&gt;.
     */
    @Parameter(property = "cn1.backend.output")
    private File output;

    /**
     * Where cn1:backend-webapp staged the application: that goal's own
     * parameter, read here so a non-default directory is the one served.
     */
    @Parameter(property = "cn1.backend.webapp.output", defaultValue = "${project.build.directory}/webapp")
    private File webApp;

    /**
     * A Linux deployment target, musl-x86_64 or musl-arm64: a static binary
     * cross-compiled on this machine with clang --target against a musl sysroot
     * (see sysroot), with nothing emulated. Omitted, it compiles for this machine.
     */
    @Parameter(property = "cn1.backend.target")
    private String target;

    /**
     * The musl sysroot a cross-compiled target links against. Defaults to
     * ~/.codenameone/sysroot/&lt;target&gt;; vm/backend/tools/musl-sysroot.sh builds one.
     */
    @Parameter(property = "cn1.backend.sysroot")
    private File sysroot;

    /**
     * The JDK whose javac compiles for translation and whose java runs the
     * translator. Defaults to the JDK running Maven.
     *
     * Any JDK 8 or newer works; see {@link #resolveJdk()} for why this is no
     * longer pinned to a JDK 8.
     */
    @Parameter(property = "cn1.backend.jdk")
    private String jdkHome;

    /**
     * The JDK 8 this goal used to require.
     *
     * Honoured for Java 8 applications and tests. Modern source levels use the
     * JDK running Maven unless cn1.backend.jdk explicitly selects another JDK.
     */
    @Parameter(property = "cn1.backend.jdk8", defaultValue = "${env.JDK_8_HOME}")
    private String jdk8Home;

    /** Extra flags for the C compiler. */
    @Parameter(property = "cn1.backend.cflags")
    private String cflags;

    /**
     * Whether to link the bundled SQLite engine. Off saves about 2MB in a service
     * that talks to PostgreSQL or MySQL instead, which speak their wire protocols
     * with no engine linked at all.
     */
    @Parameter(property = "cn1.backend.sqlite", defaultValue = "true")
    private boolean sqlite;

    /**
     * Whether a failed cast throws.
     *
     * On by default here and off for app targets, which is the one place the
     * server build departs from the mobile one deliberately: on a phone a bad cast
     * costs one user a crash, and on a server the object with the wrong type
     * arrived from the network, so reading its fields as another type kills every
     * connection the process was serving.
     */
    @Parameter(property = "cn1.backend.checkedCasts", defaultValue = "true")
    private boolean checkedCasts;

    /**
     * Whether the packaged server carries the development MCP tools. Off by
     * default: they read the database and call the server on an agent's behalf,
     * and a production binary should not contain them at all -- not merely have
     * them switched off. {@code cn1:backend} runs the JVM build, which has them.
     */
    @Parameter(property = "cn1.backend.devTools", defaultValue = "false")
    private boolean devTools;

    public void execute() throws MojoExecutionException, MojoFailureException {
        if (BackendModules.passOver(project, reactorProjects, getLog(), "backend-package")) {
            return;
        }
        try {
            packager().execute();
            webAppBesideTheBinary();
        } catch (BuildFailureException ex) {
            throw new MojoFailureException(ex.getMessage(), ex.getCause() == null ? ex : ex.getCause());
        } catch (BuildExecutionException ex) {
            throw new MojoExecutionException(ex.getMessage(), ex.getCause() == null ? ex : ex.getCause());
        }
    }

    /**
     * Puts the web app cn1:backend-webapp staged beside the binary.
     *
     * A packaged server looks for its application in `webapp` in its working
     * directory, the way it looks for application.properties, so a deployment is
     * the binary with that directory next to it. The default output is
     * target/&lt;artifactId&gt; and the app is staged in target/webapp, so they are
     * neighbours already; a binary written anywhere else, or an app staged
     * anywhere else, has the app copied to the binary's directory.
     * The files are not linked into the binary: it serves them straight from the
     * page cache, which needs them to be files.
     */
    private void webAppBesideTheBinary() throws BuildExecutionException {
        File staged = webApp;
        if (staged == null || !new File(staged, BackendWebApp.INDEX).isFile()) {
            return;
        }
        File binaryDir = output != null && output.getAbsoluteFile().getParentFile() != null
                ? output.getAbsoluteFile().getParentFile() : new File(project.getBuild().getDirectory());
        File beside = new File(binaryDir, "webapp");
        // A no-op when the app was staged there already, the default.
        new BackendWebApp(MavenLog.of(getLog())).copy(staged, beside);
        getLog().info("The web app is in " + beside + "; deploy that directory beside the binary");
    }

    /** The engine packager, answering from this mojo's project and parameters. */
    private BackendPackager packager() throws MojoExecutionException {
        BackendPackager p = new BackendPackager(new MavenModuleHost(
                executedProject != null ? executedProject : project, MavenLog.of(getLog()))) {
            @Override
            protected String binaryName() {
                return project.getArtifactId();
            }

            @Override
            protected File processedResourcesDirectory() {
                return new File(project.getBuild().getOutputDirectory());
            }

            @Override
            protected boolean declaresResources() {
                return !project.getBuild().getResources().isEmpty();
            }

            @Override
            protected String sourceEncoding() {
                return BackendPackageMojo.this.sourceEncoding();
            }

            @Override
            protected File resolve(String groupId, String artifactId, String version, String classifier)
                    throws BuildExecutionException {
                try {
                    return BackendPackageMojo.this.resolve(groupId, artifactId, version, classifier);
                } catch (MojoExecutionException ex) {
                    throw new BuildExecutionException(ex.getMessage(), ex);
                }
            }
        };
        configureJavaLevel(p, project,
                session == null ? new java.util.Properties() : session.getUserProperties());
        if (project != null) p.compilerOptions(resolvedCompilerOptions(project,
                session == null ? new java.util.Properties() : session.getUserProperties(), false,
                processorRepositorySystem, session == null ? null : session.getRepositorySession()));
        return p.mainClass(mainClass).output(output).target(target).sysroot(sysroot).jdk(jdkHome, jdk8Home).cflags(cflags)
                .sqlite(sqlite).checkedCasts(checkedCasts).devTools(devTools);
    }

    static void configureJavaLevel(BackendPackager packager, MavenProject project,
            java.util.Properties userProperties) {
        if (project == null) return;
        packager.javaLevel(compilerOption(project, userProperties, "source", false),
                compilerOption(project, userProperties, "target", false),
                compilerOption(project, userProperties, "release", false));
        packager.compilerOptions(compilerOptions(project, userProperties, false));
        packager.generatedSources(java.util.Collections.singletonList(
                generatedSourcesDirectory(project, userProperties, false)));
    }

    static void configureTestJavaLevel(BackendTestPackager packager, MavenProject project,
            java.util.Properties userProperties) {
        String source = compilerOption(project, userProperties, "testSource", true);
        String target = compilerOption(project, userProperties, "testTarget", true);
        String release = compilerOption(project, userProperties, "testRelease", true);
        if (source == null) source = compilerOption(project, userProperties, "source", true);
        if (target == null) target = compilerOption(project, userProperties, "target", true);
        if (release == null) release = compilerOption(project, userProperties, "release", true);
        packager.testJavaLevel(source, target, release);
        packager.testCompilerOptions(compilerOptions(project, userProperties, true));
        packager.testGeneratedSources(java.util.Collections.singletonList(
                generatedSourcesDirectory(project, userProperties, true)));
    }

    static File generatedSourcesDirectory(MavenProject project, java.util.Properties properties, boolean tests) {
        String configured = compilerOption(project, properties,
                tests ? "generatedTestSourcesDirectory" : "generatedSourcesDirectory", tests);
        String build = project.getBuild().getDirectory();
        File directory = configured == null
                ? new File(build == null ? "target" : build,
                        tests ? "generated-test-sources/test-annotations" : "generated-sources/annotations")
                : new File(configured);
        return directory.isAbsolute() ? directory : new File(project.getBasedir(), directory.getPath());
    }

    static List<String> compilerOptions(MavenProject project, java.util.Properties userProperties, boolean tests) {
        List<String> options = new java.util.ArrayList<String>();
        Xpp3Dom configuration = compilerConfiguration(project, tests);
        if (configuration != null && configuration.getChild("compilerArgs") != null) {
            for (Xpp3Dom arg : configuration.getChild("compilerArgs").getChildren()) {
                if (arg.getValue() != null) options.add(arg.getValue());
            }
        }
        if (Boolean.parseBoolean(compilerOption(project, userProperties, "enablePreview", tests))
                && !options.contains("--enable-preview")) options.add("--enable-preview");
        if (configuration != null && configuration.getChild("annotationProcessors") != null) {
            List<String> processors = new java.util.ArrayList<String>();
            for (Xpp3Dom processor : configuration.getChild("annotationProcessors").getChildren()) {
                if (processor.getValue() != null) processors.add(processor.getValue().trim());
            }
            if (!processors.isEmpty()) {
                options.add("-processor");
                options.add(String.join(",", processors));
            }
        }
        String proc = compilerOption(project, userProperties, "proc", tests);
        if (proc != null) options.add("-proc:" + proc);
        return options;
    }

    static List<String> resolvedCompilerOptions(MavenProject project, java.util.Properties properties,
            boolean tests, org.eclipse.aether.RepositorySystem resolver,
            org.eclipse.aether.RepositorySystemSession repositorySession) throws MojoExecutionException {
        List<String> options = compilerOptions(project, properties, tests);
        Xpp3Dom config = compilerConfiguration(project, tests);
        Xpp3Dom paths = config == null ? null : config.getChild("annotationProcessorPaths");
        if (paths == null || paths.getChildCount() == 0) return options;
        if (resolver == null || repositorySession == null) {
            throw new MojoExecutionException("Cannot resolve backend annotation processor paths without a Maven repository session");
        }
        org.eclipse.aether.collection.CollectRequest request = new org.eclipse.aether.collection.CollectRequest();
        request.setRepositories(project.getRemoteProjectRepositories());
        List<org.apache.maven.model.Dependency> managed = project.getDependencyManagement() == null
                ? java.util.Collections.<org.apache.maven.model.Dependency>emptyList()
                : project.getDependencyManagement().getDependencies();
        if (Boolean.parseBoolean(compilerOption(project, properties, "annotationProcessorPathsUseDepMgmt", tests))) {
            for (org.apache.maven.model.Dependency dependency : managed) {
                request.addManagedDependency(org.apache.maven.RepositoryUtils.toDependency(dependency,
                        repositorySession.getArtifactTypeRegistry()));
            }
        }
        for (Xpp3Dom path : paths.getChildren()) {
            org.apache.maven.model.Dependency dependency = new org.apache.maven.model.Dependency();
            dependency.setGroupId(pathValue(path, "groupId", project, properties));
            dependency.setArtifactId(pathValue(path, "artifactId", project, properties));
            dependency.setVersion(pathValue(path, "version", project, properties));
            String type = pathValue(path, "type", project, properties);
            if (type != null) dependency.setType(type);
            dependency.setClassifier(pathValue(path, "classifier", project, properties));
            dependency.setScope("runtime");
            if (dependency.getVersion() == null) {
                for (org.apache.maven.model.Dependency candidate : managed) {
                    if (candidate.getManagementKey().equals(dependency.getManagementKey())) {
                        dependency.setVersion(candidate.getVersion());
                        break;
                    }
                }
            }
            if (dependency.getVersion() == null) {
                throw new MojoExecutionException("Missing version for annotation processor " + dependency.getManagementKey());
            }
            Xpp3Dom exclusions = path.getChild("exclusions");
            if (exclusions != null) for (Xpp3Dom excluded : exclusions.getChildren()) {
                org.apache.maven.model.Exclusion exclusion = new org.apache.maven.model.Exclusion();
                exclusion.setGroupId(pathValue(excluded, "groupId", project, properties));
                exclusion.setArtifactId(pathValue(excluded, "artifactId", project, properties));
                dependency.addExclusion(exclusion);
            }
            request.addDependency(org.apache.maven.RepositoryUtils.toDependency(dependency,
                    repositorySession.getArtifactTypeRegistry()));
        }
        try {
            org.eclipse.aether.resolution.DependencyResult result = resolver.resolveDependencies(repositorySession,
                    new org.eclipse.aether.resolution.DependencyRequest(request,
                            org.eclipse.aether.util.filter.DependencyFilterUtils.classpathFilter("runtime")));
            java.util.Set<String> files = new java.util.LinkedHashSet<String>();
            for (org.eclipse.aether.resolution.ArtifactResult artifact : result.getArtifactResults()) {
                files.add(artifact.getArtifact().getFile().getAbsolutePath());
            }
            options.add("-processorpath");
            options.add(String.join(File.pathSeparator, files));
            return options;
        } catch (org.eclipse.aether.resolution.DependencyResolutionException ex) {
            throw new MojoExecutionException("Could not resolve backend annotation processor paths", ex);
        }
    }

    private static String pathValue(Xpp3Dom path, String name, MavenProject project,
            java.util.Properties properties) {
        Xpp3Dom node = path.getChild(name);
        String value = node == null || node.getValue() == null ? null : node.getValue().trim();
        if (value != null && value.startsWith("${") && value.endsWith("}")) {
            value = property(project, properties, value.substring(2, value.length() - 1));
        }
        return value;
    }

    private static Xpp3Dom compilerConfiguration(MavenProject project, boolean tests) {
        Plugin compiler = compilerPlugin(project);
        Xpp3Dom configuration = compilerExecutionConfiguration(compiler, tests ? "testCompile" : "compile");
        if (compiler != null && compiler.getConfiguration() instanceof Xpp3Dom) {
            Xpp3Dom defaults = new Xpp3Dom((Xpp3Dom) compiler.getConfiguration());
            configuration = configuration == null ? defaults
                    : Xpp3Dom.mergeXpp3Dom(new Xpp3Dom(configuration), defaults);
        }
        return configuration;
    }

    static String compilerOption(MavenProject project, java.util.Properties userProperties,
            String name, boolean tests) {
        Xpp3Dom configuration = compilerConfiguration(project, tests);
        if (configuration != null) {
            Xpp3Dom option = configuration.getChild(name);
            if (option != null && option.getValue() != null) {
                String value = option.getValue().trim();
                if (value.startsWith("${") && value.endsWith("}")) {
                    value = property(project, userProperties, value.substring(2, value.length() - 1));
                }
                if (value != null && !value.isEmpty()) return value;
            }
        }
        return property(project, userProperties, "maven.compiler." + name);
    }

    private static Plugin compilerPlugin(MavenProject project) {
        Plugin compiler = project.getPlugin("org.apache.maven.plugins:maven-compiler-plugin");
        if (compiler == null && project.getPluginManagement() != null) {
            // Lifecycle-bound plugins can be configured solely in pluginManagement.
            for (Plugin managed : project.getPluginManagement().getPlugins()) {
                if ("org.apache.maven.plugins:maven-compiler-plugin".equals(managed.getKey())) {
                    return managed;
                }
            }
        }
        return compiler;
    }

    private static Xpp3Dom compilerExecutionConfiguration(Plugin compiler, String goal) {
        if (compiler == null) return null;
        // Follow lifecycle order up to the phase whose sources we recompile.
        // A custom execution may replace a default execution bound to "none".
        List<String> phases = java.util.Arrays.asList("validate", "initialize", "generate-sources",
                "process-sources", "generate-resources", "process-resources", "compile", "process-classes",
                "generate-test-sources", "process-test-sources", "generate-test-resources",
                "process-test-resources", "test-compile");
        int lastPhase = phases.indexOf("testCompile".equals(goal) ? "test-compile" : "compile");
        org.apache.maven.model.PluginExecution selected = null;
        // Maven binds default-compile/default-testCompile even when no execution
        // with that ID appears in the POM. An explicit binding replaces it.
        int selectedPhase = lastPhase;
        for (org.apache.maven.model.PluginExecution execution : compiler.getExecutions()) {
            if (("default-" + goal).equals(execution.getId())) {
                selectedPhase = -1;
                break;
            }
        }
        for (org.apache.maven.model.PluginExecution execution : compiler.getExecutions()) {
            boolean isDefault = ("default-" + goal).equals(execution.getId());
            if (!isDefault && !execution.getGoals().contains(goal)) continue;
            int phase = execution.getPhase() == null ? lastPhase : phases.indexOf(execution.getPhase());
            if (phase < 0 || phase > lastPhase) continue;
            // Lifecycle defaults execute before custom goals in the same phase.
            if (phase > selectedPhase || (phase == selectedPhase && !isDefault)) {
                selected = execution;
                selectedPhase = phase;
            }
        }
        return selected != null && selected.getConfiguration() instanceof Xpp3Dom
                ? new Xpp3Dom((Xpp3Dom) selected.getConfiguration()) : null;
    }

    private static String property(MavenProject project, java.util.Properties userProperties, String name) {
        return userProperties.getProperty(name, project.getProperties().getProperty(name));
    }

    /**
     * The encoding this module's sources are actually written in.
     *
     * <p>These are the SAME sources the lifecycle has already compiled, so
     * reading them differently here is a second, disagreeing compilation of one
     * tree: a module that declares another encoding either fails packaging on
     * bytes javac accepted a phase earlier, or -- worse, because nothing says so
     * -- translates string literals and identifiers that are not the ones the JVM
     * build produced.
     *
     * <p>Resolved the way the compiler plugin resolves it, most specific first:
     * an explicit &lt;encoding&gt; on maven-compiler-plugin, then
     * project.build.sourceEncoding, and UTF-8 only when the module says nothing.
     * The platform default is deliberately not the last resort -- it makes the
     * build depend on the machine that runs it, which is the reason Maven warns
     * about it.
     */
    private String sourceEncoding() {
        return sourceEncodingOf(project);
    }

    /// [#sourceEncoding] for any module; the backend-test goal compiles the same
    /// sources and has to read them the same way.
    static String sourceEncodingOf(MavenProject project) {
        Plugin compiler = compilerPlugin(project);
        // The execution that compiles these sources first -- the one
        // compilerExecutionConfiguration picks for every other compiler option
        // -- and only then the plugin-level value. Read the other way, a module
        // that declares its encoding on the execution was recompiled here with
        // the plugin's, or with UTF-8.
        String declared = encodingIn(compilerExecutionConfiguration(compiler, "compile"));
        if (declared == null && compiler != null && compiler.getConfiguration() instanceof Xpp3Dom) {
            declared = encodingIn((Xpp3Dom) compiler.getConfiguration());
        }
        if (declared != null) {
            return declared;
        }
        String property = project.getProperties() == null ? null
                : project.getProperties().getProperty("project.build.sourceEncoding");
        if (property != null && property.trim().length() > 0) {
            return property.trim();
        }
        return "UTF-8";
    }

    private static String encodingIn(Xpp3Dom configuration) {
        Xpp3Dom encoding = configuration == null ? null : configuration.getChild("encoding");
        if (encoding == null || encoding.getValue() == null) {
            return null;
        }
        String declared = encoding.getValue().trim();
        // A configuration that is still a property reference is one Maven
        // would have interpolated; an uninterpolated ${...} names no
        // charset, so fall through rather than hand javac a literal.
        return declared.length() > 0 && declared.indexOf("${") < 0 ? declared : null;
    }

    private File resolve(String groupId, String artifactId, String version, String classifier)
            throws MojoExecutionException {
        return resolve(repositorySystem, localRepository, project, groupId, artifactId, version,
                classifier);
    }

    /// Resolves one artifact of the backend runtime for `project`.
    static File resolve(RepositorySystem repositorySystem, ArtifactRepository localRepository,
                        MavenProject project, String groupId, String artifactId, String version,
                        String classifier) throws MojoExecutionException {
        Artifact artifact = repositorySystem.createArtifactWithClassifier(
                groupId, artifactId, version, "jar", classifier);
        ArtifactResolutionRequest request = new ArtifactResolutionRequest();
        request.setArtifact(artifact);
        request.setLocalRepository(localRepository);
        request.setRemoteRepositories(project.getRemoteArtifactRepositories());
        ArtifactResolutionResult result = repositorySystem.resolve(request);
        if (!result.isSuccess() || artifact.getFile() == null) {
            throw new MojoExecutionException("Could not resolve " + groupId + ":"
                    + artifactId + ":" + version + ":" + classifier);
        }
        return artifact.getFile();
    }

    // ---- Kept under their old names for the tests; see BackendPackager. ----

    private File resolveJdk() throws MojoFailureException, MojoExecutionException {
        try {
            return packager().resolveJdk();
        } catch (BuildFailureException ex) {
            throw new MojoFailureException(ex.getMessage(), ex);
        }
    }

    private File requireEightOrNewer(File home) throws MojoFailureException, MojoExecutionException {
        try {
            return packager().requireEightOrNewer(home);
        } catch (BuildFailureException ex) {
            throw new MojoFailureException(ex.getMessage(), ex);
        }
    }

    private static boolean dropsSourceEight(MojoFailureException err) {
        return BackendPackager.dropsSourceEight(new BuildFailureException(err.getMessage()));
    }

    private List<String> stageDependencyClasses(List<String> classpath, File staged, File nativeSources)
            throws MojoExecutionException {
        try {
            return packager().stageDependencyClasses(classpath, staged, nativeSources);
        } catch (BuildExecutionException ex) {
            throw new MojoExecutionException(ex.getMessage(), ex);
        }
    }

    static final String SOURCE_EIGHT_REMOVED_HINT = BackendPackager.SOURCE_EIGHT_REMOVED_HINT;

    static int parseJavacVersion(String output) {
        return BackendPackager.parseJavacVersion(output);
    }

    static List<String> withoutRuntime(List<String> classpath, File runtime, String ownOutput) {
        return BackendPackager.withoutRuntime(classpath, runtime, ownOutput);
    }

    static List<String> hostLibraryFlags(List<String> openssl, List<String> nghttp2) {
        return BackendPackager.hostLibraryFlags(openssl, nghttp2);
    }
}
