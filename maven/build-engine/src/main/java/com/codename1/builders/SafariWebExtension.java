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
 * You should have received a copy of the GNU General Public License
 * version 2 along with this work; if not, write to the Free Software Foundation,
 * Inc., 51 Franklin St, Fifth Floor, Boston, MA 02110-1301 USA.
 *
 * Please contact Codename One through http://www.codenameone.com/ if you
 * need additional information or have any questions.
 */
package com.codename1.builders;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The application's browser extension as a Safari web extension: an app-extension target
 * ({@code com.apple.Safari.web-extension}) embedded in the macOS application, carrying the same
 * manifest and scripts the JavaScript build ships for Chromium browsers and Firefox.
 *
 * <p>The target's shape is copied from what Xcode's own {@code safari-web-extension-converter}
 * writes, not remembered: the {@code NSExtension} keys, a principal class adopting
 * {@code NSExtensionRequestHandling}, {@code -framework SafariServices}, {@code SKIP_INSTALL},
 * a sandbox entitlement of its own (an app extension is sandboxed even when its host is not),
 * the extension's files at the root of its {@code Resources}, and the host's "Embed Foundation
 * Extensions" copy phase into {@code PlugIns} with a target dependency so that building the
 * application builds the extension. Two choices differ from the converter's: the handler is
 * Objective-C, as the rest of the generated project is (the converter's principal class is
 * module-qualified Swift), and the extension's bundle identifier is always the host's plus a
 * suffix, because Xcode refuses an embedded binary whose identifier is not prefixed by its
 * host's -- the converter itself got that wrong on a mixed-case application name.</p>
 *
 * <p>The edits are text over the generated {@code project.pbxproj}, like every other change the
 * macOS builder makes to it, and pure, so a test can read the result.</p>
 */
final class SafariWebExtension {

    /** Build hint: the provisioning profile the extension is signed with under manual signing. */
    /// Per channel (`appStore`, `developerID`): the profile that signs the extension, by name or UUID.
    static String profileHint(String channel) {
        return "macos.safariExtensionProvisioningProfile." + channel;
    }

    /// Per channel: the profile itself, base64, as the build client sends what the certificate
    /// wizard installed.
    static String profileDataHint(String channel) {
        return "macos.safariExtensionProvisioningData." + channel;
    }

    /// The profile that signs the extension for one channel: the named one, else the uploaded one,
    /// installed into `profilesDir` (where Xcode looks) and answered by UUID, else "".
    static String profileFor(BuildRequest request, String channel, File profilesDir) throws BuildException {
        String named = request.getArg(profileHint(channel), "").trim();
        if (named.length() > 0) {
            return named;
        }
        String data = request.getArg(profileDataHint(channel), "").trim();
        if (data.length() == 0) {
            return "";
        }
        byte[] bytes;
        try {
            bytes = java.util.Base64.getMimeDecoder().decode(data);
        } catch (IllegalArgumentException ex) {
            throw new BuildException("Safari extension: " + profileDataHint(channel) + " is not base64", ex);
        }
        String uuid = profileUuid(bytes);
        if (uuid == null) {
            throw new BuildException("Safari extension: the " + channel + " provisioning profile has no UUID; "
                    + "it is not a provisioning profile");
        }
        try {
            Files.createDirectories(profilesDir.toPath());
            File dest = new File(profilesDir, uuid + ".provisionprofile");
            // Same UUID, same profile: one already installed is left as it is.
            if (!dest.exists()) {
                Files.write(dest.toPath(), bytes);
            }
        } catch (IOException ex) {
            throw new BuildException("Safari extension: could not install its provisioning profile", ex);
        }
        return uuid;
    }

    /// The UUID in a provisioning profile, scanned from the plist inside the signed wrapper, or
    /// null. Checked as a UUID: it becomes a file name, and the profile is the customer's.
    static String profileUuid(byte[] profile) {
        String text = new String(profile, StandardCharsets.ISO_8859_1);
        int start = text.indexOf("<key>UUID</key>");
        if (start < 0) {
            return null;
        }
        start = text.indexOf("<string>", start);
        int end = start < 0 ? -1 : text.indexOf("</string>", start);
        if (end < 0) {
            return null;
        }
        String uuid = text.substring(start + 8, end).trim();
        return uuid.matches("[0-9A-Fa-f]{8}-[0-9A-Fa-f]{4}-[0-9A-Fa-f]{4}-[0-9A-Fa-f]{4}-[0-9A-Fa-f]{12}")
                ? uuid : null;
    }

