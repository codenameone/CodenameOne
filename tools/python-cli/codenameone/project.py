# Copyright (c) 2026, Codename One and/or its affiliates. All rights reserved.
# DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
#
# This code is free software; you can redistribute it and/or modify it
# under the terms of the GNU General Public License version 2 only, as
# published by the Free Software Foundation.  Codename One designates this
# particular file as subject to the "Classpath" exception as provided
# by Oracle in the LICENSE file that accompanied this code.
#
# This code is distributed in the hope that it will be useful, but WITHOUT
# ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or
# FITNESS FOR A PARTICULAR PURPOSE.  See the GNU General Public License
# version 2 for more details (a copy is included in the LICENSE file that
# accompanied this code).
#
# Please contact Codename One through http://www.codenameone.com/ if you
# need additional information or have any questions.

"""A Python project, and the Gradle build ``cn1`` generates for it.

The developer's project is an ordinary Python one::

    pyproject.toml      [project] + [tool.codenameone]
    src/                the modules; main.py runs as __main__
    css/theme.css       the theme (optional); the simulator reloads it live
    l10n/               translation bundles (optional)
    java/               Java the Python imports, and C extension stubs (optional)
    shared/             more Java, named by [tool.codenameone] java (optional)
    assets/             images, fonts and data shipped with the app (optional)
    icon.png            the app icon (optional)

Codename One's Gradle plugin expects its own layout, so ``cn1`` writes one
into ``.cn1/``: settings and build scripts, ``codenameone_settings.properties``
and the Java entry point that starts the Python program. The plugin reads
everything else in place -- the Python from ``src/``, the theme from ``css/``
(and translations from ``l10n/`` beside it), Java the Python imports from
``java/``, resources from ``assets/`` -- so error messages and the debugger
name the developer's own files, and the simulator reloads ``css/theme.css``
as it is edited. ``.cn1/``
is regenerated from ``pyproject.toml`` on every command and never edited.

Two keys reach past the project's own files. ``java`` lists more Java source
directories, relative to ``pyproject.toml``, compiled with ``java/`` and
imported from Python the same way: an app and its server name one copy of the
contract they share (``java = ["shared"]``, and ``["../shared"]`` in
``server/``). ``libraries`` lists Java libraries by Maven coordinates,
``group:artifact`` or ``group:artifact:version``; the version defaults to the
project's Codename One version, and they resolve from the repositories the
generated build already searches. An app takes each as a cn1lib, which also
brings its per-platform jars; a server or command, as an ordinary library.
"""
import os
import re
import shutil

try:
    import tomllib
except ImportError:  # Python < 3.11
    import tomli as tomllib

from ._version import CODENAMEONE_VERSION

BUILD_DIR = ".cn1"
SOURCE_DIR = "src"
CSS_DIR = "css"
ASSETS_DIR = "assets"
JAVA_DIR = "java"

TEMPLATES = os.path.join(os.path.dirname(os.path.abspath(__file__)), "templates")


class ProjectError(Exception):
    pass


def find_root(start=None):
    """The nearest directory at or above ``start`` with a pyproject.toml that
    has a ``[tool.codenameone]`` table."""
    d = os.path.abspath(start or os.getcwd())
    while True:
        candidate = os.path.join(d, "pyproject.toml")
        if os.path.isfile(candidate):
            with open(candidate, "rb") as f:
                try:
                    data = tomllib.load(f)
                except tomllib.TOMLDecodeError as e:
                    raise ProjectError("%s: %s" % (candidate, e))
            if "codenameone" in data.get("tool", {}):
                return d
        parent = os.path.dirname(d)
        if parent == d:
            raise ProjectError("No Codename One project here: no pyproject.toml with a "
                               "[tool.codenameone] table in this directory or above it. "
                               "Run `cn1 new <name>` to create one.")
        d = parent


def identifier(text):
    """A Java identifier from a project name: lower case, letters and digits."""
    s = re.sub(r"[^A-Za-z0-9]", "", text).lower()
    if not s:
        s = "app"
    if s[0].isdigit():
        s = "app" + s
    return s


def class_name(text):
    """A Java class name from a project name: ``my-app`` -> ``MyApp``."""
    parts = [p for p in re.split(r"[^A-Za-z0-9]+", text) if p]
    s = "".join(p[:1].upper() + p[1:] for p in parts) or "App"
    if s[0].isdigit():
        s = "App" + s
    return s


