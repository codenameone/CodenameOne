# Review findings that do not apply

Every finding a pre-submission audit or a store reviewer raised against this
app that turned out wrong, why, and what the reviewer notes
(`review-notes.txt`) say about it. Add to it whenever
a check or a rejection gets this app wrong, so the next submission answers it
up front instead of after a rejection.

A finding that was right belongs in the fix, not here. Each StoreAudit finding
listed here is also a line in `../store-audit-accepted.txt`, which the audit
reads: it stops failing the run and its reason goes into the draft review notes
the audit writes with `--checklist`.

Audit tool: `StoreAudit.java` from the Codename One agent skill
(`scripts/initializr/common/src/main/resources/skill/tools`).

| Date | Source | Finding | Why it does not apply | In reviewer notes |
|---|---|---|---|---|
| 2026-11-29 | StoreAudit | BLOCKER IAP-NO-RESTORE (`MockPurchase.java`) | `MockPurchase` simulates the purchase API for programs the user writes. Nothing is sold, no product exists in either store, products read "No charge (simulated)". Nothing to restore. | Yes: simulated purchases paragraph |
| 2026-11-29 | StoreAudit | HIGH SUB-NO-MANAGE, HIGH SUB-NO-DISCLOSURE (`MockPurchase.java`) | Same mock; no real subscription exists, so there is nothing to manage or to renew. | Yes: same paragraph |
| 2026-11-29 | StoreAudit | BLOCKER SIWA-MISSING (`DeviceRuntimeSocialMocks.java`) | Facebook and Google login are mocks with fabricated tokens; the app contacts no identity provider and has no sign-in of its own, so Apple 4.8 does not apply. | Yes: same paragraph |
| 2026-11-29 | StoreAudit | BLOCKER NO-ACCOUNT-DELETION (`DeviceRuntimeSocialMocks.java`) | The app has no accounts. Local data (projects, paired computers) is deletable in the app and by uninstalling. | Yes: same paragraph |
| 2026-11-29 | StoreAudit | NOTE PURPOSE-UNUSED x4 (camera, microphone, location, contacts) | The calls are in the programs users write, which a scan of the app's sources cannot see. Removing the descriptions would crash those programs on iOS. Photo library is declared for the same reason. | Yes: permissions paragraph, with a one-line way to trigger a prompt |
| 2026-11-29 | StoreAudit | (missing check) Guideline 2.5.2 / 4.7.2 | A gap, not a false positive: the audit had no rule for apps that run code they did not ship with. It now reports DYNAMIC-CODE (HIGH), which is accepted here with the 2.5.2 argument. | Yes: first paragraph |
| 2026-11-29 | StoreAudit | (missing feature) no way to record a false positive | Every run failed on the same five checked findings. The audit now reads `store-audit-accepted.txt`. | n/a |

## Findings that were right, and were fixed

Kept for the record, so the same mistake is recognised if it returns.

- 2026-11-29, StoreAudit `--network`: privacy URL
  (`codenameone.com/privacy-policy.html`) and support URL
  (`codenameone.com/support.html`) both answered 404. Now
  `https://www.codenameone.com/instant-privacy/` (an app-specific policy,
  `docs/website/content/instant-privacy.md`) and GitHub Discussions.
- 2026-11-29, manual: build hints copied from the screenshot-test app declared
  Health Connect permissions, an Android Auto POI category, a push messaging
  service, a placeholder license key and the test app's debug keystore. All
  removed; `android.allowBackup=false` added so pairing records stay out of
  cloud backups.
- 2026-11-29, manual: the old privacy text said "no camera, no location, no
  contacts" while the app declares those permission prompts. The policy now
  lists every one and says when it appears and where the data goes.
- 2026-12-01, manual: the replacement support link,
  `codenameone.com/discussion-forum/`, named a forum Codename One does not
  run. The policy, both listings and the store README now point at
  https://github.com/codenameone/CodenameOne/discussions/.
- 2026-12-02, manual: the app shipped the stock Codename One template icon,
  which the audit did not check. Replaced with an icon made by
  `tools/MakeIcon.java`; StoreAudit now reports DEFAULT-ICON (BLOCKER).
- 2026-12-02, manual: no screen recording for the reviewer, who cannot pair a
  computer. StoreAudit now reports REVIEW-VIDEO (HIGH) for an app that runs
  code its users write or needs hardware or a second device.
- 2026-12-02, manual: the store README told reviewers the app refuses a
  program whose source it lacks. Nothing enforced that; a push of compiled
  classes alone would run. The claim is removed until it is enforced.
- 2026-12-02, manual: purpose strings and capabilities were audited against
  the app's own sources, which cannot show what users' programs call; the
  location string used a key the builder ignores. See `store-capabilities.txt`
  and HINT-INERT / CAPABILITY-* in StoreAudit.