    /** Appended to the application's bundle identifier for the extension's. */
    static final String BUNDLE_SUFFIX = ".SafariExtension";

    /// The first iOS with Safari web extensions.
    static final String IOS_DEPLOYMENT_TARGET = "15.0";

    private static final String HANDLER = "SafariWebExtensionHandler";

    private SafariWebExtension() {
    }

    static String targetName(String appName) {
        return appName + "SafariExtension";
    }

    static String sourceDirName(String appName) {
        return appName + "-safari";
    }

    /**
     * Writes the extension target's files beside the project: its Info.plist, entitlements,
     * the principal class and, under {@code Resources}, a copy of {@code extensionDir}. Answers
     * the names at the top of {@code Resources}, which the target lists one by one: Safari reads
     * {@code manifest.json} from the root of the extension's resources, so the directory itself
     * cannot be a single folder reference.
     */
    static List<String> writeSources(Executor host, File distDir, String appName, File extensionDir)
            throws IOException {
        return writeSources(host, distDir, appName, extensionDir, false);
    }

    /// As above, for iOS when `ios` is set: an iOS extension is not sandboxed by entitlement, so
    /// its entitlements file is empty.
    static List<String> writeSources(Executor host, File distDir, String appName, File extensionDir,
                                     boolean ios) throws IOException {
        File dir = new File(distDir, sourceDirName(appName));
        MacOSNativeBuilder.deleteRecursively(dir);
        File resources = new File(dir, "Resources");
        Files.createDirectories(resources.toPath());
        write(host, new File(dir, "Info.plist"), infoPlist());
        write(host, new File(dir, "SafariExtension.entitlements"), ios ? emptyEntitlements() : entitlements());
        write(host, new File(dir, HANDLER + ".h"), handlerHeader());
        write(host, new File(dir, HANDLER + ".m"), handlerSource());
        Executor.copyDirectory(extensionDir, resources);
        String[] names = resources.list();
        List<String> out = new ArrayList<String>(names == null ? Collections.<String>emptyList() : Arrays.asList(names));
        Collections.sort(out);
        List<String> dirs = new ArrayList<String>();
        for (String n : out) {
            if (new File(resources, n).isDirectory()) {
                dirs.add(n);
            }
        }
        // Folders are marked with a trailing slash for addTarget.
        List<String> marked = new ArrayList<String>();
        for (String n : out) {
            marked.add(dirs.contains(n) ? n + "/" : n);
        }
        return marked;
    }

    static String infoPlist() {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
                + "<!DOCTYPE plist PUBLIC \"-//Apple//DTD PLIST 1.0//EN\" \"http://www.apple.com/DTDs/PropertyList-1.0.dtd\">\n"
                + "<plist version=\"1.0\">\n<dict>\n"
                + "\t<key>CFBundleDevelopmentRegion</key>\n\t<string>en</string>\n"
                + "\t<key>CFBundleDisplayName</key>\n\t<string>$(PRODUCT_NAME)</string>\n"
                + "\t<key>CFBundleExecutable</key>\n\t<string>$(EXECUTABLE_NAME)</string>\n"
                + "\t<key>CFBundleIdentifier</key>\n\t<string>$(PRODUCT_BUNDLE_IDENTIFIER)</string>\n"
                + "\t<key>CFBundleInfoDictionaryVersion</key>\n\t<string>6.0</string>\n"
                + "\t<key>CFBundleName</key>\n\t<string>$(PRODUCT_NAME)</string>\n"
                + "\t<key>CFBundlePackageType</key>\n\t<string>XPC!</string>\n"
                + "\t<key>CFBundleShortVersionString</key>\n\t<string>$(MARKETING_VERSION)</string>\n"
                + "\t<key>CFBundleVersion</key>\n\t<string>$(CURRENT_PROJECT_VERSION)</string>\n"
                + "\t<key>LSMinimumSystemVersion</key>\n\t<string>$(MACOSX_DEPLOYMENT_TARGET)</string>\n"
                + "\t<key>NSExtension</key>\n\t<dict>\n"
                + "\t\t<key>NSExtensionPointIdentifier</key>\n\t\t<string>com.apple.Safari.web-extension</string>\n"
                + "\t\t<key>NSExtensionPrincipalClass</key>\n\t\t<string>" + HANDLER + "</string>\n"
                + "\t</dict>\n</dict>\n</plist>\n";
    }

