#!/usr/bin/env python3
"""Build Codename One Instant for the App Store and upload it to TestFlight.

Run by the release workflow once a Codename One release is on the repository,
so every release ships an Instant build of the same version:

* CFBundleShortVersionString (codename1.version) is the release version.
  CFBundleVersion (ios.bundleVersion) is the workflow run attempt: App Store
  Connect needs a build number unique only within one version, and a re-run of
  the same tag (after an upload that timed out, or an expired profile) must
  still be accepted -- reusing the version as the build number made every
  re-run a refused duplicate. This replaces hand-bumping it per upload.
* The app is built against that release (-Dcn1.version / -Dcn1.plugin.version
  override the pom's pin), never a snapshot.
* The cloud build uploads it because the settings carry ios.testFlight=true.
  The server records the upload as a build of its own, "App Store upload:
  <app>", whose artifact is __submission_ok__ only when App Store Connect
  accepted it. This script waits for that, not just for the archive: an
  archive that built but never reached TestFlight is a failed release step.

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
import os
import re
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


def release_settings(version, build, p12, p12_password, provision):
    return {
        "codename1.version": version,
        "codename1.arg.ios.bundleVersion": str(build),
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
                 and APP_NAME in (b.get("name") or "")]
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


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("version", help="the Codename One release, e.g. 7.0.290")
    parser.add_argument("--build-number", type=int,
                        default=int(os.environ.get("GITHUB_RUN_ATTEMPT", "1") or "1"),
                        help="CFBundleVersion; the run attempt by default")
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
        try:
            SETTINGS.write_text(stamp(original, release_settings(
                version, args.build_number, p12, p12_password, provision)), encoding="utf-8")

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

    build = await_build(opener, base, known, False, BUILD_TIMEOUT)
    if (build.get("status") or "").lower() != "success":
        raise ReleaseFailure(f"the iOS build {build.get('id')} finished as "
                             f"'{build.get('status')}': {build.get('message') or 'no message'}")
    log(f"iOS build {build.get('id')} succeeded; waiting for the TestFlight upload")

    upload = await_build(opener, base, known, True, UPLOAD_TIMEOUT)
    files = {a.get("file") for a in upload.get("artifacts") or []}
    if (upload.get("status") or "").lower() != "success" or "__submission_ok__" not in files:
        raise ReleaseFailure(f"the TestFlight upload {upload.get('id')} finished as "
                             f"'{upload.get('status')}': {upload.get('message') or 'no message'}")
    log(f"{APP_NAME} {version} is on TestFlight (upload {upload.get('id')})")


if __name__ == "__main__":
    try:
        main()
    except (ReleaseFailure, cloud.CanaryFailure) as failure:
        print(f"[instant-testflight] FAIL: {failure}", file=sys.stderr, flush=True)
        sys.exit(1)
