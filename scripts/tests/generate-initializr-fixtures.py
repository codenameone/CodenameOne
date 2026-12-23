#!/usr/bin/env python3
"""Compile and run the real Initializr generator with its shipped resource ZIPs."""
from concurrent.futures import ThreadPoolExecutor
import os
from pathlib import Path
import subprocess
import sys
import tempfile
import urllib.request
import xml.etree.ElementTree as ET
import zipfile

root = Path(__file__).resolve().parents[2]
output = Path(sys.argv[1]).resolve()
ns = {'m': 'http://maven.apache.org/POM/4.0.0'}
version = ET.parse(root / 'scripts/initializr/pom.xml').find('m:properties/m:cn1.version', ns).text


def check_gradle_fixture(archive, z, maven_settings):
    """A Gradle download: one project at the root, the shared template's build files,
    nothing of Maven's, and an extractable, executable wrapper."""
    names = set(z.namelist())
    backend_only = '-BACKEND_ONLY-' in archive.name or '-COMMAND_LINE-' in archive.name
    for name in names:
        assert not name.startswith('common/') and not name.endswith('pom.xml'), (archive.name, name)
        assert not name.startswith(('mvnw', '.mvn/')) and name not in ('build.sh', 'run.sh', 'build.bat', 'run.bat'), \
            (archive.name, name)
    for name in ['settings.gradle.kts', 'build.gradle.kts', 'gradle.properties', '.gitignore', 'gradlew',
                 'gradlew.bat', 'gradle/wrapper/gradle-wrapper.jar', 'gradle/wrapper/gradle-wrapper.properties']:
        assert name in names, (archive.name, name)
    settings = z.read('settings.gradle.kts').decode()
    assert 'id("com.codenameone") version "' in settings and 'rootProject.name = "launcherprobe"' in settings, settings
    readme = z.read('README.md').decode()
    assert 'JDK 17 or newer' in readme and './gradlew' in readme and 'mvn' not in readme, readme
    if backend_only:
        assert 'codenameone_settings.properties' not in names and 'application.properties' in names, archive.name
    else:
        # The app's settings are common.zip's, moved to the root: byte-identical to
        # what a Maven download ships in common/, which scaffolding-parity.yml holds
        # to the archetype.
        assert z.read('codenameone_settings.properties') == maven_settings, archive.name
        assert 'mvn ' not in z.read('AGENTS.md').decode(), archive.name
    if os.name != 'nt':
        with tempfile.TemporaryDirectory(prefix='cn1-gradle-fixture-') as extract:
            subprocess.run(['unzip', '-q', str(archive), '-d', extract], check=True)
            assert os.access(Path(extract) / 'gradlew', os.X_OK), 'gradlew must extract executable without chmod'


PLATFORM_DIRS = ('android/', 'ios/', 'javase/', 'javascript/', 'linux/', 'win/')


def check_maven_layout_fixture(archive, z):
    """A Maven download with the layout choices: MAVEN-<layout>-<IDE>.zip."""
    names = set(z.namelist())
    layout = archive.name.split('-')[1]
    root_pom = z.read('pom.xml').decode()
    if layout in ('BACKEND_ONLY', 'COMMAND_LINE'):
        for name in names:
            assert not name.startswith(('common/', 'backend/') + PLATFORM_DIRS), (archive.name, name)
            assert name not in ('build.sh', 'run.sh', 'build.bat', 'run.bat', 'AGENTS.md'), (archive.name, name)
            assert not (name.endswith('/pom.xml')), (archive.name, name)
            if name.endswith(('.java', '.properties', '.md', '.xml', '.json')):
                text = z.read(name).decode()
                assert 'gradle' not in text.lower(), (archive.name, name)
                # The Gradle downloads refuse a leftover template token in the generator;
                # these are held to the same here.
                assert '__PROJECT_NAME__' not in text and '__BACKEND__' not in text, (archive.name, name)
        assert '<parent>' not in root_pom and '<artifactId>codenameone-backend</artifactId>' in root_pom, archive.name
        main = 'src/main/java/com/example/probe/' + ('Api.java' if layout == 'BACKEND_ONLY' else 'Hello.java')
        for name in ['mvnw', 'mvnw.cmd', 'application.properties', main, 'README.md']:
            assert name in names, (archive.name, name)
        assert './mvnw cn1:backend' in z.read(main).decode(), archive.name
        if layout == 'COMMAND_LINE':
            # A tool, not a server: a command and its test, nothing that serves.
            assert '-Dcn1.backend.args' in z.read(main).decode(), archive.name
            assert 'src/test/java/com/example/probe/HelloTest.java' in names, archive.name
            assert not any(n.endswith(('Api.java', 'ApiTest.java')) for n in names), archive.name
        else:
            assert 'application-dev.properties' in names, archive.name
        return False
    full = layout == 'FULL'
    for name in names:
        if not full:
            assert not name.startswith(PLATFORM_DIRS), (archive.name, name)
        if layout == 'APP':
            assert not name.startswith('backend/'), (archive.name, name)
    assert ('backend/pom.xml' in names) == (layout in ('APP_WITH_BACKEND', 'FULL')), archive.name
    assert ('<activeByDefault>' in root_pom) == full, archive.name
    assert '<exists>${basedir}/android/pom.xml</exists>' in root_pom, archive.name
    common_pom = z.read('common/pom.xml').decode()
    assert '<goal>compile-javase-natives</goal>' in common_pom, archive.name
    assert common_pom.count('<id>simulator</id>') == 1, archive.name
    return True