    static String emptyEntitlements() {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
                + "<!DOCTYPE plist PUBLIC \"-//Apple//DTD PLIST 1.0//EN\" \"http://www.apple.com/DTDs/PropertyList-1.0.dtd\">\n"
                + "<plist version=\"1.0\">\n<dict/>\n</plist>\n";
    }

    /// Builds the project's browser extension for a native Apple target, through the JavaScript
    /// builder and the host's own ports. Answers null when the project has no extension.
    ///
    /// @param host      the native builder, whose log, core jar and port jars the nested build uses
    /// @param platform  "macOS" or "iOS", for the error
    static File buildExtension(Executor host, File sourceZip, BuildRequest request, File buildDir,
                               String platform) throws BuildException {
        JavaScriptBuilder js = new JavaScriptBuilder();
        js.setLogger(host.getLogger());
        js.setCodenameOneJar(host.getCodenameOneJar());
        // A customer build attaches the ports instead of putting them on the class path; the
        // JavaScript builder reads its port and translator through them.
        for (File jar : host.getPortJars()) {
            js.addPortJar(jar);
        }
        File extensionDir = js.buildBrowserExtension(sourceZip, request, buildDir);
        if (extensionDir != null && js.isExtensionOnlyProject()) {
            throw new BuildException("Safari extension: the main class extends ExtensionApplication, so the "
                    + "project is an extension with no " + platform + " application to carry it. Build it for "
                    + platform + " from an application whose main class is the app, or set "
                    + "javascript.extension=false for this build.");
        }
        return extensionDir;
    }

    /// The xcodeproj ruby that adds the extension target to an iOS project and embeds it in the
    /// app (IPhoneBuilder's `xcproj` and `main_class_name` are in scope). Folders are added as
    /// folder references so the extension's paths survive: Safari resolves `app/popup.html`
    /// against the extension's root, and a group would flatten it.
    ///
    /// @param catalyst true when the build also has a Mac Catalyst slice, which this target
    ///                 must stay out of: a Mac app carries the macOS build's extension instead
    static String iosRuby(String appName, List<String> resources, String bundleId, String deploymentTarget,
                          String shortVersion, String bundleVersion, String deviceFamily, boolean catalyst) {
        // Single-quoted Ruby, escaped the way IPhoneBuilder escapes its own generated targets:
        // the names come from the project, the resources from the extension's files.
        String name = IPhoneBuilder.escapeRubyStr(targetName(appName));
        String src = IPhoneBuilder.escapeRubyStr(sourceDirName(appName));
        deploymentTarget = IPhoneBuilder.escapeRubyStr(deploymentTarget);
        StringBuilder sb = new StringBuilder();
        sb.append("\nif xcproj.targets.find{|e| e.name=='").append(name).append("'}.nil?\n")
                .append("safari_target = xcproj.new_target(:app_extension, '").append(name)
                .append("', :ios, '").append(deploymentTarget).append("')\n")
                .append("safari_target.add_system_framework('SafariServices')\n")
                .append("safari_group = xcproj.new_group('").append(src).append("', '").append(src).append("')\n")
                .append("safari_group.new_file('Info.plist')\n")
                .append("safari_group.new_file('SafariExtension.entitlements')\n")
                .append("safari_group.new_file('").append(HANDLER).append(".h')\n")
                .append("safari_target.add_file_references([safari_group.new_file('").append(HANDLER)
                .append(".m')])\n")
                .append("safari_res = safari_group.new_group('Resources', 'Resources')\n");
        for (String r : resources) {
            boolean dir = r.endsWith("/");
            String n = IPhoneBuilder.escapeRubyStr(dir ? r.substring(0, r.length() - 1) : r);
            sb.append("ref = safari_res.new_reference('").append(n).append("')\n");
            if (dir) {
                sb.append("ref.last_known_file_type = 'folder'\n");
            }
            sb.append("safari_target.add_resources([ref])\n");
        }
        sb.append("main_app_target = xcproj.targets.find{|e| e.name==main_class_name}\n")
                .append("main_app_target.add_dependency(safari_target)\n")
                .append("safari_product = xcproj.groups.find{|e| e.display_name=='Products'}.new_file('")
                .append(name).append(".appex', \"BUILT_PRODUCTS_DIR\")\n")
                .append("embed_phase = main_app_target.copy_files_build_phases.find{|p| ")
                .append("p.name=='Embed App Extensions'} || ")
                .append("main_app_target.new_copy_files_build_phase('Embed App Extensions')\n")
                .append("embed_phase.build_action_mask = \"2147483647\"\n")
                .append("embed_phase.dst_subfolder_spec = \"13\"\n")
                .append("embed_phase.run_only_for_deployment_postprocessing=\"0\"\n")
                .append("safari_embed = embed_phase.add_file_reference(safari_product)\n")
                .append("safari_embed.settings = { 'ATTRIBUTES' => ['RemoveHeadersOnCopy'] }\n");
        if (catalyst) {
            sb.append("dep = main_app_target.dependencies.find{|d| d.target && d.target.uuid == safari_target.uuid}\n")
                    .append("dep.platform_filter = 'ios' if dep\n")
                    .append("safari_embed.platform_filter = 'ios'\n");
        }
        String[][] settings = {
            {"PRODUCT_BUNDLE_IDENTIFIER", bundleId},
            {"PRODUCT_NAME", "$(TARGET_NAME)"},
            {"INFOPLIST_FILE", src + "/Info.plist"},
            {"CODE_SIGN_ENTITLEMENTS", src + "/SafariExtension.entitlements"},
            {"IPHONEOS_DEPLOYMENT_TARGET", deploymentTarget},
            {"TARGETED_DEVICE_FAMILY", deviceFamily},
            {"MARKETING_VERSION", shortVersion},
            {"CURRENT_PROJECT_VERSION", bundleVersion},
            {"LD_RUNPATH_SEARCH_PATHS", "$(inherited) @executable_path/Frameworks @executable_path/../../Frameworks"},
            {"GCC_PREFIX_HEADER", ""},
            {"SKIP_INSTALL", "YES"},
            {"CLANG_ENABLE_OBJC_ARC", "YES"},
            {"CLANG_ENABLE_MODULES", "YES"},
            {"SUPPORTS_MACCATALYST", "NO"},
        };
        sb.append("safari_target.build_configurations.each{|e|\n");
        for (String[] kv : settings) {
            sb.append("  e.build_settings['").append(IPhoneBuilder.escapeRubyStr(kv[0])).append("'] = \"")
                    .append(IPhoneBuilder.escapeRubyDoubleQuotedStr(kv[1])).append("\"\n");
        }
        sb.append("}\nend\n");
        return sb.toString();
    }

