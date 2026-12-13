#!/usr/bin/env python3
"""Build Codename One Instant for the App Store and upload it to TestFlight.

Run by the release workflow once a Codename One release is on the repository,
so every release ships an Instant build of the same version:

* CFBundleVersion (ios.bundleVersion) is the release version, which is unique
  per release. codename1.version stays the app's own: the build client parses
  it as a float and refuses a three-part number.
* The app is built against that release (-Dcn1.version / -Dcn1.plugin.version
  override the pom's pin), never a snapshot.
* The build cloud does not upload on ios.testFlight=true alone; a finished
  build goes to TestFlight when the console's submit is called on it
  (POST /api/v2/console/builds/<id>/submit, store APPLE, destination BETA).
  This script makes that call and waits for the submission record to read
  "submitted": an archive that built but never reached TestFlight is a failed
  release step.

Releasing a TestFlight build to testers or to the store stays a human decision
in App Store Connect.

Environment (repository secrets; nothing here is written to the log):
  CN1_INSTANT_EMAIL, CN1_INSTANT_PASSWORD   build cloud account that owns the app
  CN1_INSTANT_IOS_P12_BASE64                distribution certificate (.p12)
  CN1_INSTANT_IOS_P12_PASSWORD              its password
  CN1_INSTANT_IOS_PROVISION_BASE64          App Store provisioning profile

Sign-in, token minting and the console build list are the starter canary's
(scripts/ci/starter-canary), so the build client is authenticated the same
headless way and no long-lived build token sits in the secrets.
"""
import argparse
import base64
import json
import os
import re
import subprocess
import sys
import tempfile
import time
from pathlib import Path

HERE = Path(__file__).resolve().parent
APP = HERE.parent
REPO = APP.parent.parent
sys.path.insert(0, str(REPO / "scripts" / "ci" / "starter-canary"))
import starter_canary as cloud  # noqa: E402

# Maven and everything it resolves run without these: the certificate and its
# password reach the build only through the stamped settings file.
cloud.SENSITIVE_ENV = cloud.SENSITIVE_ENV + (
    "CN1_INSTANT_EMAIL", "CN1_INSTANT_PASSWORD", "CN1_INSTANT_IOS_P12_BASE64",
    "CN1_INSTANT_IOS_P12_PASSWORD", "CN1_INSTANT_IOS_PROVISION_BASE64")

SETTINGS = APP / "common" / "codenameone_settings.properties"
APP_NAME = "Codename One Instant"
# The upload job SubmissionService enqueues is a build of its own, named so.
UPLOAD_PREFIX = "App Store upload:"
VERSION = re.compile(r"^\d+\.\d+\.\d+$")
# With LAUNCH_TIMEOUT for the submit these stay inside the job's 200 minutes,
# so a slow build fails here with a message rather than by GitHub killing it.
BUILD_TIMEOUT = 90 * 60
UPLOAD_TIMEOUT = 40 * 60


class ReleaseFailure(RuntimeError):
    pass


def log(message):
    print(f"[instant-testflight] {message}", flush=True)


def stamp(text, values):
    """Set each key of a .properties text, replacing its line or appending one.

    Only whole keys match: codename1.ios.certificate must not also rewrite
    codename1.ios.certificatePassword.
    """
    for key, value in values.items():
        line = f"{key}={value}"
        pattern = re.compile(r"^" + re.escape(key) + r"=.*$", re.M)
        if pattern.search(text):
            text = pattern.sub(lambda _m: line, text)
        else:
            text = text.rstrip("\n") + "\n" + line + "\n"
    return text


def release_settings(version, p12, p12_password, provision):
    # The release goes in ios.bundleVersion (CFBundleVersion), which takes a
    # three-part number. codename1.version is left as the app's own: the build
    # client parses it as a float, so "7.0.289" fails before anything is sent.
    return {
        "codename1.arg.ios.bundleVersion": version,
        "codename1.arg.ios.testFlight": "true",
        "codename1.ios.release.certificate": str(p12),
        "codename1.ios.release.certificatePassword": p12_password,
        "codename1.ios.release.provision": str(provision),
        "codename1.ios.certificate": str(p12),
        "codename1.ios.certificatePassword": p12_password,
        "codename1.ios.provision": str(provision),
    }


def require(name):
    value = os.environ.get(name, "").strip()
    if not value:
        raise ReleaseFailure(f"{name} is not set; Instant cannot be built for TestFlight.")
    return value


