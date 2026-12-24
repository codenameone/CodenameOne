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

import ast
import contextlib
import http.server
import io
import os
import sys
import tarfile
import tempfile
import threading
import unittest
import zipfile
from unittest import mock

sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), ".."))

from codenameone import cli, download, fullstack, jdk, project  # noqa: E402


def read(path):
    with open(path, encoding="utf-8") as f:
        return f.read()


TEMPLATE_SCRIPT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..", "..", "scripts",
                               "python-template.py")


class NewProjectTest(unittest.TestCase):
    def test_new_project_generates_a_build_the_plugin_reads(self):
        with tempfile.TemporaryDirectory() as tmp:
            target = os.path.join(tmp, "my-app")
            self.assertEqual(0, cli.main(["new", "my-app", "--directory", target]))
            for f in ("pyproject.toml", "src/main.py", "css/theme.css", ".gitignore", "icon.png"):
                self.assertTrue(os.path.isfile(os.path.join(target, f)), f)
            proj = project.Project(project.find_root(os.path.join(target, "src")))
            self.assertEqual("com.example.myapp", proj.package)
            self.assertEqual("MyApp", proj.main_class)
            out = proj.generate()
            props = read(os.path.join(out, "codenameone_settings.properties"))
            self.assertIn("codename1.packageName=com.example.myapp\n", props)
            self.assertIn("codename1.mainName=MyApp\n", props)
            self.assertIn("codename1.python.mainModule=main\n", props)
            self.assertIn("codename1.cssTheme=true\n", props)
            self.assertIn("codename1.python.sourceDir=../src\n",
                          read(os.path.join(out, "gradle.properties")))
            self.assertIn("id 'com.codenameone' version", read(os.path.join(out, "settings.gradle")))
            entry = read(os.path.join(out, "src/main/java/com/example/myapp/MyApp.java"))
            self.assertIn("PythonModules.runMain()", entry)
            gradle_props = read(os.path.join(out, "gradle.properties"))
            # Read in place, never copied: the simulator reloads the developer's file.
            self.assertIn("codename1.cssDir=../css\n", gradle_props)
            self.assertIn("codename1.python.javaDir=../java\n", gradle_props)
            self.assertFalse(os.path.exists(os.path.join(out, "src/main/css")))

    def test_new_refuses_a_non_empty_directory(self):
        with tempfile.TemporaryDirectory() as tmp:
            open(os.path.join(tmp, "x"), "w").close()
            self.assertEqual(1, cli.main(["new", "app", "--directory", tmp]))