    static String entitlements() {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
                + "<!DOCTYPE plist PUBLIC \"-//Apple//DTD PLIST 1.0//EN\" \"http://www.apple.com/DTDs/PropertyList-1.0.dtd\">\n"
                + "<plist version=\"1.0\">\n<dict>\n"
                + "\t<key>com.apple.security.app-sandbox</key>\n\t<true/>\n"
                + "</dict>\n</plist>\n";
    }

    static String handlerHeader() {
        return "#import <Foundation/Foundation.h>\n\n"
                + "@interface " + HANDLER + " : NSObject <NSExtensionRequestHandling>\n@end\n";
    }

    /**
     * The principal class. The extension's scripts do all the work; this answers
     * {@code browser.runtime.sendNativeMessage}, which the runtime never sends, with an empty
     * reply rather than leaving the request open.
     */
    static String handlerSource() {
        return "#import \"" + HANDLER + ".h\"\n\n"
                + "@implementation " + HANDLER + "\n\n"
                + "- (void)beginRequestWithExtensionContext:(NSExtensionContext *)context {\n"
                + "    NSExtensionItem *response = [[NSExtensionItem alloc] init];\n"
                + "    [context completeRequestReturningItems:@[ response ] completionHandler:nil];\n"
                + "}\n\n@end\n";
    }

