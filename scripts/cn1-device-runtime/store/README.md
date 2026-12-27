# Store submission

What the app does and how to use it is in the developer guide
(`docs/developer-guide/Device-Runtime.asciidoc`); how it works is in
`../INTERNALS.asciidoc`. This directory holds only what a submission needs.

| File | What it is |
|---|---|
| `../common/cn1-metadata/` | Listing text, one file per field. `mvn cn1:metadata-push` uploads it; edit it here, not in the console. |
| `review-notes.txt` | Pasted into App Store Connect's App Review Information. |
| `review-findings.md` | Every audit or reviewer finding that did not apply, and how the notes answer it. |
| `../store-audit-accepted.txt` | The same findings, in the form StoreAudit reads. |
| `../store-capabilities.txt` | Every capability a user's program can reach, declared or simulated. StoreAudit fails on an area left undecided. |

The privacy policy is `docs/website/content/instant-privacy.md`
(<https://www.codenameone.com/instant-privacy/>). The listing, the About screen
and the review notes link to it; change it whenever the app starts using
something new.

The app is built and submitted through the Codename One build cloud, like a
customer app. Every Codename One release does it: once a tag is published to
the repository, the `instant-testflight` job of `.github/workflows/release.yml`
runs `release-testflight.py <version>`, which builds the iOS app against that
release with the release as its build number (`ios.bundleVersion`),
submits the finished build to TestFlight through the console's submit call
(the `ios.testFlight` hint alone uploads nothing), and fails unless the upload
itself succeeded -- not merely the archive. Releasing a build to testers or the
store is a human decision in App Store Connect.

The job needs these repository secrets: `CN1_INSTANT_EMAIL` and
`CN1_INSTANT_PASSWORD` (the build cloud account that owns the app; the build
token is minted per run, as the starter canary does), `CN1_INSTANT_IOS_P12_BASE64`
and `CN1_INSTANT_IOS_P12_PASSWORD` (distribution certificate), and
`CN1_INSTANT_IOS_PROVISION_BASE64` (App Store profile). Its offline tests:
`python3 -m unittest discover -s scripts/cn1-device-runtime/store`.

## Before every submission

```bash
cd scripts/cn1-device-runtime
mvn cn1:advisor -Dcn1.version=8.0-SNAPSHOT -Dcn1.plugin.version=8.0-SNAPSHOT \
    -Dadvisor.report=md -Dadvisor.out=submission-checklist.md \
    -Dadvisor.policy=../../docs/website/content/instant-privacy.md -Dadvisor.network=true \
    "-Dadvisor.urls=https://www.codenameone.com/instant-privacy/ https://github.com/codenameone/CodenameOne/discussions/"
```

The two versions are the workspace build: the release the app is pinned to has
no `cn1:advisor`. Leave them out once the pin is a release that has it.

It must report no BLOCKER and no WARNING that is not accepted. The checklist
drafts the review notes.