class FullStackTemplateTest(unittest.TestCase):
    def test_the_choices_are_the_editions_scripts_python_template_assembles(self):
        script = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..", "..", "scripts",
                              "python-template.py")
        if not os.path.isfile(script):
            self.skipTest("not in the repository")
        found = {}
        exec(compile(read(script), script, "exec"), {"__name__": "python_template", "__file__": script}, found)
        self.assertEqual(sorted(found["EDITIONS"]), sorted(fullstack.TEMPLATES))

    def test_list_templates_names_every_choice(self):
        out = io.StringIO()
        real, sys.stdout = sys.stdout, out
        try:
            self.assertEqual(0, cli.main(["new", "--list-templates"]))
        finally:
            sys.stdout = real
        for name in fullstack.TEMPLATES:
            self.assertIn(name, out.getvalue())
        self.assertIn("Python app + Python server", out.getvalue())

    def test_an_unknown_template_is_refused_before_anything_is_fetched(self):
        with tempfile.TemporaryDirectory() as tmp:
            self.assertEqual(1, cli.main(["new", "x", "--template", "nope", "--directory", os.path.join(tmp, "x")]))

    def test_the_generator_is_asked_for_the_python_edition(self):
        calls = []
        real = fullstack.create
        fullstack.create = lambda *a, **k: calls.append(a) or os.makedirs(a[3]) or "maven"
        try:
            with tempfile.TemporaryDirectory() as tmp:
                target = os.path.join(tmp, "my-ledge")
                self.assertEqual(0, cli.main(["new", "my-ledge", "--template", "ledge", "--package", "com.acme.mine",
                                              "--directory", target]))
        finally:
            fullstack.create = real
        self.assertEqual([("ledge", "MyLedge", "com.acme.mine", target)], calls)

    def new_full_stack(self, layout, backend=False):
        real = fullstack.create

        def create(name, class_name, package, target, quiet=False):
            os.makedirs(os.path.join(target, "python-backend") if backend else target)
            return layout
        fullstack.create = create
        out = io.StringIO()
        cwd = os.getcwd()
        try:
            with tempfile.TemporaryDirectory() as tmp:
                os.chdir(tmp)
                with contextlib.redirect_stdout(out):
                    self.assertEqual(0, cli.main(["new", "my-ledge", "--template", "ledge"]))
                target = os.path.join(os.path.realpath(tmp), "my-ledge")
        finally:
            os.chdir(cwd)
            fullstack.create = real
        return out.getvalue().replace(target, "TARGET")

    def test_a_maven_edition_prints_what_it_always_has(self):
        # The published cn1 and the current site depend on this, word for word.
        self.assertEqual("Created TARGET\n\n"
                         "  cd my-ledge\n"
                         "  ./run-server.sh      # the server (.\\run-server.bat on Windows)\n"
                         "  ./run.sh             # the app, in the simulator, in a second terminal "
                         "(.\\run.bat on Windows)\n"
                         "\n"
                         "  python-backend/ is the same server written in Python.\n",
                         self.new_full_stack("maven", backend=True))
        self.assertNotIn("python-backend", self.new_full_stack(None))

    def test_a_pip_edition_is_run_with_cn1(self):
        self.assertEqual("Created TARGET\n\n"
                         "  cd %s\n"
                         "  cn1 run              # the server\n"
                         "\n"
                         "  cd my-ledge\n"
                         "  cn1 run              # the app, in the simulator, in a second terminal\n"
                         % os.path.join("my-ledge", "server"),
                         self.new_full_stack("pip"))

    def test_a_server_runs_the_dev_profile_unless_one_is_named(self):
        # Without a profile a template's server starts as a deployment and
        # refuses the keys it ships with.
        self.assertEqual({"CN1_PROFILE": "dev"}, cli.server_environment({}))
        self.assertEqual({"CN1_PROFILE": "dev"}, cli.server_environment({"CN1_PROFILE": " "}))
        self.assertEqual({}, cli.server_environment({"CN1_PROFILE": "test"}))
        self.assertEqual({}, cli.server_environment({"CN1_PROFILE": "prod"}))

    def test_the_layout_is_pip_only_when_the_site_lists_it(self):
        self.assertEqual("pip", fullstack.layout({"python.layouts": "maven,pip"}))
        self.assertEqual("pip", fullstack.layout({"python.layouts": " pip "}))
        self.assertEqual("maven", fullstack.layout({"python.layouts": "maven"}))
        self.assertEqual("maven", fullstack.layout({"python.layouts": "pipe"}))
        self.assertEqual("maven", fullstack.layout({}))
        cmd = fullstack.command("/jdk", ["a.jar"], "ledge", "MyLedge", "com.acme.mine", "out", "pip")
        self.assertEqual("pip", cmd[cmd.index("--build") + 1])

    def test_the_command_names_the_edition_and_the_maven_layout(self):
        cmd = fullstack.command("/jdk", ["a.jar", "b.jar"], "ledge", "MyLedge", "com.acme.mine", "out")
        self.assertIn("LEDGE_PYTHON", cmd)
        self.assertEqual("maven", cmd[cmd.index("--build") + 1])
        self.assertEqual("a.jar" + os.pathsep + "b.jar", cmd[cmd.index("-cp") + 1])