    /**
     * Adds the extension target to {@code pbx} and embeds it in the application target
     * {@code appName}. {@code resources} are the names {@link #writeSources} answered.
     * {@code profile} is the extension's provisioning profile under manual signing, or empty.
     */
    static String addTarget(String pbx, String appName, List<String> resources, String bundleId,
                            String deploymentTarget, String profile) {
        String host = nativeTargetId(pbx, appName);
        if (host == null) {
            throw new IllegalArgumentException("The project has no target named " + appName);
        }
        String project = single(pbx, "([0-9A-F]{24}) /\\* Project object \\*/ = \\{");
        String mainGroup = single(pbx, "mainGroup = ([0-9A-F]{24})");
        String products = single(pbx, "productRefGroup = ([0-9A-F]{24})");
        Ids ids = new Ids(pbx);
        String target = targetName(appName);
        String src = sourceDirName(appName);

        String productRef = ids.next();
        String handlerRef = ids.next();
        String headerRef = ids.next();
        String plistRef = ids.next();
        String entRef = ids.next();
        String group = ids.next();
        String resGroup = ids.next();
        String handlerBuild = ids.next();
        String embedBuild = ids.next();
        String sources = ids.next();
        String frameworks = ids.next();
        String resPhase = ids.next();
        String embedPhase = ids.next();
        String nativeTarget = ids.next();
        String proxy = ids.next();
        String dependency = ids.next();
        String debug = ids.next();
        String release = ids.next();
        String configList = ids.next();

        StringBuilder fileRefs = new StringBuilder();
        StringBuilder buildFiles = new StringBuilder();
        StringBuilder resChildren = new StringBuilder();
        StringBuilder resFiles = new StringBuilder();
        fileRefs.append("\t\t").append(productRef).append(" /* ").append(target).append(".appex */ = {isa = PBXFileReference; ")
                .append("explicitFileType = \"wrapper.app-extension\"; includeInIndex = 0; path = ").append(target)
                .append(".appex; sourceTree = BUILT_PRODUCTS_DIR; };\n");
        fileRefs.append(fileRef(handlerRef, HANDLER + ".m", "sourcecode.c.objc"));
        fileRefs.append(fileRef(headerRef, HANDLER + ".h", "sourcecode.c.h"));
        fileRefs.append(fileRef(plistRef, "Info.plist", "text.plist.xml"));
        fileRefs.append(fileRef(entRef, "SafariExtension.entitlements", "text.plist.entitlements"));
        buildFiles.append("\t\t").append(handlerBuild).append(" /* ").append(HANDLER).append(".m in Sources */ = {isa = PBXBuildFile; fileRef = ")
                .append(handlerRef).append("; };\n");
        buildFiles.append("\t\t").append(embedBuild).append(" /* ").append(target).append(".appex in Embed Foundation Extensions */ = ")
                .append("{isa = PBXBuildFile; fileRef = ").append(productRef)
                .append("; settings = {ATTRIBUTES = (RemoveHeadersOnCopy, ); }; };\n");
        for (String r : resources) {
            boolean folder = r.endsWith("/");
            String name = folder ? r.substring(0, r.length() - 1) : r;
            String ref = ids.next();
            String bf = ids.next();
            fileRefs.append(fileRef(ref, name, folder ? "folder" : "file"));
            buildFiles.append("\t\t").append(bf).append(" /* ").append(name).append(" in Resources */ = {isa = PBXBuildFile; fileRef = ")
                    .append(ref).append("; };\n");
            resChildren.append("\t\t\t\t").append(ref).append(" /* ").append(name).append(" */,\n");
            resFiles.append("\t\t\t\t").append(bf).append(" /* ").append(name).append(" in Resources */,\n");
        }

        String out = pbx;
        out = insertSection(out, "PBXBuildFile", buildFiles.toString());
        out = insertSection(out, "PBXFileReference", fileRefs.toString());
        out = insertSection(out, "PBXGroup",
                "\t\t" + group + " /* " + src + " */ = {\n\t\t\tisa = PBXGroup;\n\t\t\tchildren = (\n"
                + "\t\t\t\t" + handlerRef + " /* " + HANDLER + ".m */,\n"
                + "\t\t\t\t" + headerRef + " /* " + HANDLER + ".h */,\n"
                + "\t\t\t\t" + plistRef + " /* Info.plist */,\n"
                + "\t\t\t\t" + entRef + " /* SafariExtension.entitlements */,\n"
                + "\t\t\t\t" + resGroup + " /* Resources */,\n"
                + "\t\t\t);\n\t\t\tpath = \"" + src + "\";\n\t\t\tsourceTree = \"<group>\";\n\t\t};\n"
                + "\t\t" + resGroup + " /* Resources */ = {\n\t\t\tisa = PBXGroup;\n\t\t\tchildren = (\n"
                + resChildren + "\t\t\t);\n\t\t\tpath = Resources;\n\t\t\tsourceTree = \"<group>\";\n\t\t};\n");
        out = insertSection(out, "PBXSourcesBuildPhase", phase(sources, "PBXSourcesBuildPhase", "Sources",
                "\t\t\t\t" + handlerBuild + " /* " + HANDLER + ".m in Sources */,\n"));
        out = insertSection(out, "PBXFrameworksBuildPhase", phase(frameworks, "PBXFrameworksBuildPhase", "Frameworks", ""));
        out = insertSection(out, "PBXResourcesBuildPhase", phase(resPhase, "PBXResourcesBuildPhase", "Resources",
                resFiles.toString()));
        out = insertSection(out, "PBXCopyFilesBuildPhase",
                "\t\t" + embedPhase + " /* Embed Foundation Extensions */ = {\n\t\t\tisa = PBXCopyFilesBuildPhase;\n"
                + "\t\t\tbuildActionMask = 2147483647;\n\t\t\tdstPath = \"\";\n\t\t\tdstSubfolderSpec = 13;\n"
                + "\t\t\tfiles = (\n\t\t\t\t" + embedBuild + " /* " + target + ".appex in Embed Foundation Extensions */,\n"
                + "\t\t\t);\n\t\t\tname = \"Embed Foundation Extensions\";\n"
                + "\t\t\trunOnlyForDeploymentPostprocessing = 0;\n\t\t};\n");
        out = insertSection(out, "PBXContainerItemProxy",
                "\t\t" + proxy + " /* PBXContainerItemProxy */ = {\n\t\t\tisa = PBXContainerItemProxy;\n"
                + "\t\t\tcontainerPortal = " + project + " /* Project object */;\n\t\t\tproxyType = 1;\n"
                + "\t\t\tremoteGlobalIDString = " + nativeTarget + ";\n\t\t\tremoteInfo = " + target + ";\n\t\t};\n");
        out = insertSection(out, "PBXTargetDependency",
                "\t\t" + dependency + " /* PBXTargetDependency */ = {\n\t\t\tisa = PBXTargetDependency;\n"
                + "\t\t\ttarget = " + nativeTarget + " /* " + target + " */;\n"
                + "\t\t\ttargetProxy = " + proxy + " /* PBXContainerItemProxy */;\n\t\t};\n");
        out = insertSection(out, "PBXNativeTarget",
                "\t\t" + nativeTarget + " /* " + target + " */ = {\n\t\t\tisa = PBXNativeTarget;\n"
                + "\t\t\tbuildConfigurationList = " + configList + " /* Build configuration list for PBXNativeTarget \""
                + target + "\" */;\n\t\t\tbuildPhases = (\n"
                + "\t\t\t\t" + sources + " /* Sources */,\n\t\t\t\t" + frameworks + " /* Frameworks */,\n"
                + "\t\t\t\t" + resPhase + " /* Resources */,\n\t\t\t);\n\t\t\tbuildRules = (\n\t\t\t);\n"
                + "\t\t\tdependencies = (\n\t\t\t);\n\t\t\tname = " + target + ";\n\t\t\tproductName = " + target + ";\n"
                + "\t\t\tproductReference = " + productRef + " /* " + target + ".appex */;\n"
                + "\t\t\tproductType = \"com.apple.product-type.app-extension\";\n\t\t};\n");
        out = insertSection(out, "XCBuildConfiguration",
                config(debug, "Debug", src, bundleId, deploymentTarget, profile)
                + config(release, "Release", src, bundleId, deploymentTarget, profile));
        out = insertSection(out, "XCConfigurationList",
                "\t\t" + configList + " /* Build configuration list for PBXNativeTarget \"" + target + "\" */ = {\n"
                + "\t\t\tisa = XCConfigurationList;\n\t\t\tbuildConfigurations = (\n"
                + "\t\t\t\t" + debug + " /* Debug */,\n\t\t\t\t" + release + " /* Release */,\n\t\t\t);\n"
                + "\t\t\tdefaultConfigurationIsVisible = 0;\n\t\t\tdefaultConfigurationName = Release;\n\t\t};\n");
        out = appendToList(out, objectStart(out, project), "targets",
                nativeTarget + " /* " + target + " */");
        out = appendToList(out, objectStart(out, mainGroup), "children", group + " /* " + src + " */");
        out = appendToList(out, objectStart(out, products), "children", productRef + " /* " + target + ".appex */");
        out = appendToList(out, objectStart(out, host), "buildPhases", embedPhase + " /* Embed Foundation Extensions */");
        out = appendToList(out, objectStart(out, host), "dependencies", dependency + " /* PBXTargetDependency */");
        return out;
    }