# What each full-stack template's fixture must hold: its contract, and one screen.
FULL_STACK = {
    'WAYLINE': ('api/RiderApi.java', 'rider/RiderForm.java'),
    'SAVOR': ('api/OrderApi.java', 'customer/CustomerForm.java'),
    'SKIRMISH': ('api/AccountApi.java', 'ui/HomeForm.java'),
    'DASH': ('api/AccountApi.java', 'ui/HomeForm.java'),
    'SPLAT': ('api/AccountApi.java', 'ui/HomeForm.java'),
    'PAPERCUT': ('api/RunApi.java', 'ui/HomeForm.java'),
    'LEDGE': ('api/RunApi.java', 'ui/HomeForm.java'),
    'TELLS': ('api/RunApi.java', 'ui/HomeForm.java'),
    'PARLEY': ('api/ConversationApi.java', 'ui/CallScreen.java'),
    'REEL': ('api/CatalogApi.java', 'ui/WelcomeForm.java'),
    'BASTION': ('api/BankingApi.java', 'ui/HomeForm.java'),
    'PULSE': ('api/BookingApi.java', 'ui/WelcomeForm.java'),
    'SLATE': ('api/AppointmentApi.java', 'ui/WelcomeForm.java'),
    'FIELDLINE': ('api/FieldApi.java', 'field/TodayForm.java'),
    'BAZAAR': ('api/OrderApi.java', 'shop/CheckoutForm.java'),
    'LINGO': ('api/LearnApi.java', 'learn/LearnHome.java'),
    'PLAZA': ('api/AccountApi.java', 'feed/FeedForm.java'),
}


# A build hint each template's settings carry and a plain project's do not.
TEMPLATE_HINT = {
    'WAYLINE': 'codename1.arg.ios.NSLocationWhenInUseUsageDescription=',
    'SAVOR': 'codename1.arg.ios.NSLocationWhenInUseUsageDescription=',
    'SKIRMISH': None,
    'DASH': None,
    'SPLAT': None,
    'PAPERCUT': None,
    'LEDGE': None,
    'TELLS': None,
    'PARLEY': 'codename1.arg.ios.NSMicrophoneUsageDescription=',
    'BASTION': 'codename1.arg.ios.detectJailbreak=true',
    'REEL': None,
    'PULSE': 'codename1.arg.ios.NSHealthShareUsageDescription=',
    'SLATE': 'codename1.arg.ios.NSCalendarsFullAccessUsageDescription=',
    'FIELDLINE': 'codename1.arg.ios.NSLocationWhenInUseUsageDescription=',
    'BAZAAR': 'codename1.arg.ios.NSCameraUsageDescription=',
    'LINGO': 'codename1.arg.ios.NSSpeechRecognitionUsageDescription=',
    'PLAZA': 'codename1.arg.ios.NSCameraUsageDescription=',
}


FIRST_FULL_STACK = next(iter(FULL_STACK))
LAUNCHERS = ('build.sh', 'build.bat', 'run.sh', 'run.bat', 'mvnw', 'mvnw.cmd', 'backend/server.sh', 'run-server.sh', 'run-server.bat')


def same_launchers(archive, twin):
    """Whether `archive` holds exactly the launchers `twin` does, and some."""
    if not twin.exists():
        return False
    with zipfile.ZipFile(archive) as a, zipfile.ZipFile(twin) as b:
        names = [n for n in a.namelist() if n in LAUNCHERS or n.startswith('.mvn/')]
        if not names or sorted(names) != sorted(n for n in b.namelist() if n in LAUNCHERS or n.startswith('.mvn/')):
            return False
        return all(a.read(n) == b.read(n) for n in names)