JAVA_KEYWORDS = set("""abstract assert boolean break byte case catch char class const continue default do
double else enum extends final finally float for goto if implements import instanceof int interface long
native new package private protected public return short static strictfp super switch synchronized this
throw throws transient try void volatile while true false null var record yield""".split())


def valid_package(pkg):
    parts = pkg.split(".")
    return all(re.match(r"^[A-Za-z_][A-Za-z0-9_]*$", p) and p not in JAVA_KEYWORDS for p in parts)


# app: a mobile, desktop, web or embedded application with a user interface.
# server and cli both build on the Codename One backend: a native executable
# with no user interface, run as a server (Flask, FastAPI) or as a command.
KINDS = ("app", "server", "cli")


class Project(object):
    def __init__(self, root):
        self.root = os.path.abspath(root)
        path = os.path.join(self.root, "pyproject.toml")
        try:
            with open(path, "rb") as f:
                data = tomllib.load(f)
        except OSError as e:
            raise ProjectError("Cannot read %s: %s" % (path, e))
        except tomllib.TOMLDecodeError as e:
            raise ProjectError("%s: %s" % (path, e))
        project = data.get("project", {})
        tool = data.get("tool", {}).get("codenameone", {})
        if not isinstance(tool, dict):
            raise ProjectError("[tool.codenameone] must be a table")
        self.name = project.get("name")
        if not self.name:
            raise ProjectError("pyproject.toml has no [project] name")
        self.version = str(project.get("version") or "1.0")
        self.package = tool.get("package") or "com.example." + identifier(self.name)
        if not valid_package(self.package):
            raise ProjectError("[tool.codenameone] package = %r is not a valid Java package name"
                               % self.package)
        self.main_class = tool.get("main-class") or class_name(self.name)
        if not re.match(r"^[A-Za-z_][A-Za-z0-9_]*$", self.main_class) or self.main_class in JAVA_KEYWORDS:
            raise ProjectError("[tool.codenameone] main-class = %r is not a valid Java class name"
                               % self.main_class)
        kind = str(tool.get("kind") or "app")
        if kind not in KINDS:
            raise ProjectError("[tool.codenameone] kind = %r must be one of %s" % (kind, ", ".join(KINDS)))
        self.kind = kind
        self.display_name = tool.get("display-name") or self.name
        self.vendor = tool.get("vendor") or "CodenameOne"
        self.codenameone_version = str(tool.get("version") or CODENAMEONE_VERSION)
        self.main_module = tool.get("main") or self._main_from_scripts(project) or "main"
        self.java_dirs = self._java_dirs(tool)
        self.libraries = self._libraries(tool)
        self.hints = self._string_table(tool, "hints")
        self.settings = self._string_table(tool, "settings")
        for key in self.settings:
            if not key.startswith("codename1."):
                raise ProjectError("[tool.codenameone.settings] %s: keys are codenameone_settings.properties "
                                   "names and start with codename1." % key)

    def _java_dirs(self, tool):
        """The absolute paths of ``[tool.codenameone] java``, in order."""
        listed = tool.get("java", [])
        if not isinstance(listed, list) or not all(isinstance(d, str) and d for d in listed):
            raise ProjectError("[tool.codenameone] java must be a list of directories, such as [\"shared\"]")
        own = os.path.normcase(os.path.join(self.root, JAVA_DIR))
        out = []
        for d in listed:
            path = os.path.normpath(os.path.join(self.root, d))
            if os.path.normcase(path) == own or path in out:
                continue  # java/ is always a source directory, when it exists
            if not os.path.isdir(path):
                raise ProjectError("[tool.codenameone] java names %s, and %s is not a directory" % (d, path))
            out.append(path)
        return out

    def _libraries(self, tool):
        """``[tool.codenameone] libraries`` as ``group:artifact:version``."""
        listed = tool.get("libraries", [])
        if not isinstance(listed, list) or not all(isinstance(c, str) for c in listed):
            raise ProjectError("[tool.codenameone] libraries must be a list of Maven coordinates, "
                               "such as [\"com.codenameone:cn1-app-kit-lib\"]")
        out = []
        for coordinate in listed:
            parts = coordinate.split(":")
            if len(parts) not in (2, 3) or not all(re.match(r"^[A-Za-z0-9_.+-]+$", p) for p in parts):
                raise ProjectError("[tool.codenameone] libraries: %r is not group:artifact or "
                                   "group:artifact:version" % coordinate)
            if len(parts) == 2:
                parts.append(self.codenameone_version)
            out.append(":".join(parts))
        return out

    @staticmethod
    def _string_table(tool, name):
        table = tool.get(name, {})
        if not isinstance(table, dict):
            raise ProjectError("[tool.codenameone.%s] must be a table" % name)
        out = {}
        for key, value in table.items():
            if isinstance(value, bool):
                value = "true" if value else "false"
            elif isinstance(value, (dict, list)):
                raise ProjectError("[tool.codenameone.%s] %s must be a string, number or boolean" % (name, key))
            out[str(key)] = str(value)
        return out

    @staticmethod
    def _main_from_scripts(project):
        scripts = project.get("scripts") or project.get("gui-scripts") or {}
        for target in scripts.values():
            target = str(target).strip()
            # "module:function" names a function to call, and Codename One runs
            # a module, top to bottom; dropping the function would start an
            # app that does nothing.
            if ":" in target:
                raise ProjectError("[project.scripts] names %s; set [tool.codenameone] main to the module "
                                   "that runs at start-up, as `python -m` would run it" % target)
            return target
        return None

    @property
    def build_dir(self):
        return os.path.join(self.root, BUILD_DIR)

    @property
    def source_dir(self):
        return os.path.join(self.root, SOURCE_DIR)

    # -- generation ---------------------------------------------------------

    def settings_properties(self):
        css = os.path.isfile(os.path.join(self.root, CSS_DIR, "theme.css"))
        props = {
            "codename1.packageName": self.package,
            "codename1.mainName": self.main_class,
            "codename1.displayName": self.display_name,
            "codename1.vendor": self.vendor,
            "codename1.version": self.version,
            "codename1.icon": "icon.png",
            "codename1.languageLevel": "5",
            "codename1.kotlin": "false",
            "codename1.cssTheme": "true" if css else "false",
            "codename1.ios.appid": "Q5GHSKAL2F." + self.package,
            "codename1.python.mainModule": self.main_module,
            "codename1.arg.java.version": "17",
            "codename1.arg.ios.newStorageLocation": "true",
            "codename1.arg.nativeTheme": "modern",
            "codename1.arg.ios.themeMode": "modern",
            "codename1.arg.and.themeMode": "modern",
            "codename1.arg.desktop.titleBar": "native",
        }
        props.update(self.settings)
        for key, value in self.hints.items():
            props["codename1.arg." + key] = value
        return props

    @property
    def is_backend(self):
        return self.kind != "app"

    def generate(self, repository=None):
        """Writes ``.cn1/`` and returns its path. Files are rewritten only when
        their content changes, so Gradle's caches stay valid."""
        out = self.build_dir
        os.makedirs(out, exist_ok=True)
        _write(os.path.join(out, ".gitignore"), "*\n")
        _write(os.path.join(out, "settings.gradle"), self._settings_gradle(repository))
        _write(os.path.join(out, "build.gradle"), self._build_gradle())
        _write(os.path.join(out, "gradle.properties"), self._gradle_properties(repository))
        if self.is_backend:
            return self._generate_backend(out)
        for name in os.listdir(out):
            # The plugin tells a backend by its application.properties.
            if name.startswith("application") and name.endswith(".properties"):
                os.remove(os.path.join(out, name))
        _write(os.path.join(out, "codenameone_settings.properties"),
               "# Generated by cn1 from pyproject.toml; edit that instead.\n"
               + properties_text(self.settings_properties()))
        java = os.path.join(out, "src", "main", "java", *self.package.split("."))
        stale = os.path.join(out, "src", "main", "java")
        if os.path.isdir(stale):
            shutil.rmtree(stale)
        os.makedirs(java, exist_ok=True)
        _write(os.path.join(java, self.main_class + ".java"), self._entry_point())
        icon = os.path.join(self.root, "icon.png")
        if not os.path.isfile(icon):
            icon = os.path.join(TEMPLATES, "icon.png")
        _copy_if_changed(icon, os.path.join(out, "icon.png"))
        # An older cn1 copied css/ in; the plugin now reads it in place.
        stale_css = os.path.join(out, "src", "main", "css")
        if os.path.isdir(stale_css):
            shutil.rmtree(stale_css)
        return out

    def _generate_backend(self, out):
        # The plugin tells an application by codenameone_settings.properties,
        # which it checks first; a project that was an app is one no longer.
        for stale in ("codenameone_settings.properties", "icon.png"):
            if os.path.isfile(os.path.join(out, stale)):
                os.remove(os.path.join(out, stale))
        if os.path.isdir(os.path.join(out, "src")):
            shutil.rmtree(os.path.join(out, "src"))
        # The server reads application*.properties from its working directory,
        # .cn1, when it runs there, and from beside the binary once packaged.
        # The project's own files are the source; .cn1 gets them each command.
        own = {}
        for name in os.listdir(self.root):
            if name.startswith("application") and name.endswith(".properties"):
                with open(os.path.join(self.root, name), encoding="utf-8") as f:
                    own[name] = f.read()
        base = own.pop("application.properties", "")
        if base and not base.endswith("\n"):
            base += "\n"
        _write(os.path.join(out, "application.properties"),
               "# Generated by cn1 from pyproject.toml and application.properties; edit those instead.\n"
               + base + properties_text({"codename1.python.mainModule": self.main_module,
                                         "codename1.python.sourceDir": "../" + SOURCE_DIR}))
        for name in os.listdir(out):
            if name.startswith("application-") and name.endswith(".properties") and name not in own:
                os.remove(os.path.join(out, name))
        for name, text in own.items():
            _write(os.path.join(out, name), text)
        return out

    @property
    def built_binary(self):
        """Where the Gradle build wrote a server's or command's executable,
        or None. The packager names it after the project, with ``.exe`` on
        Windows only when the linker added one, so both are looked for."""
        base = os.path.join(self.build_dir, "build", identifier(self.name))
        for candidate in (base + ".exe", base) if os.name == "nt" else (base,):
            if os.path.isfile(candidate):
                return candidate
        return None

    @property
    def binary(self):
        """Where ``cn1 build`` leaves it for the developer: ``dist/``, as a
        Python build tool would."""
        return os.path.join(self.root, "dist", self.name + (".exe" if os.name == "nt" else ""))

    def _settings_gradle(self, repository):
        repos = []
        if repository:
            repos.append("        maven { url = uri(%s) }" % groovy_string(repository))
        repos.append("        maven { url = uri('https://repo.codenameone.com/maven2') }")
        repos.append("        gradlePluginPortal()")
        return ("// Generated by cn1 from pyproject.toml; edit that instead.\n"
                "pluginManagement {\n    repositories {\n%s\n    }\n}\n\n"
                "plugins {\n    id 'com.codenameone' version %s\n}\n\n"
                "rootProject.name = %s\n") % ("\n".join(repos), groovy_string(self.codenameone_version),
                                             groovy_string(identifier(self.name)))

    def _from_build(self, path):
        """``path`` as the generated build names it: relative to ``.cn1``."""
        try:
            path = os.path.relpath(path, self.build_dir)
        except ValueError:  # another drive
            pass
        return path.replace(os.sep, "/")

    def _build_gradle(self):
        lines = ["// Generated by cn1 from pyproject.toml; edit that instead.",
                 "sourceSets {",
                 "    main {"]
        if not self.is_backend:
            lines.append("        resources.srcDir(%s)" % groovy_string("../" + ASSETS_DIR))
        lines.append("        java.srcDir(%s)" % groovy_string("../" + JAVA_DIR))
        extra = [groovy_string(self._from_build(d)) for d in self.java_dirs]
        for d in extra:
            lines.append("        java.srcDir(%s)" % d)
        lines += ["    }",
                  "}"]
        if extra:
            # The transpiler compiles the classes Python imports from java/
            # (codename1.python.javaDir) itself, and finds every other class on
            # its class path. These directories are compiled ahead of it, for
            # their signatures alone; compileJava compiles them again with the
            # rest of the app, where the annotation processors see them.
            lines += ["",
                      "// [tool.codenameone] java: compiled before the Python is transpiled, which imports them.",
                      "def cn1JavaImports = tasks.register('compileCn1JavaImports', JavaCompile) {",
                      "    source(%s)" % ", ".join(extra),
                      "    classpath = configurations.compileClasspath",
                      "    destinationDirectory = layout.buildDirectory.dir('cn1-java-imports')",
                      "    options.encoding = 'UTF-8'",
                      "    options.compilerArgs = ['-proc:none']",
                      "}",
                      "tasks.withType(com.codename1.gradle.tasks.TranspilePythonTask).configureEach {",
                      # The classes alone: a task's outputs hold files that are not jars.
                      "    javaClassPath.from(cn1JavaImports.flatMap { it.destinationDirectory })",
                      "}"]
        # An app takes a library as a cn1lib, which brings the per-platform
        # jars its pom's profiles name too; a backend has no cn1lib
        # configuration and takes it as an ordinary library.
        configuration = "implementation" if self.is_backend else "cn1lib"
        deps = ["    %s %s" % (configuration, groovy_string(c)) for c in self.libraries]
        if self.is_backend and extra:
            # The directories a server shares with its app are written against
            # the client's annotations (@RestClient, @Mapped) and types
            # (Response, OnComplete), which the backend runtime lacks. They
            # compile against core, as the Maven edition's shared module does
            # (provided), and nothing of core ships; gradle.properties then
            # tells the ORM processor this module is the server.
            deps.append("    compileOnly %s" % groovy_string("com.codenameone:codenameone-core:"
                                                             + self.codenameone_version))
        if deps:
            lines += ["", "dependencies {"] + deps + ["}"]
        return "\n".join(lines) + "\n"

    def _gradle_properties(self, repository):
        props = {
            "org.gradle.configuration-cache": "true",
            "org.gradle.caching": "true",
            # javac compiles the transpiled modules inside the daemon, and at
            # Gradle's default 512 MiB a server with FastAPI and pydantic (Dash's,
            # 155 modules) stopped it with "the JVM garbage collector is
            # thrashing". Maven, which builds the same tree for the Maven edition,
            # starts with a quarter of the machine. A gradle.properties in
            # GRADLE_USER_HOME still overrides this.
            "org.gradle.jvmargs": "-Xmx2g -XX:MaxMetaspaceSize=512m -Dfile.encoding=UTF-8",
            "codename1.python.sourceDir": "../" + SOURCE_DIR,
            "codename1.python.javaDir": "../" + JAVA_DIR,
            "codename1.cssDir": "../" + CSS_DIR,
        }
        if repository:
            props["codename1.repository"] = repository
        if self.is_backend and self.java_dirs:
            # Core and the backend are both on its compile class path (see
            # _build_gradle), so the processor cannot read the module's kind.
            props["systemProp.cn1.backendOrm"] = "true"
        return "# Generated by cn1 from pyproject.toml; edit that instead.\n" + properties_text(props)

    def _entry_point(self):
        return ("package %s;\n\n"
                "import com.codename1.system.Lifecycle;\n\n"
                "/// Generated by cn1: runs the Python program's main module. The\n"
                "/// lifecycle reaches the module's own start(), stop() and destroy()\n"
                "/// functions, when it defines them.\n"
                "public class %s extends Lifecycle {\n"
                "    @Override\n"
                "    public void runApp() {\n"
                "        com.codename1.generated.python.PythonModules.runMain();\n"
                "    }\n\n"
                "    @Override\n"
                "    public void start() {\n"
                "        super.start();\n"
                "        com.codename1.generated.python.PythonModules.callMain(\"start\");\n"
                "    }\n\n"
                "    @Override\n"
                "    public void stop() {\n"
                "        super.stop();\n"
                "        com.codename1.generated.python.PythonModules.callMain(\"stop\");\n"
                "    }\n\n"
                "    @Override\n"
                "    public void destroy() {\n"
                "        com.codename1.generated.python.PythonModules.callMain(\"destroy\");\n"
                "        super.destroy();\n"
                "    }\n"
                "}\n") % (self.package, self.main_class)