    /**
     * Sets {@code key} in every build configuration of the target named {@code targetName} and
     * nowhere else, adding it where a configuration lacks it. The macOS builder's own setting
     * rewrite reaches every configuration of the project, and once an extension is embedded
     * the application's bundle identifier, entitlements and provisioning profile must not reach
     * the extension's.
     */
    static String setTargetSetting(String pbx, String targetName, String key, String value) {
        String target = nativeTargetId(pbx, targetName);
        if (target == null) {
            throw new IllegalArgumentException("The project has no target named " + targetName);
        }
        String block = objectBody(pbx, objectStart(pbx, target));
        String list = single(block, "buildConfigurationList = ([0-9A-F]{24})");
        Matcher configs = Pattern.compile("([0-9A-F]{24}) /\\*").matcher(
                single(objectBody(pbx, objectStart(pbx, list)), "buildConfigurations = \\(([^)]*)\\)"));
        String out = pbx;
        String assignment = key + " = " + quote(value) + ";";
        Pattern existing = Pattern.compile("(?<![A-Za-z0-9_\"])" + Pattern.quote(key) + " = [^;\\n]*;");
        while (configs.find()) {
            int start = objectStart(out, configs.group(1));
            int settings = out.indexOf("buildSettings = {", start);
            int end = matchingBrace(out, out.indexOf('{', settings));
            String body = out.substring(settings, end);
            Matcher m = existing.matcher(body);
            String updated = m.find()
                    ? body.substring(0, m.start()) + assignment + body.substring(m.end())
                    : "buildSettings = {\n\t\t\t\t" + assignment + body.substring("buildSettings = {".length());
            out = out.substring(0, settings) + updated + out.substring(end);
        }
        return out;
    }