class ProjectTest(unittest.TestCase):
    def write(self, tmp, text):
        with open(os.path.join(tmp, "pyproject.toml"), "w", encoding="utf-8") as f:
            f.write(text)

    def test_the_entry_class_is_the_one_the_maven_edition_has(self):
        if not os.path.isfile(TEMPLATE_SCRIPT):
            self.skipTest("not in the repository")
        # The entry class text scripts/python-template.py writes, from its
        # lifecycle methods on: the two editions must start an app alike.
        texts = [n.left.value for n in ast.walk(ast.parse(read(TEMPLATE_SCRIPT)))
                 if isinstance(n, ast.BinOp) and isinstance(n.op, ast.Mod) and isinstance(n.left, ast.Constant)
                 and isinstance(n.left.value, str) and "extends Lifecycle" in n.left.value]
        self.assertEqual(1, len(texts))
        methods = texts[0][texts[0].index("    @Override\n    public void runApp()"):]
        self.assertIn("callMain(\"destroy\");\n        super.destroy();", methods)
        with tempfile.TemporaryDirectory() as tmp:
            self.write(tmp, '[project]\nname = "demo"\n[tool.codenameone]\npackage = "org.acme.demo"\n')
            entry = project.Project(tmp)._entry_point()
        self.assertTrue(entry.endswith("public class Demo extends Lifecycle {\n" + methods), entry)

    def test_java_directories_are_compiled_and_imported(self):
        with tempfile.TemporaryDirectory() as tmp:
            os.makedirs(os.path.join(tmp, "shared"))
            os.makedirs(os.path.join(tmp, "server"))
            self.write(tmp, '[project]\nname = "demo"\n[tool.codenameone]\njava = ["shared", "java"]\n')
            gradle = project.Project(tmp)._build_gradle()
            self.assertIn("        java.srcDir('../java')\n        java.srcDir('../shared')\n", gradle)
            self.assertEqual(1, gradle.count("'../java'"))
            self.assertIn("    source('../shared')\n", gradle)
            self.assertIn("TranspilePythonTask).configureEach {\n    javaClassPath.from(cn1JavaImports.flatMap { it.destinationDirectory })", gradle)
            self.write(os.path.join(tmp, "server"), '[project]\nname = "demo-server"\n[tool.codenameone]\n'
                                                    'kind = "server"\njava = ["../shared"]\n')
            gradle = project.Project(os.path.join(tmp, "server"))._build_gradle()
            self.assertIn("        java.srcDir('../../shared')\n", gradle)
            self.assertNotIn("assets", gradle)
            # Compiled against the client's annotations, which ship nowhere.
            server = project.Project(os.path.join(tmp, "server"))
            self.assertIn("    compileOnly 'com.codenameone:codenameone-core:%s'\n" % server.codenameone_version, gradle)
            self.assertIn("systemProp.cn1.backendOrm=true\n", server._gradle_properties(None))
            self.write(tmp, '[project]\nname = "demo"\n[tool.codenameone]\njava = ["shared"]\n')
            self.assertNotIn("compileOnly", project.Project(tmp)._build_gradle())
            self.assertNotIn("backendOrm", project.Project(tmp)._gradle_properties(None))
            self.assertIn("org.gradle.jvmargs=-Xmx2g -XX\\:MaxMetaspaceSize\\=512m -Dfile.encoding\\=UTF-8\n",
                          project.Project(tmp)._gradle_properties(None))
            self.write(tmp, '[project]\nname = "demo"\n[tool.codenameone]\n')
            gradle = project.Project(tmp)._build_gradle()
            self.assertNotIn("cn1JavaImports", gradle)
            self.assertNotIn("dependencies", gradle)

    def test_a_java_directory_must_exist_and_be_listed(self):
        with tempfile.TemporaryDirectory() as tmp:
            self.write(tmp, '[project]\nname = "demo"\n[tool.codenameone]\njava = ["shared"]\n')
            with self.assertRaises(project.ProjectError) as e:
                project.Project(tmp)
            self.assertIn("shared", str(e.exception))
            for bad in ('"shared"', '[1]', '[""]'):
                self.write(tmp, '[project]\nname = "demo"\n[tool.codenameone]\njava = %s\n' % bad)
                with self.assertRaises(project.ProjectError):
                    project.Project(tmp)

    def test_libraries_are_cn1libs_of_an_app_and_jars_of_a_server(self):
        with tempfile.TemporaryDirectory() as tmp:
            self.write(tmp, '[project]\nname = "demo"\n[tool.codenameone]\nversion = "8.0.1"\n'
                            'libraries = ["com.codenameone:cn1-app-kit-lib", "org.acme:maps-lib:2.1"]\n')
            proj = project.Project(tmp)
            self.assertEqual(["com.codenameone:cn1-app-kit-lib:8.0.1", "org.acme:maps-lib:2.1"], proj.libraries)
            self.assertIn("dependencies {\n    cn1lib 'com.codenameone:cn1-app-kit-lib:8.0.1'\n"
                          "    cn1lib 'org.acme:maps-lib:2.1'\n}\n", proj._build_gradle())
            for kind in ("server", "cli"):
                self.write(tmp, '[project]\nname = "demo"\n[tool.codenameone]\nkind = "%s"\n'
                                'libraries = ["com.codenameone:cn1-app-kit-backend"]\n' % kind)
                self.assertIn("    implementation 'com.codenameone:cn1-app-kit-backend:%s'\n"
                              % project.CODENAMEONE_VERSION, project.Project(tmp)._build_gradle())

    def test_a_library_must_be_maven_coordinates(self):
        with tempfile.TemporaryDirectory() as tmp:
            for bad in ('["cn1-app-kit-lib"]', '["a:b:c:d"]', '["a::c"]', '["a:b c"]', '"a:b"', '[["a:b"]]'):
                self.write(tmp, '[project]\nname = "demo"\n[tool.codenameone]\nlibraries = %s\n' % bad)
                with self.assertRaises(project.ProjectError, msg=bad):
                    project.Project(tmp)

    def test_hints_and_settings_become_properties(self):
        with tempfile.TemporaryDirectory() as tmp:
            self.write(tmp, '[project]\nname = "demo"\n[tool.codenameone]\npackage = "org.acme.demo"\n'
                            'version = "8.0.1"\n[tool.codenameone.hints]\n"ios.foo" = true\nbar = 3\n'
                            '[tool.codenameone.settings]\n"codename1.ios.certificate" = "c:\\\\x y.p12"\n')
            proj = project.Project(tmp)
            props = proj.settings_properties()
            self.assertEqual("true", props["codename1.arg.ios.foo"])
            self.assertEqual("3", props["codename1.arg.bar"])
            self.assertEqual("8.0.1", proj.codenameone_version)
            text = project.properties_text({"codename1.ios.certificate": "c:\\x y.p12"})
            self.assertEqual("codename1.ios.certificate=c\\:\\\\x y.p12\n", text)
            self.assertEqual("css=false", "css=" + props["codename1.cssTheme"])

    def test_settings_keys_must_be_codename1(self):
        with tempfile.TemporaryDirectory() as tmp:
            self.write(tmp, '[project]\nname = "demo"\n[tool.codenameone.settings]\nfoo = "x"\n')
            with self.assertRaises(project.ProjectError):
                project.Project(tmp)

    def test_invalid_package_is_rejected(self):
        with tempfile.TemporaryDirectory() as tmp:
            self.write(tmp, '[project]\nname = "demo"\n[tool.codenameone]\npackage = "com.class.x"\n')
            with self.assertRaises(project.ProjectError):
                project.Project(tmp)

    def test_main_comes_from_project_scripts(self):
        with tempfile.TemporaryDirectory() as tmp:
            self.write(tmp, '[project]\nname = "demo"\n[project.scripts]\ndemo = "demo.app"\n'
                            '[tool.codenameone]\n')
            self.assertEqual("demo.app", project.Project(tmp).main_module)

    def test_a_script_naming_a_function_needs_main(self):
        with tempfile.TemporaryDirectory() as tmp:
            self.write(tmp, '[project]\nname = "demo"\n[project.scripts]\ndemo = "demo.app:run"\n'
                            '[tool.codenameone]\n')
            with self.assertRaises(project.ProjectError):
                project.Project(tmp)
            self.write(tmp, '[project]\nname = "demo"\n[project.scripts]\ndemo = "demo.app:run"\n'
                            '[tool.codenameone]\nmain = "demo.app"\n')
            self.assertEqual("demo.app", project.Project(tmp).main_module)

    def test_a_pyproject_without_the_table_is_not_a_project(self):
        with tempfile.TemporaryDirectory() as tmp:
            self.write(tmp, '[project]\nname = "demo"\n')
            with self.assertRaises(project.ProjectError):
                project.find_root(tmp)

    def test_non_ascii_values_are_escaped(self):
        self.assertEqual("k=caf\\u00e9 \\ud83d\\ude00\n", project.properties_text({"k": "caf\u00e9 \U0001F600"}))

    def test_names(self):
        self.assertEqual("MyCoolApp", project.class_name("my-cool_app"))
        self.assertEqual("app2go", project.identifier("2go"))


