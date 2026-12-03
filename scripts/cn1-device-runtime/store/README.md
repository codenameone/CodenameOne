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
customer app, with the organization's stored signing credentials. Releasing a
build is a human decision in App Store Connect.

## Before every submission

```bash
java <skill>/tools/StoreAudit.java scripts/cn1-device-runtime \
    --policy docs/website/content/instant-privacy.md --network \
    --url https://www.codenameone.com/instant-privacy/ \
    --url https://github.com/codenameone/CodenameOne/discussions/
```

It must report no BLOCKER and no HIGH that is not accepted. Its `--checklist`
output drafts the review notes.