# cn1:set-user-token writes the build client's login into the java Preferences
# node below, the same one a developer's own login lives in. Run by hand, the
# script must hand that login back: it once left a developer's machine signed in
# as the release account. Export and import keep every key (token, user,
# tokenLoginKey, tokenAt) without this script reading any of them.
LOGIN_NODE = "/com/codename1/ui"
LOGIN_KEYS = ("token", "user", "tokenLoginKey", "tokenAt")
PREFS_TOOL = """
import java.io.*;
import java.util.prefs.Preferences;
public class LoginPrefs {
    public static void main(String[] a) throws Exception {
        Preferences p = Preferences.userRoot().node("%s");
        if (a[0].equals("save")) {
            try (OutputStream out = new FileOutputStream(a[1])) { p.exportNode(out); }
        } else {
            for (String k : new String[] {%s}) { p.remove(k); }
            try (InputStream in = new FileInputStream(a[1])) { Preferences.importPreferences(in); }
            p.flush();
        }
    }
}
""" % (LOGIN_NODE, ", ".join('"%s"' % k for k in LOGIN_KEYS))


def login_prefs(action, workdir):
    """Save or restore the build client's login (see LOGIN_NODE)."""
    tool = Path(workdir) / "LoginPrefs.java"
    if not tool.exists():
        tool.write_text(PREFS_TOOL, encoding="utf-8")
    java = str(Path(os.environ["JAVA_HOME"]) / "bin" / "java") if os.environ.get("JAVA_HOME") else "java"
    out = subprocess.run([java, str(tool), action, str(Path(workdir) / "login.xml")],
                         capture_output=True, text=True)
    if out.returncode != 0:
        raise ReleaseFailure(f"could not {action} the build client's login: {out.stderr.strip()[:300]}")


def is_upload(build):
    return (build.get("name") or "").startswith(UPLOAD_PREFIX)


def await_build(opener, base, known, want_upload, timeout, interval=30):
    """The newest build this run caused, of the requested kind, once terminal.

    The console list carries no app version, so "this run's" means "an Instant
    build that did not exist before we submitted". Releases are serialized by
    the workflow's concurrency group; a hand-made Instant build on the same
    account during the release window could still be mistaken for ours.
    """
    deadline = time.time() + timeout
    seen = None
    while time.time() < deadline:
        fresh = [b for b in cloud.list_builds(opener, base)
                 if b.get("id") not in known and is_upload(b) == want_upload
                 # A queued or running build can list with no name yet.
                 and (APP_NAME in (b.get("name") or "")
                      or (not b.get("name") and b.get("platform") == "ios"))]
        if fresh:
            fresh.sort(key=lambda b: b.get("submittedAt") or 0)
            seen = fresh[-1]
            if (seen.get("status") or "").lower() in cloud.TERMINAL:
                return seen
        time.sleep(interval)
    kind = "TestFlight upload" if want_upload else "iOS build"
    if seen is None:
        raise ReleaseFailure(f"no {kind} of {APP_NAME} appeared within {timeout}s")
    raise ReleaseFailure(f"the {kind} {seen.get('id')} was still "
                         f"'{seen.get('status')}' after {timeout}s")


def submit_to_testflight(opener, base, build_id):
    """Ask the build cloud to upload a finished build to TestFlight.

    The ios.testFlight hint does nothing on the build cloud: it uploads a build
    only when the console's "submit" is used on it (or, for an Enterprise
    account, from a zero-touch config). This is that call.
    """
    body = json.dumps({"store": "APPLE", "destination": "BETA",
                       "releaseNotes": "", "applePlatform": "ios"}).encode()
    status, reply, _, _ = cloud.fetch(
        opener, f"{base}/api/v2/console/builds/{build_id}/submit", data=body,
        headers={"Content-Type": "application/json", "Accept": "application/json"})
    if status not in (200, 201, 202):
        raise ReleaseFailure(f"submitting build {build_id} to TestFlight returned HTTP {status}: "
                             f"{reply[:300].decode('utf-8', 'replace')}")
    return json.loads(reply)["id"]