class ExtractTest(unittest.TestCase):
    def test_zip_entry_outside_is_refused(self):
        with tempfile.TemporaryDirectory() as tmp:
            archive = os.path.join(tmp, "bad.zip")
            with zipfile.ZipFile(archive, "w") as z:
                z.writestr("../evil.txt", "x")
            with self.assertRaises(download.DownloadError):
                download.extract(archive, os.path.join(tmp, "out"))
            self.assertFalse(os.path.exists(os.path.join(tmp, "evil.txt")))

    def test_tar_link_outside_is_refused(self):
        with tempfile.TemporaryDirectory() as tmp:
            archive = os.path.join(tmp, "bad.tar.gz")
            with tarfile.open(archive, "w:gz") as t:
                info = tarfile.TarInfo("jdk/link")
                info.type = tarfile.SYMTYPE
                info.linkname = "../../etc"
                t.addfile(info)
            with self.assertRaises(download.DownloadError):
                download.extract(archive, os.path.join(tmp, "out"))

    def test_zip_keeps_the_exec_bit(self):
        if os.name == "nt":
            return
        with tempfile.TemporaryDirectory() as tmp:
            archive = os.path.join(tmp, "ok.zip")
            with zipfile.ZipFile(archive, "w") as z:
                info = zipfile.ZipInfo("g/bin/gradle")
                info.external_attr = 0o755 << 16
                z.writestr(info, "#!/bin/sh\n")
            out = download.extract(archive, os.path.join(tmp, "out"))
            self.assertTrue(os.access(os.path.join(out, "g/bin/gradle"), os.X_OK))

    def test_tar_jdk_layout_is_found(self):
        with tempfile.TemporaryDirectory() as tmp:
            archive = os.path.join(tmp, "jdk.tar.gz")
            with tarfile.open(archive, "w:gz") as t:
                data = b"JAVA_VERSION=\"21.0.5\"\n"
                for name, payload in (("jdk-21/Contents/Home/release", data),
                                      ("jdk-21/Contents/Home/bin/" + os.path.basename(jdk.java_executable("")),
                                       b"")):
                    info = tarfile.TarInfo(name)
                    info.size = len(payload)
                    info.mode = 0o755
                    t.addfile(info, io.BytesIO(payload))
            out = download.extract(archive, os.path.join(tmp, "out"))
            home = jdk.find_java_home(out)
            self.assertTrue(home.endswith(os.path.join("Contents", "Home")))
            self.assertEqual(21, jdk.java_release(home))