    private static String config(String id, String name, String src, String bundleId, String deploymentTarget,
                                 String profile) {
        return "\t\t" + id + " /* " + name + " */ = {\n\t\t\tisa = XCBuildConfiguration;\n\t\t\tbuildSettings = {\n"
                + "\t\t\t\tCLANG_ENABLE_OBJC_ARC = YES;\n"
                + "\t\t\t\tCODE_SIGN_ENTITLEMENTS = \"" + src + "/SafariExtension.entitlements\";\n"
                + "\t\t\t\tCURRENT_PROJECT_VERSION = 1;\n"
                + "\t\t\t\tGCC_PREFIX_HEADER = \"\";\n"
                + "\t\t\t\tINFOPLIST_FILE = \"" + src + "/Info.plist\";\n"
                + "\t\t\t\tLD_RUNPATH_SEARCH_PATHS = (\n\t\t\t\t\t\"$(inherited)\",\n"
                + "\t\t\t\t\t\"@executable_path/../Frameworks\",\n"
                + "\t\t\t\t\t\"@executable_path/../../../../Frameworks\",\n\t\t\t\t);\n"
                + "\t\t\t\tMACOSX_DEPLOYMENT_TARGET = " + quote(deploymentTarget) + ";\n"
                + "\t\t\t\tMARKETING_VERSION = 1.0;\n"
                + "\t\t\t\tOTHER_LDFLAGS = (\n\t\t\t\t\t\"-framework\",\n\t\t\t\t\tSafariServices,\n\t\t\t\t);\n"
                + "\t\t\t\tPRODUCT_BUNDLE_IDENTIFIER = " + quote(bundleId) + ";\n"
                + "\t\t\t\tPRODUCT_NAME = \"$(TARGET_NAME)\";\n"
                + "\t\t\t\tPROVISIONING_PROFILE_SPECIFIER = " + quote(profile == null ? "" : profile) + ";\n"
                + "\t\t\t\tSDKROOT = macosx;\n"
                + "\t\t\t\tSKIP_INSTALL = YES;\n"
                + "\t\t\t};\n\t\t\tname = " + name + ";\n\t\t};\n";
    }

    private static String phase(String id, String isa, String name, String files) {
        return "\t\t" + id + " /* " + name + " */ = {\n\t\t\tisa = " + isa + ";\n"
                + "\t\t\tbuildActionMask = 2147483647;\n\t\t\tfiles = (\n" + files + "\t\t\t);\n"
                + "\t\t\trunOnlyForDeploymentPostprocessing = 0;\n\t\t};\n";
    }

