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

import io
import os
import sys
import tarfile
import tempfile
import unittest
import zipfile

sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), ".."))

from codenameone import cli, download, fullstack, jdk, project  # noqa: E402


def read(path):
    with open(path, encoding="utf-8") as f:
        return f.read()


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
        fullstack.create = lambda *a, **k: calls.append(a) or os.makedirs(a[3])
        try:
            with tempfile.TemporaryDirectory() as tmp:
                target = os.path.join(tmp, "my-ledge")
                self.assertEqual(0, cli.main(["new", "my-ledge", "--template", "ledge", "--package", "com.acme.mine",
                                              "--directory", target]))
        finally:
            fullstack.create = real
        self.assertEqual([("ledge", "MyLedge", "com.acme.mine", target)], calls)

    def test_the_command_names_the_edition_and_the_maven_layout(self):
        cmd = fullstack.command("/jdk", ["a.jar", "b.jar"], "ledge", "MyLedge", "com.acme.mine", "out")
        self.assertIn("LEDGE_PYTHON", cmd)
        self.assertEqual("maven", cmd[cmd.index("--build") + 1])
        self.assertEqual("a.jar" + os.pathsep + "b.jar", cmd[cmd.index("-cp") + 1])


class ProjectTest(unittest.TestCase):
    def write(self, tmp, text):
        with open(os.path.join(tmp, "pyproject.toml"), "w", encoding="utf-8") as f:
            f.write(text)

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


if __name__ == "__main__":
    unittest.main()
