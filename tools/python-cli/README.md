# Codename One for Python

Write a mobile, desktop or web app in Python, and build it for iOS, Android,
macOS, Windows, Linux and the browser with Codename One.

```bash
pip install codenameone
cn1 new myapp
cd myapp
cn1 run                 # the simulator
cn1 build android       # an Android build, on the Codename One build server
cn1 build ios --local   # an Xcode project, on this Mac
```

A project is plain Python: `pyproject.toml`, your modules in `src/`, an
optional `css/theme.css` (reloaded live by `cn1 run`), `java/` for Java your
Python imports, `assets/` and `icon.png`. The first build downloads a JDK
(Eclipse Temurin 25) and Gradle into `~/.codenameone/python`; nothing is
installed system-wide, and `JAVA_HOME` is never read or changed.

Your Python is compiled ahead of time, to Java and then to native code on
each platform, and calls the Codename One API directly:

```python
from java.com.codename1.ui import Form, Button
```

## Commands

| Command | Does |
|---|---|
| `cn1 new NAME [--kind app/server/cli]` | creates a project |
| `cn1 run [--debug]` | runs the app in the simulator, or a server or command on the JVM |
| `cn1 build TARGET [--local] [--release]` | an app for `android`, `ios`, `web`, `mac`, `windows`, `linux` |
| `cn1 build` | a server or command as a native executable in `dist/` |
| `cn1 device --board B --host H` | an app on an embedded Linux board |
| `cn1 install` | downloads the PyPI packages in `[project] dependencies` |
| `cn1 css` | compiles the theme |
| `cn1 upgrade` | updates the JDK to its current build |
| `cn1 doctor` | shows what `cn1` uses |
| `cn1 gradle TASK...` | runs a task of the generated Gradle build |

## `pyproject.toml`

```toml
[project]
name = "myapp"
version = "1.0"
dependencies = ["python-dateutil"]

[tool.codenameone]
package = "com.example.myapp"   # the app id's Java package
display-name = "My App"
main = "main"                   # the module run at start, in src/
# version = "8.0.1"             # the Codename One release, defaults to this package's

[tool.codenameone.hints]        # build hints, without codename1.arg.
"ios.newStorageLocation" = true

[tool.codenameone.settings]     # any other codenameone_settings.properties key
"codename1.ios.certificate" = "/path/to/cert.p12"
```

## Environment

- `CN1_JAVA_HOME`: a JDK 17 or newer to use in place of the downloaded one.
- `CN1_HOME`: where downloads are kept, `~/.codenameone/python` by default.
- `CN1_REPOSITORY`: a Maven repository searched first, for a locally built
  Codename One.