def groovy_string(value):
    return "'" + value.replace("\\", "\\\\").replace("'", "\\'") + "'"


def properties_text(props):
    """``java.util.Properties`` text, escaped, keys sorted."""
    def esc(text, key):
        out = []
        for i, ch in enumerate(text):
            if ch == "\\":
                out.append("\\\\")
            elif ch == "\n":
                out.append("\\n")
            elif ch == "\r":
                out.append("\\r")
            elif ch == "\t":
                out.append("\\t")
            elif ch in "=:#!" or (ch == " " and (key or i == 0)):
                out.append("\\" + ch)
            elif ord(ch) < 0x20 or ord(ch) > 0x7e:
                # A character past U+FFFF is written as its UTF-16 surrogate pair.
                units = ch.encode("utf-16-be")
                out.append("".join("\\u%02x%02x" % (units[j], units[j + 1]) for j in range(0, len(units), 2)))
            else:
                out.append(ch)
        return "".join(out)
    return "".join("%s=%s\n" % (esc(k, True), esc(v, False)) for k, v in sorted(props.items()))


def _write(path, text):
    data = text.encode("utf-8")
    if os.path.isfile(path):
        with open(path, "rb") as f:
            if f.read() == data:
                return False
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "wb") as f:
        f.write(data)
    return True


def _copy_if_changed(src, dst):
    with open(src, "rb") as f:
        data = f.read()
    if os.path.isfile(dst):
        with open(dst, "rb") as f:
            if f.read() == data:
                return
    os.makedirs(os.path.dirname(dst), exist_ok=True)
    with open(dst, "wb") as f:
        f.write(data)
