#!/usr/bin/env python3
"""Make the Python edition of a full-stack template (scripts/<name>).

    python3 scripts/python-template.py <name> <out-dir>

A template is one Maven project: `shared` (the REST contract, Java
interfaces the client calls through RestClients), `backend` (the server, on
the annotation-driven Java backend) and `common` (the app). Its Python
edition is the same project with the app written in Python: the sources
under scripts/<name>/python replace the Java client in
common/src/main/java, which keeps only the entry class that runs the
Python main module. `shared` and `backend` are the Java template's own,
copied unchanged -- the contract has to stay Java for RestClients to
generate the client half of it.

A template may also carry `python-backend/`: the same server written in
Python (Flask and SQLAlchemy, with the game or business rules still the
Java `shared` module's), built by scripts/python-backend/build.sh. The
edition gets it as `python-backend/`, beside the Java `backend`, which
stays the default the app is built and tested against.

The common pom gets the Python profile and the transpile-python goal, the
same text cn1:import-python-project adds (PythonPomUpdater), and the
settings file names the main module.

The output is what CI builds and the simulator runs, so this script is
the only place the edition is assembled: there is no second copy of the
Java project to drift from it.
"""
import re
import shutil
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]

# The Python editions that exist; a template without a python/ tree has none.
EDITIONS = ("bastion", "dash", "fieldline", "ledge", "lingo", "papercut", "parley", "plaza", "skirmish", "slate", "tells")

PROFILE = """        <!-- Python support, added by cn1:import-python-project. -->
        <profile>
            <id>python</id>
            <activation>
                <file>
                    <exists>${basedir}/src/main/python</exists>
                </file>
            </activation>
            <dependencies>
                <dependency>
                    <groupId>com.codenameone</groupId>
                    <artifactId>codenameone-python-runtime</artifactId>
                    <version>${cn1.version}</version>
                </dependency>
                <dependency>
                    <groupId>com.codenameone</groupId>
                    <artifactId>java-runtime</artifactId>
                    <version>${cn1.version}</version>
                    <scope>provided</scope>
                </dependency>
            </dependencies>
        </profile>
"""

EXECUTION = """                    <execution>
                        <id>transpile-python</id>
                        <phase>generate-sources</phase>
                        <goals>
                            <goal>transpile-python</goal>
                        </goals>
                    </execution>
"""

# What the Java project carries that the edition does not: build output,
# the Python sources themselves (they move into common), and the Java
# client's own tests, which drive Java classes the edition does not have.
SKIP = {"target", "python", "python-test", "python-backend", ".idea", "node_modules"}


def setting(props, key):
    m = re.search(r"^" + re.escape(key) + r"=(.*)$", props, re.M)
    if not m:
        raise SystemExit("codenameone_settings.properties has no " + key)
    return m.group(1).strip()


def wire_pom(pom):
    if "codenameone-python-runtime" not in pom:
        at = pom.rfind("</profiles>")
        if at < 0:
            raise SystemExit("common/pom.xml has no <profiles> to add the Python profile to")
        pom = pom[:at] + PROFILE + "    " + pom[at:]
    if "<goal>transpile-python</goal>" not in pom:
        plugin = pom.find("<artifactId>codenameone-maven-plugin</artifactId>")
        executions = pom.find("<executions>", plugin)
        end = pom.find("</plugin>", plugin)
        if plugin < 0 or executions < 0 or executions > end:
            raise SystemExit("common/pom.xml: the codenameone-maven-plugin has no <executions>")
        at = executions + len("<executions>\n")
        pom = pom[:at] + EXECUTION + pom[at:]
    return pom


def assemble(name, out):
    src = ROOT / "scripts" / name
    python = src / "python"
    if not python.is_dir():
        raise SystemExit("scripts/%s has no python/ tree: no Python edition" % name)
    if out.exists() and any(out.iterdir()):
        raise SystemExit("%s exists and is not empty" % out)
    # Only the template's own top-level entries are skipped: a package or
    # resource directory named `python` or `target` deeper down is kept.
    shutil.copytree(src, out, ignore=lambda d, names: [n for n in names if n in SKIP and Path(d) == src]
                    + [n for n in names if n == "target"])
    common = out / "common"
    settings = common / "codenameone_settings.properties"
    props = settings.read_text(encoding="iso-8859-1")
    pkg = setting(props, "codename1.packageName")
    main = setting(props, "codename1.mainName")
    java = common / "src" / "main" / "java"
    shutil.rmtree(java / pkg.replace(".", "/"))
    tests = common / "src" / "test" / "java"
    if tests.is_dir():
        shutil.rmtree(tests)
    # The edition's own tests: they drive the app by component name, since
    # the client classes the Java tests call are Python here.
    journey = src / "python-test"
    if journey.is_dir():
        dest = tests / pkg.replace(".", "/")
        dest.mkdir(parents=True)
        for f in sorted(journey.glob("*.java")):
            shutil.copy(f, dest / f.name)
    entry = java / pkg.replace(".", "/") / (main + ".java")
    entry.parent.mkdir(parents=True)
    entry.write_text("package %s;\n\n"
                     "import com.codename1.system.Lifecycle;\n\n"
                     "/// The Codename One entry point: runs the app's Python main module,\n"
                     "/// src/main/python/main.py. The lifecycle reaches the module's own\n"
                     "/// start(), stop() and destroy() functions, when it defines them.\n"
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
                     "}\n" % (pkg, main), encoding="utf-8")
    shutil.copytree(python, common / "src" / "main" / "python")
    server = src / "python-backend"
    if server.is_dir():
        shutil.copytree(server, out / "python-backend",
                        ignore=shutil.ignore_patterns("__pycache__", ".pytest_cache", "*.pyc"))
    if "codename1.python.mainModule" not in props:
        props = props.rstrip("\n") + "\ncodename1.python.mainModule=main\n"
        settings.write_text(props, encoding="iso-8859-1")
    pom = common / "pom.xml"
    pom.write_text(wire_pom(pom.read_text(encoding="utf-8")), encoding="utf-8")
    print("Assembled the Python edition of %s in %s" % (name, out))


def main(argv):
    if len(argv) != 2 or argv[0] not in EDITIONS:
        raise SystemExit("usage: python-template.py " + "|".join(EDITIONS) + " <out-dir>")
    assemble(argv[0], Path(argv[1]).resolve())


if __name__ == "__main__":
    main(sys.argv[1:])