    private static String fileRef(String id, String path, String type) {
        return "\t\t" + id + " /* " + path + " */ = {isa = PBXFileReference; lastKnownFileType = " + type
                + "; path = " + quote(path) + "; sourceTree = \"<group>\"; };\n";
    }

    /// A pbxproj value, through the macOS builder's own hardened quoting: a newline or a `;` in a
    /// value is escaped there, so a hint cannot write project file syntax.
    static String quote(String v) {
        return MacOSNativeBuilder.quotePbxprojValue(v);
    }

    /** Inserts {@code entries} at the end of section {@code name}, creating the section if absent. */
    static String insertSection(String pbx, String name, String entries) {
        String end = "/* End " + name + " section */";
        int at = pbx.indexOf(end);
        if (at >= 0) {
            return pbx.substring(0, at) + entries + pbx.substring(at);
        }
        String anchor = "/* Begin PBXFileReference section */";
        int a = pbx.indexOf(anchor);
        if (a < 0) {
            throw new IllegalArgumentException("Unrecognized project: no PBXFileReference section");
        }
        return pbx.substring(0, a) + "/* Begin " + name + " section */\n" + entries + end + "\n\n" + pbx.substring(a);
    }

    static String nativeTargetId(String pbx, String name) {
        Matcher m = Pattern.compile("([0-9A-F]{24}) /\\* [^*]* \\*/ = \\{\\s*isa = PBXNativeTarget;").matcher(pbx);
        while (m.find()) {
            String body = objectBody(pbx, m.start());
            Matcher n = Pattern.compile("\\n\\s*name = \"?([^\";]*)\"?;").matcher(body);
            if (n.find() && n.group(1).equals(name)) {
                return m.group(1);
            }
        }
        return null;
    }

    private static String single(String text, String regex) {
        Matcher m = Pattern.compile(regex).matcher(text);
        if (!m.find()) {
            throw new IllegalArgumentException("Unrecognized project: no match for " + regex);
        }
        return m.group(1);
    }

    /** Where the object {@code id} is defined (not merely referenced). */
    private static int objectStart(String pbx, String id) {
        Matcher m = Pattern.compile("\\n\\t\\t" + id + " (/\\*[^*]*\\*/ )?= \\{").matcher(pbx);
        if (!m.find()) {
            throw new IllegalArgumentException("Unrecognized project: no object " + id);
        }
        return m.start() + 1;
    }

    private static String objectBody(String pbx, int start) {
        int open = pbx.indexOf('{', start);
        return pbx.substring(open, matchingBrace(pbx, open) + 1);
    }

    private static int matchingBrace(String s, int open) {
        int depth = 0;
        boolean quoted = false;
        for (int i = open; i < s.length(); i++) {
            char c = s.charAt(i);
            if (quoted) {
                if (c == '\\') {
                    i++;
                } else if (c == '"') {
                    quoted = false;
                }
            } else if (c == '"') {
                quoted = true;
            } else if (c == '{') {
                depth++;
            } else if (c == '}') {
                depth--;
                if (depth == 0) {
                    return i;
                }
            }
        }
        throw new IllegalArgumentException("Unrecognized project: unbalanced braces");
    }

    /** Appends {@code item} to the list {@code key = ( ... );} of the object starting at {@code start}. */
    private static String appendToList(String pbx, int start, String key, String item) {
        int end = matchingBrace(pbx, pbx.indexOf('{', start));
        int k = pbx.indexOf("\t" + key + " = (", start);
        if (k < 0 || k > end) {
            throw new IllegalArgumentException("Unrecognized project: no " + key + " list");
        }
        int close = pbx.indexOf(");", k);
        int lineStart = pbx.lastIndexOf('\n', close) + 1;
        String indent = pbx.substring(lineStart, close);
        return pbx.substring(0, lineStart) + indent + "\t" + item + ",\n" + pbx.substring(lineStart);
    }

    private static void write(Executor host, File f, String text) throws IOException {
        host.createFile(f, text.getBytes(StandardCharsets.UTF_8));
    }

    /** Object identifiers no other object in the project uses. */
    private static final class Ids {
        private final String pbx;
        private long counter;

        Ids(String pbx) {
            this.pbx = pbx;
        }

        String next() {
            while (true) {
                String id = String.format("5AFE%020X", ++counter);
                if (pbx.indexOf(id) < 0) {
                    return id;
                }
            }
        }
    }
}