def check_full_stack_fixture(archive, z, template):
    """A full-stack template: <TEMPLATE>-<layout>-<IDE>.zip. An app, its server and
    the contract module both compile against, all of it renamed to the project."""
    names = set(z.namelist())
    contract, screen = FULL_STACK[template]
    token = template.lower()
    full = archive.name.split('-')[1] == 'FULL'
    root_pom = ''.join(z.read('pom.xml').decode().split())
    assert '<module>shared</module><module>common</module>' in root_pom, archive.name
    # The games keep their rules in shared, beside the contract, as FIELDLINE keeps its engine;
    # PAPERCUT and LEDGE have none: its arena runs in the app, and the server bounds scores.
    # TELLS keeps its poker engine in shared.
    game = template in ('SKIRMISH', 'DASH', 'SPLAT', 'PAPERCUT', 'LEDGE', 'TELLS')
    assert '<module>rules</module>' not in root_pom, archive.name
    for module in ('shared', 'common', 'backend'):
        assert module + '/pom.xml' in names, (archive.name, module)
    for module in ('common', 'backend'):
        assert '<artifactId>launcherprobe-shared</artifactId>' in z.read(module + '/pom.xml').decode(), \
            (archive.name, module)
    assert ('javase/pom.xml' in names) == full, archive.name
    for name in ['shared/src/main/java/com/example/probe/' + contract,
                 'backend/src/main/java/com/example/probe/SecurityConfig.java',
                 'backend/src/main/resources/db/migration/' + ('V1__game.sql' if game else 'V4__accounts.sql' if template == 'BASTION' else 'V2__accounts.sql' if template in ('PULSE', 'SLATE') else 'V1__accounts.sql'),
                 'backend/server.sh',
                 'common/src/main/java/com/example/probe/LauncherProbe.java',
                 'common/src/main/java/com/example/probe/' + screen]:
        assert name in names, (archive.name, name)
    # The generic server every other project gets is replaced, not merged with.
    assert 'backend/src/main/java/com/example/probe/Greeter.java' not in names, archive.name
    css = z.read('common/src/main/css/theme.css').decode()
    # SKIRMISH's look is art, not a palette, so it takes no colour scheme.
    assert game or ('--brand: #0f766e;' in css and '--radius: 0.6mm;' in css
                     and 'Initializr Theme Overrides' not in css), archive.name
    assert z.read('common/icon.png') == b'\x89PNG', archive.name
    settings = z.read('common/codenameone_settings.properties').decode()
    assert TEMPLATE_HINT[template] is None or TEMPLATE_HINT[template] in settings, archive.name
    assert ('## The game and its server' if game else '## The app and its server') in z.read('README.md').decode(), \
        archive.name
    for name in names:
        # The agent skill names the demos on purpose (GeneratorModel.isAgentSkillPath):
        # it is how an agent finds this demo's upstream source.
        if name.startswith('.agent-skills/') or name in ('AGENTS.md', '.claude/skills/codename-one/SKILL.md'):
            continue
        assert token not in name.lower(), (archive.name, name)
        if name.endswith(('.png', '.jar', '.res', '.ttf', '.glb')):
            continue
        text = z.read(name).decode('utf-8', 'replace')
        # The name's three spellings, as GeneratorModelMatrixTest checks them, not a
        # case-folded search: folded, "reel" is inside "hasMoreElements".
        assert not any(t in text for t in (token, token.capitalize(), token.upper())), (archive.name, name)
        assert 'myappname' not in text.lower(), (archive.name, name)