def await_submission(opener, base, submission_id, timeout, interval=30):
    """The submission record once it leaves "pending"."""
    deadline = time.time() + timeout
    record = None
    while time.time() < deadline:
        status, reply, _, _ = cloud.fetch(opener, f"{base}/api/v2/console/submissions",
                                          headers={"Accept": "application/json"})
        if status == 200:
            for r in json.loads(reply).get("submissions") or []:
                if r.get("id") == submission_id:
                    record = r
            if record and (record.get("status") or "").lower() != "pending":
                return record
        time.sleep(interval)
    raise ReleaseFailure(f"the TestFlight submission {submission_id} was still "
                         f"'{record and record.get('status')}' after {timeout}s")


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("version", help="the Codename One release, e.g. 7.0.290")
    parser.add_argument("--base", default="https://cloud.codenameone.com")
    args = parser.parse_args()
    version = args.version.strip()
    if not VERSION.match(version):
        raise ReleaseFailure(f"'{version}' is not a release version (x.y.z); "
                             "App Store versions and build numbers must be numeric")

    email = require("CN1_INSTANT_EMAIL")
    password = require("CN1_INSTANT_PASSWORD")
    p12_data = base64.b64decode(require("CN1_INSTANT_IOS_P12_BASE64"))
    p12_password = require("CN1_INSTANT_IOS_P12_PASSWORD")
    provision_data = base64.b64decode(require("CN1_INSTANT_IOS_PROVISION_BASE64"))
    secrets = (email, password, p12_password)
    base = args.base.rstrip("/")

    original = SETTINGS.read_text(encoding="utf-8")
    with tempfile.TemporaryDirectory(prefix="instant-signing-") as tmp:
        p12 = Path(tmp) / "distribution.p12"
        provision = Path(tmp) / "appstore.mobileprovision"
        p12.write_bytes(p12_data)
        provision.write_bytes(provision_data)
        os.chmod(p12, 0o600)
        login_prefs("save", tmp)
        try:
            SETTINGS.write_text(stamp(original, release_settings(
                version, p12, p12_password, provision)), encoding="utf-8")

            opener, _ = cloud.build_opener()
            log(f"signing in to {base}")
            cloud.login(opener, base, email, password)
            token = cloud.mint_build_token(opener, base)
            mvn = str(APP / "mvnw")
            # set-user-token needs no project, but Maven still reads the pom in its
            # working directory. The root pom's javase profile is active by default
            # and names a javase module this app does not have, so running it at
            # APP failed the 7.0.289 release before anything was built. The common
            # module's pom lists no modules; mvnw still finds .mvn by walking up.
            cloud.seed_token(APP / "common", mvn, email, token, version)
            known = {b.get("id") for b in cloud.list_builds(opener, base)}

            log(f"submitting the App Store build of {APP_NAME} {version}")
            cloud.run([mvn, "-B", "package", "-DskipTests", "-Dopen=false",
                       f"-Dcn1.version={version}", f"-Dcn1.plugin.version={version}",
                       "-Dcodename1.platform=ios",
                       "-Dcodename1.buildTarget=ios-device-release"],
                      cwd=APP, what="mvn package (ios-device-release)",
                      timeout=cloud.LAUNCH_TIMEOUT, secrets=secrets + (token,))
        finally:
            # The runner is discarded, but the stamped file holds the
            # certificate password: never leave it behind for a later step.
            SETTINGS.write_text(original, encoding="utf-8")
            # The build is on the cloud by now; nothing below needs the build
            # client, so the developer's own login goes back at once.
            login_prefs("restore", tmp)

    build = await_build(opener, base, known, False, BUILD_TIMEOUT)
    if (build.get("status") or "").lower() != "success":
        raise ReleaseFailure(f"the iOS build {build.get('id')} finished as "
                             f"'{build.get('status')}': {build.get('message') or 'no message'}")
    log(f"iOS build {build.get('id')} succeeded; submitting it to TestFlight")

    submission = submit_to_testflight(opener, base, build.get("id"))
    record = await_submission(opener, base, submission, UPLOAD_TIMEOUT)
    if (record.get("status") or "").lower() != "submitted":
        raise ReleaseFailure(f"the TestFlight submission {submission} finished as "
                             f"'{record.get('status')}': {record.get('errorMessage') or 'no message'}")
    log(f"{APP_NAME} {version} is on TestFlight (submission {submission})")

if __name__ == "__main__":
    try:
        main()
    except (ReleaseFailure, cloud.CanaryFailure) as failure:
        print(f"[instant-testflight] FAIL: {failure}", file=sys.stderr, flush=True)
        sys.exit(1)