class JdkReleaseTest(unittest.TestCase):
    """Where the JDK comes from; nothing here leaves this machine."""

    TAG = "https://github.com/adoptium/temurin25-binaries/releases/tag/"
    SHA = "ab" * 32

    def release(self, api, tag="jdk-25.0.5.1%2B2", system="linux", checksum=None):
        def read(url):
            if url.startswith("https://api.adoptium.net/"):
                if api is None:
                    raise download.DownloadError("Could not read the API: 403")
                return api
            self.assertTrue(url.endswith(".sha256.txt"), url)
            return self.SHA + "  the-archive\n" if checksum is None else checksum

        with mock.patch.object(download, "read_text", read), \
                mock.patch.object(download, "redirect_target", lambda url: self.TAG + tag), \
                mock.patch.object(jdk, "host_os", lambda: system), \
                mock.patch.object(jdk, "host_arch", lambda: "x64"):
            return jdk.latest_release()

    def test_the_api_answers_first(self):
        api = ('[{"release_name": "jdk-25.0.9+1", "binary": {"package": '
               '{"link": "https://example.com/jdk.tar.gz", "checksum": "c"}}}]')
        self.assertEqual(("jdk-25.0.9+1", "https://example.com/jdk.tar.gz", "c"), self.release(api))

    def test_github_answers_while_the_api_is_down(self):
        base = "https://github.com/adoptium/temurin25-binaries/releases/download/jdk-25.0.5.1%2B2/"
        for api in (None, "<html>blocked</html>", "[]", "[{}]", '{"error": 1}'):
            self.assertEqual(("jdk-25.0.5.1+2", base + "OpenJDK25U-jdk_x64_linux_hotspot_25.0.5.1_2.tar.gz",
                              self.SHA), self.release(api))
        self.assertEqual(base + "OpenJDK25U-jdk_x64_windows_hotspot_25.0.5.1_2.zip",
                         self.release(None, system="windows")[1])

    def test_a_redirect_is_followed_to_its_target(self):
        class Handler(http.server.BaseHTTPRequestHandler):
            def do_GET(self):
                known = self.path in ("/latest", "/tag/jdk-25%2B36")
                self.send_response(302 if self.path == "/latest" else 200 if known else 404)
                if self.path == "/latest":
                    self.send_header("Location", "/tag/jdk-25%2B36")
                self.send_header("Content-Length", "0")
                self.end_headers()

            def log_message(self, *args):
                pass

        with http.server.HTTPServer(("127.0.0.1", 0), Handler) as server:
            threading.Thread(target=server.serve_forever, daemon=True).start()
            try:
                base = "http://127.0.0.1:%d" % server.server_address[1]
                self.assertEqual(base + "/tag/jdk-25%2B36", download.redirect_target(base + "/latest"))
                with self.assertRaises(download.DownloadError):
                    download.redirect_target(base + "/missing")
            finally:
                server.shutdown()

    def test_an_unverifiable_download_is_refused(self):
        with self.assertRaises(download.DownloadError):
            self.release(None, checksum="<html>not found</html>")

    def test_both_failures_are_named(self):
        with self.assertRaises(download.DownloadError) as raised:
            self.release(None, tag="nightly")
        self.assertIn("403", str(raised.exception))
        self.assertIn("nightly", str(raised.exception))


if __name__ == "__main__":
    unittest.main()
