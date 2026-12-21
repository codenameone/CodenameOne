# Store Listing Copy

How to write the text of an App Store and Google Play listing so people find the
app and install it. The files live in `cn1-metadata/<store>/<locale>/` (create
them with `mvn cn1:metadata-init`); `tools/ListingCopy.java` checks them. Part of
the flow in `store-launch.md`.

## Where each field shows and what it is for

| File | App Store | Google Play | Searched? |
|---|---|---|---|
| `name.txt` | App name, 30 | Title, 30 | Both: the strongest signal |
| `subtitle.txt` | Subtitle, 30 | Short description, 80 | Apple: yes. Play: yes |
| `keywords.txt` | Keyword field, 100 bytes, hidden | (not used) | Apple only |
| `promotional_text.txt` | Above the description, 170, changeable without a release | (not used) | No |
| `description.txt` | Description, 4000 | Full description, 4000 | Apple: no. Play: yes |
| `whats_new.txt` | What's New, 4000 | Release notes, 500 | No |

The limits are characters, except Apple's keywords, which are bytes (an accented
letter counts 2, a Hebrew or CJK letter 2 or 3).

## Name

`Brand: main keyword` or `Brand - main keyword`, main keyword first after the
brand, when the brand alone says nothing yet: "Wayline: Ride Booking". An
established brand can stand alone. Never "best", "#1", "free", "top", a price,
emoji or capitals for emphasis; Google Play's metadata policy forbids them and
Apple rejects them. Keep it under 30 even where the store allows more; it
truncates under the icon.

## Subtitle / short description

The benefit in plain words, with the second most important keyword:
"Rides at a fair, upfront price". It must not repeat the name. On Play, the
short description is the line under the screenshots: write it as a sentence.

## Apple keywords (100 bytes)

- Comma separated, **no spaces**: `taxi,cab,carpool,airport,commute`.
- **Do not repeat words from the name or subtitle**. Apple already indexes
  them, so a repeat spends bytes for nothing. `ListingCopy` lists repeats.
- Singular only; Apple matches plurals. No competitor or brand names you do
  not own (rejection, and a trademark complaint).
- Fill the 100 bytes. Prefer specific words people type ("airport ride") over
  broad ones you cannot rank for ("travel").
- Where keywords come from: the words users use in the app's own reviews and
  support mail, the user's view of how people describe the problem, and what
  the store's search suggests as you type. You have no search-volume data;
  say so instead of pretending, and let the user choose between candidates.

## Description

- **The first 170 characters** show before "more": restate the promise and the
  top reason to install. Most readers stop there.
- Then 3 to 6 short sections or bullet lines, one per thing the app does,
  each starting with a benefit. Then trust: privacy stance, offline support,
  accessibility, languages. End with a one-line call to action.
- Play indexes the full description: use the main keywords naturally 2 or 3
  times. More reads as keyword stuffing and Google demotes or rejects it
  (`ListingCopy` flags a word that dominates).
- Plain text. Play renders a little HTML; the App Store renders none. Line
  breaks and `•` bullets work on both.
- No claims you cannot back ("fastest", "most secure"), no prices (they change
  and differ per country), no other platforms ("also on Android" in the App
  Store listing is a rejection), no reviews or ratings quoted.

## What's new

Real changes, newest first, user-visible effects only: "Book rides for a
friend", not "refactored the booking service". Keep a running
`whats_new.txt` per release; Play caps it at 500.

## Promotional text (Apple)

Seasonal or current: an event, a new feature, a sale. It can change any time
without a new version, so keep the evergreen pitch in the description.

## Localization

- Only list locales the app itself speaks (its l10n bundles).
- **Transcreate, do not translate**: keep the meaning and the benefit, use
  the words a native speaker would search for. The keywords per locale are
  their own research, not a translation of the English list.
- Re-check every limit after translating; German and Finnish run 30% longer,
  and Apple's keyword budget is bytes.
- Captions in the screenshots (the storyboard) and the listing text must say
  the same thing in each language.
- A right-to-left locale (Hebrew, Arabic) needs RTL screenshots captured from the
  app running in that language, not the English screens with a translated caption.

## Check and hand back

```bash
java tools/ListingCopy.java
java tools/ListingCopy.java --report     # just the per-field budget bars, for the user
```

Show the user every field per locale with its character count, fix all ERRORs,
and explain any WARN you leave.

## Track ranks and act on them

Copy is a guess until you see where it ranks. The build cloud searches each store once a day
for every term the app tracks and records the app's position and the top results. The app must
be enrolled in analytics. The developer's plan sets how many keywords and competitors an app
tracks, whether reviews are read, and how much history is kept (the pricing page lists them). A
402 answer names the limit: tell the user, do not retry. Ranks come from public store search, so treat them as approximate.

1. **Track** the 5-10 terms a user would type, not the brand:
   `mvn cn1:aso-track -Dterms="habit tracker,streaks" -Dstore=apple -Dcountry=us`, and
   `-Dcompetitors=<App Store id or Play package>` for the apps you compete with. From the
   `codenameone-cloud` MCP server this is `POST /api/v2/aso/apps/{appId}/keywords`
   (`cloud-agent.md`, "After release").
2. **Wait** a week or two: one day's rank is noise.
3. **Read** `mvn cn1:aso-report` (it writes `target/cn1-aso/insights.json`), or
   `GET .../insights`. Opportunities are terms close to the first page, or in demand with weak
   top results. Falling terms, terms whose demand rose or fell (`demandRising`,
   `demandFalling`), competitor listing changes and the effect of the last push are there too.
   Popularity is an estimate from 0 to 100 (how many apps answer the term); say so to the user.
   A report looks like this:

   ```
   [INFO] ASO for com.example.habits, last 30 days, 2 keyword(s) tracked
   [INFO] Moved up:
   [INFO]   habit tracker (apple/us): #2 (up 26)
   [INFO] Demand rising (estimated popularity, 0-100):
   [INFO]   habit tracker (apple/us): 55 (+15)
   ```

   and one keyword in `insights.json` (and in `GET .../keywords`, which adds every day's point):

   ```json
   {"term": "habit tracker", "store": "apple", "country": "us", "rank": 2, "change": 26,
    "difficulty": 42, "popularity": 55, "demandChange": 15,
    "history": [{"day": 20807, "rank": 2, "difficulty": 42, "popularity": 55}]}
   ```

   `rank` is absent when the app is outside the results read; a day with no point is a day the
   store could not be read. Neither is a fall in rank.
4. **Propose** with `java tools/AsoAdvisor.java`. It prints, per store, which words of the
   target terms (opportunities, falling terms, rising demand) the listing does not index yet. With `--write` it refits the Apple keyword field (dropping words
   the name or subtitle already index). Words for a name, subtitle or description are prose: it
   lists them and you write them, following the sections above.
   It also reads the store funnel when the plan includes it and names each store's biggest leak.
   Fix the stage that leaks, not the one you like editing: a leak at impressions is the words; a
   leak from product page view to download is the first two or three screenshots and their
   captions (`store/storyboard.json`, see `store-launch.md`), the subtitle and the first lines of
   the description; a leak after the download (first open, day 1/7/30 retention, a goal) is not a
   listing problem, so change the app's first run or the reason to come back instead.
5. **Check and push:** `java tools/ListingCopy.java`, show the user the diff, then
   `mvn cn1:metadata-push` with the next release. Change one field at a time, so the next
   report can say what moved it. The report's before/after comparison is not a controlled
   experiment.