with tempfile.TemporaryDirectory(prefix='cn1-generator-') as directory:
    work = Path(directory)
    deps = []
    for name in ['codenameone-core', 'codenameone-javase']:
        relative = Path('com/codenameone') / name / version / (name + '-' + version + '.jar')
        cached = Path(os.environ.get('CN1_TEST_MAVEN_REPOSITORY', Path.home() / '.m2/repository')) / relative
        if cached.is_file():
            deps.append(cached)
        else:
            jar = work / (name + '.jar')
            urllib.request.urlretrieve('https://repo.codenameone.com/maven2/' + relative.as_posix(), jar)
            deps.append(jar)
    deps.append(root / 'scripts/initializr/cn1libs/ZipSupport/jars/main.zip')
    classes = work / 'classes'
    classes.mkdir()
    resources = root / 'scripts/initializr/common/src/main/resources'
    # Same input and layout as common/pom.xml's package-claude-skill and
    # package-gradle-template executions.
    gradle_template = root / 'maven/build-engine/src/main/resources/com/codename1/project/templates/gradle'
    for name, source in [('skill.zip', resources / 'skill'), ('gradle.zip', gradle_template)]:
        with zipfile.ZipFile(classes / name, 'w', zipfile.ZIP_DEFLATED) as archive:
            for path in sorted(source.rglob('*')):
                if path.is_file():
                    archive.write(path, path.relative_to(source).as_posix())
    sources = root / 'scripts/initializr/common/src/main/java'
    java = list((sources / 'com/codename1/initializr/model').glob('*.java'))
    java += [sources / 'com/codename1/initializr/WebsiteThemeNative.java', root / 'scripts/tests/GenerateInitializr.java']
    cp = os.pathsep.join(map(str, deps))
    subprocess.run(['javac', '--release', '8', '-encoding', 'UTF-8', '-cp', cp, '-d', str(classes)] + list(map(str, java)), check=True)
    shipped = '--shipped' in sys.argv[2:]
    subprocess.run(['java', '-Djava.awt.headless=true', '-cp', cp + os.pathsep + str(classes) + os.pathsep + str(resources),
                    'com.codename1.initializr.model.GenerateInitializr', str(output)] + (['shipped'] if shipped else []),
                   # Ends a run that hangs. It takes seconds, and over a minute on a machine that is busy.
                   check=True, timeout=600)
    if shipped:
        # Only the downloads; scripts/initializr/e2e-shipped.sh checks and runs them.
        print('Wrote the shipped downloads to', output)
        sys.exit(0)
    maven_settings = zipfile.ZipFile(output / 'INTELLIJ-JAVA_17.zip').read('common/codenameone_settings.properties')
    launcher_runs = []
    for archive in sorted(output.glob('*.zip')):
        with zipfile.ZipFile(archive) as z:
            assert z.testzip() is None
            for entry in z.infolist():
                executable = ('build.sh', 'run.sh', 'mvnw', 'gradlew', 'backend/server.sh', 'run-server.sh')
                expected = 0o100755 if entry.filename in executable else 0o100644
                assert entry.create_system == 3 and entry.external_attr >> 16 == expected, entry.filename
            if archive.name.startswith('GRADLE-'):
                check_gradle_fixture(archive, z, maven_settings)
                continue
            if archive.name.startswith('MAVEN-') and not check_maven_layout_fixture(archive, z):
                continue
            template = archive.name.split('-')[0]
            if template in FULL_STACK:
                check_full_stack_fixture(archive, z, template)
            readme = z.read('README.md').decode()
            assert 'JDK ' + ('8' if 'JAVA_8' in archive.name else '17') + ' or newer' in readme
            if template in FULL_STACK:
                # A complete app's first run is its server, then the app
                # (GeneratorModel.nextSteps); a client-only cloud build would
                # show a login screen with no server behind it.
                assert '.\\run-server.bat\n.\\run.bat' in readme and './run-server.sh\n./run.sh' in readme, archive.name
            else:
                assert '.\\build.bat javascript_cloud' in readme and './build.sh javascript_cloud' in readme
            if archive.name.startswith('ECLIPSE'):
                assert 'Run/Debug > Launch Configurations' in readme
        # The full-stack templates are generated from one skeleton, so their
        # launchers are byte for byte the same: run them for the first template
        # only and hold every other one to it. Running each again took macOS
        # past the job's timeout once a second template was added.
        template = archive.name.split('-')[0]
        twin = output / archive.name.replace(template + '-', FIRST_FULL_STACK + '-', 1)
        if template in FULL_STACK and template != FIRST_FULL_STACK and same_launchers(archive, twin):
            continue
        # The launcher's reason table once, on the default download; the rest of
        # the launcher checks on every archive.
        reasons = ['--reasons'] if archive.name == 'INTELLIJ-JAVA_17.zip' else []
        launcher_runs.append([sys.executable, str(root / 'scripts/test-starter-launchers.py'), str(archive)] + reasons)

    # The launcher runs go in parallel. Each is isolated -- its own temporary
    # project, Maven wrapper cache and recorder port -- and one at a time they
    # took the macOS job (about 37 s each, over ninety of them) past its hour.
    def run_launchers(command):
        result = subprocess.run(command, text=True, stdout=subprocess.PIPE, stderr=subprocess.STDOUT)
        return command[2], result.returncode, result.stdout

    failed = []
    with ThreadPoolExecutor(max_workers=max(1, min(4, os.cpu_count() or 1))) as pool:
        for archive_path, code, out in pool.map(run_launchers, launcher_runs):
            print('=== ' + Path(archive_path).name + (' FAILED' if code else ''), flush=True)
            sys.stdout.write(out)
            if code:
                failed.append(Path(archive_path).name)
    if failed:
        sys.exit('FAIL: launcher checks failed for ' + ', '.join(failed))
    print('PASS: real Initializr ZIPs across all IDEs, Java 8/17 Maven, every Maven layout, every Gradle project type '
          'and the full-stack template')
