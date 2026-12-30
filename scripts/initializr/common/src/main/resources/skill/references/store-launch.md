# Store Launch: Screenshots, Promo Art and the Listing

Use this when the user asks to "prepare the store listing", "make store
screenshots", "make promo images", "write the App Store description" or "get
this ready for the stores". It takes a working app to a complete, validated
listing in `cn1-metadata/`. `mvn cn1:metadata-push` then sends it, and the
build cloud applies it to App Store Connect and Google Play at the next
submission. Publishing needs no Mac and no Apple or Google API key on this machine.

Every tool here is deterministic: the same inputs give the same pixels. You
supply the judgement, the tools do the rendering, and you improve the set by
changing one input at a time and looking at the result. Never hand back an
image you have not opened and looked at.

| Step | Tool | Output |
|---|---|---|
| Facts | you, the user, `StoreAudit.java` | `store/brief.md` |
| Storyboard | you, then **user approval** | `store/storyboard.json` |
| Capture | `cn1:agent -Dcn1.agent.locale=<tag>` + `Sim.java` (simulator, hidden) | `store/shots/<locale>/*.png` |
| Compose | `PromoImage.java storyboard` | `cn1-metadata/<store>/<locale>/screenshots/...` |
| Review | contact sheet + search preview, then **user approval** | `store/previews/*.png` |
| Copy | you + `aso-copy.md`, then `ListingCopy.java`, then **user approval** | `cn1-metadata/<store>/<locale>/*.txt` |
| Pages | `templates/store-pages/` | privacy, support, account deletion |
| Gate | `StoreAudit.java --checklist`, `ListingCopy.java` | zero errors |
| Push | `mvn cn1:metadata-push` (Gradle: `./gradlew cn1MetadataPush`) | only after the user types an explicit yes |
| Ship | cloud release build, then Beta submission (BuildCloud MCP or console) | the listing applied to the new version; production only on an explicit yes |

Keep `store/` (brief, storyboard, captures, previews) in git next to
`cn1-metadata/`, so the next release changes one screen and re-renders the rest.

## 1. Facts first

Collect these before drawing anything; ask for what you cannot read from the project:

- App name, one-sentence promise ("what does a user get?"), audience.
- The 3 to 5 things a new user does first. These become the slides.
- Brand colours: read `common/src/main/css/theme.css` (the primary and
  accent constants). Use them; do not invent a palette.
- Locales: the `*.properties` bundles under `common/src/main/l10n` (or
  `src/main/l10n`) are the languages the app speaks. List only those as
  listing locales. A listing in a language the app does not speak earns
  1-star reviews.
- Stores and devices: phone only, or tablet too (does the app adapt? see
  `mobile-adaptability.md`)? Foldable-aware (`Form` fold semantics)? Then a
  foldable slide is worth showing.
- `java tools/StoreAudit.java` prints `Uses: camera, location, ...`. That list
  feeds the privacy page in step 7.

Optional competitor look: if the user names 2 or 3 competing apps, read their
public store pages and note what each one's first three captions promise.
Your storyboard should promise something different, not the same thing louder.
Do not scrape store search or keyword data; the stores' terms forbid it.

Write it down in `store/brief.md` (a dozen lines).

## 2. Storyboard

A buyer decides from the first three images, seen small in a search result.
Order the slides **problem -> outcome**: the first image is the main reason
to install, not a splash screen and not a login form.

Rules that hold across categories:

- **One idea per slide.** One caption of **2 to 5 words**, with **one
  highlighted word** (`Book a *ride* in seconds`). A second, smaller line
  (`subcaption`) is optional and should rarely be used.
- **Captions are benefits, not features.** "Know the *price* first" beats
  "Fare estimation screen".
- **Every slide shows a real screen of the app**, with realistic demo data:
  names, prices and photos a real user would have. No lorem ipsum, no
  "Test User", no empty lists, no debug overlays, no simulator chrome.
- 5 to 8 slides. Apple takes 10 per device class, Play 8 phone images (at least 2).
- Vary the layout across the set, but keep one angle family: all tilts
  lean the same way except a deliberate pair.
- Slide 1 usually works best as `bleed` or `tilt`. Use a `duo` or `hero`
  slide for "it also does X", and `fold-half` or `fold-pair` only when the
  app really adapts to a foldable.

Write `store/storyboard.json` (format below) and **show it to the user as a
table** (slide, screen, caption, layout). Do not capture or render a full set
before they approve it. Changing a caption later costs one re-render;
changing the story costs everything.

## 3. Capture real screens

Run the simulator hidden in the skin you will frame with, so captures are
pixel-exact for it (see `promo-videos-and-skins.md`, section 1):

```bash
CN1_SIMULATOR_SKIN=$PWD/store/skins/iphone.skin ./mvnw cn1:agent -Dcn1.agent.hidden=true &
java tools/Sim.java wait && java tools/Sim.java freeze
java tools/Sim.java tap "Where to?" && java tools/Sim.java settle
java tools/Sim.java screenshot store/shots/en-US/ride-quote.png
```

- `java tools/PromoImage.java skin-info <file.skin>` prints the capture size
  that fits a skin exactly. A capture of a different shape is cropped (with a
  warning), never stretched; re-capture rather than accept a crop that cuts content.
- Make the skins you need with `tools/SkinTool.java`: an iPhone-class phone
  for the App Store set, a Pixel-class phone for Play, a tablet if the app
  adapts, a foldable (`devices --foldable`) for a fold slide. The simulator
  keeps downloaded skins in `~/.codenameone`; `PromoImage` looks there too.
- **Per locale**: run the simulator in each language with `-Dcn1.agent.locale`
  and capture the same screens into `store/shots/<locale>/`. The run also starts
  with **empty app storage**, as on a fresh install: the app shows its first-run
  screens, no account is left signed in, and a language the app remembered from
  its own settings cannot override the one asked for. The simulator's storage
  (`~/.cn1`, shared by every app and every simulator on the machine) is not
  moved or changed; the run gets a directory of its own, deleted when it ends.
  Stop one language's run before starting the next:

  ```bash
  CN1_SIMULATOR_SKIN=$PWD/store/skins/iphone.skin \
      ./mvnw cn1:agent -Dcn1.agent.hidden=true -Dcn1.agent.locale=he > store/agent-he.log 2>&1 &
  java tools/Sim.java wait
  java tools/Sim.java screenshot store/shots/he/welcome.png
  ```

  `-Dcn1.agent.freshStorage=false` keeps the developer's storage for a run that
  needs data already in it (a signed-in demo account). The language is a tag
  such as `he`, `he_IL` or `pt-BR`. Paths in the storyboard use `{locale}`; a missing localized
  capture falls back to `default/` with a note. A slide whose screen exists in
  only some languages takes `"locales": ["he"]` and is left out of the others.
- **Match the frame to the capture**: a capture taken with no notch or camera
  hole must go in a skin made with `--cutout none`, or the cutout sits on the
  screen's title. Look at one composed image before rendering the set.
- **Action images**: a screen mid-interaction sells motion. Freeze the clock,
  tap, `advance 120` to land on the frame where the ripple, the sheet sliding
  up or the fold animation reads best, then `screenshot`. For a foldable, `fold
  half` then `screenshot` captures the posture the app really draws.
- Seed demo data the way the app's own demo or screenshot tests do. Check
  every capture for personal data before it leaves the machine.

## 4. Compose

```bash
java tools/PromoImage.java storyboard store/storyboard.json
```

It writes every slide x locale x target into `cn1-metadata/<store>/<locale>/
screenshots/<type>/<n>.png` at the store's exact size, opaque, plus
`store/previews/<locale>-<type>-sheet.png` (contact sheet) and
`-search.png` (the first three at search-result size). It warns about long
captions, a missing highlight, captions unreadable at search size, screens too
small in the frame, and captures that had to be cropped.

One-off images and experiments use `compose` with the same knobs as flags:

```bash
java tools/PromoImage.java compose --screen store/shots/en-US/home.png --skin iPhoneX.skin \
  --layout tilt --caption "Book a *ride* in seconds" --bg 0b1f4d,1f5eff --accent ffd23f \
  --size apple-iphone --out /tmp/try.png
java tools/PromoImage.java layouts     # single bleed tilt perspective duo fan hero fold-half fold-pair screen
java tools/PromoImage.java sizes       # store slots and their exact pixel sizes
```

### storyboard.json

```json
{
  "app": "Wayline",
  "metadata": "../cn1-metadata",
  "previews": "previews",
  "style": { "bg": ["0b1f4d", "1f5eff"], "accent": "ffd23f", "skin": "skins/phone.skin",
             "panorama": true, "font": "../common/src/main/css/fonts/Inter-Bold.ttf" },
  "locales": { "en-US": {}, "he": { "bg": ["1f5eff", "0b1f4d"] } },
  "targets": [
    { "size": "apple-iphone", "skin": "skins/iphone.skin" },
    { "size": "google-phone", "skin": "skins/pixel.skin" },
    { "size": "apple-ipad", "skin": "skins/ipad.skin", "screenKey": "tabletScreen", "layout": "single" }
  ],
  "slides": [
    { "screen": "shots/{locale}/home.png", "tabletScreen": "shots/{locale}/home-tablet.png",
      "layout": "bleed",
      "caption": { "en-US": "Book a *ride* in seconds", "he": "..." } },
    { "screens": ["shots/{locale}/quote.png", "shots/{locale}/wallet.png"], "layout": "duo",
      "caption": { "en-US": "Know the *price* first", "he": "..." } }
  ],
  "featureGraphic": { "icon": "../common/icon.png",
                      "tagline": { "en-US": "Rides you can count on", "he": "..." },
                      "screen": "shots/{locale}/home.png" }
}
```

Paths are relative to the storyboard. `style` applies everywhere, a locale's
object overrides it for that language, and a target's `override` object
overrides it for one store slot. A target's `skin` and `layout` replace the
slide's for that slot, and `screenKey` picks another capture field of each
slide (a tablet capture for the iPad set). `panorama: true` draws one
background across the whole set, so the images read as one strip when scrolled.
A slide's `only` (a list of size names, such as `["google-phone"]`) puts it in
those slots alone, so a tablet set can tell a different story from the phone
set, and a foldable slide stays out of the App Store set. The size names
include `apple-ipad-landscape` and `google-tablet-10-landscape` for tablet apps
that run sideways. `--locale he` or `--only 3` re-renders part of the set.

Devices get a modern frame by default, drawn around the skin's screen: a thin
bezel, a metal rim, side keys, and an island (iOS skins) or a punch hole
(Android). `"frame": "skin"` in `style` uses the skin's own frame image instead;
foldables always do. `"texture"` adds a subtle overlay on the gradient
(`grain`, `dots`, `lines`, `grid`, `waves`) and `"textureOpacity"` its strength
(about 0.07 by default). A texture makes a full-size image feel finished; pick
one that suits the brand (`grain` for most, `waves` for maps and travel, `dots`
or `grid` for tools) and keep it faint.

## 5. Review and improve the images

Open the contact sheet and the search preview yourself before showing
anything. Then run this checklist. Each failure has a knob; change one, re-render
with `--only N`, compare, and repeat. Combine the best result for each slide
into the final set.

| Check | Knob to turn |
|---|---|
| Caption readable in `-search.png` (the tool warns under ~9 px) | fewer words; a shorter synonym; `layout` with less device so text can grow |
| One idea per slide, the highlighted word is the benefit | rewrite the caption; move the `*...*` |
| The screen, not the bezel, dominates (the screen should fill most of the device area; the tool warns under 18% of the image) | `bleed` instead of `single`; fewer devices; a larger `--angle` only if it helps |
| First three slides tell the main story without the rest | reorder `slides` |
| Angles consistent across the set | same sign of `angle`; reserve the opposite for a `duo` pair |
| Caption contrast (aim for 4.5:1 or better against the background behind it) | `fg`, `accent`, or a darker or lighter `bg` pair |
| Nothing important cropped by the frame or the far edge (`bleed`) | re-capture at the skin's exact size; `single` instead of `bleed` for that slide |
| Background looks flat or cheap at full size | `texture` (`grain` first); a darker `bg` pair; `glow` |
| Background texture competes with the caption | lower `textureOpacity`, or a quieter texture |
| Status bar shows real-looking time and full battery, no debug toasts | re-capture after `freeze`; hide debug UI |
| RTL locales read right to left, layout mirrored | it is automatic for RTL captions; check the capture itself is the RTL build |
| Real, plausible data on every screen | seed better demo data and re-capture |
| The set works in dark mode too, if the app has one | a dark-mode slide is a strong "also" slide |

Then show the user the contact sheets (one per locale and device class) and
the feature graphic. **Wait for approval.**

Distorting for effect is fine; misrepresenting is not. Do not paint UI the app
does not have, and do not show a platform's frame on the other store (no
iPhone in the Play set). Apple rejects images that show another platform's device.

## 6. Feature graphic (Google Play) and icon

The `featureGraphic` entry renders the required 1024x500 Play banner into
`cn1-metadata/google/<locale>/screenshots/featureGraphic/1.png`. Play crops
its edges on some surfaces and draws a play button in the centre when the
listing has a promo video, so keep the name and tagline clear of the middle
third. One-off:

```bash
java tools/PromoImage.java feature-graphic --name Wayline --tagline "Rides you can count on" \
  --icon common/icon.png --screen store/shots/en-US/home.png --skin skins/pixel.skin --out fg.png
```

The icon must be the app's own. PromoImage refuses the stock Codename One
template icon, the one `StoreAudit` blocks as `DEFAULT-ICON`; make one first
with `tools/MakeIcon.java` (see `tools/README.md`) and get the user's approval.

## 7. Listing copy

Write the text with `references/aso-copy.md`, straight into the
`cn1-metadata/<store>/<locale>/*.txt` files (`mvn cn1:metadata-init` creates
the template). Then:

```bash
java tools/ListingCopy.java            # limits, keyword waste, policy words, URLs, image sizes
```

Fix every ERROR, fix or justify every WARN, and show the user the text per
locale. **Wait for approval.**

## 8. Required pages

Both stores need a privacy policy URL. The App Store needs a support URL.
Google Play needs an account-deletion URL when the app has accounts.
`templates/store-pages/` has plain HTML for all three. Fill the
placeholders from the brief and `StoreAudit`'s `Uses:` line (every data
category the app touches must be named), host them (GitHub Pages, or the app's
backend, see `deployment.md`), and write the URLs into `support_url.txt`,
`privacy_url.txt` and `marketing_url.txt`. The templates are a starting point,
not legal advice; tell the user to have them reviewed.

## 9. Gate and push

```bash
java tools/StoreAudit.java --checklist submission-checklist.md
java tools/ListingCopy.java
```

Both clean? Summarise what will be sent (stores, locales, image counts per
slot, the text fields) and ask the user to confirm with an explicit "yes,
push". Only then:

```bash
./mvnw cn1:metadata-push            # both stores; -Dstore=apple or -Dstore=google for one
```

`metadata-push` stores the listing; the next *submission* applies it. It never
publishes anything by itself.

## 10. Build and submit through the build cloud

The listing reaches the stores with a build, and Codename One's build cloud does
both without a Mac or store API keys on this machine (details in
`cloud-agent.md`):

1. **Credentials, once.** iOS signing and the App Store Connect key come from
   `mvn cn1:certificatewizard`; the Google Play service account and the
   AppGallery client go on the build console's submission credentials page.
   The app record must already exist in each store console; no API creates it.
2. **Release builds in the cloud**, at the version the listing describes:

   ```bash
   ./mvnw package -Dcodename1.platform=ios -Dcodename1.buildTarget=ios-device-release
   ./mvnw package -Dcodename1.platform=android -Dcodename1.buildTarget=android-device
   ```

   (Gradle: `./gradlew buildIosRelease` / `buildAndroid`.) Follow them with the
   BuildCloud MCP server's `list_builds` / `get_build` until `done`; a failed
   one has its log in `get_build_log`. If the project has `install.*` hints, a
   release build also publishes them to the app's public install page (step 6):
   get the user's explicit yes for that page before building.
3. **Ask the cloud too.** With the BuildCloud MCP server connected,
   `call_api POST /api/v2/console/apps/{package}/metadata/validate` checks the
   pushed listing with the store's own rules before anything is submitted.
4. **Submit to Beta first** (TestFlight, the Play internal track): the console's
   *Submit* action on the build, or `POST /api/v2/console/builds/{id}/submit`
   with `"destination": "BETA"` and the release notes from `whats_new.txt`.
   The submission applies the pushed listing and screenshots to the new
   version. Look at the listing in App Store Connect and the Play Console.
5. **Production only with an explicit yes** for that destination. For Apple,
   `GET /api/v2/console/submissions` follows review (processing, in review,
   approved, rejected); after a rejection go to `store-review.md` before
   changing anything.

6. **One link for all of it.** Put each store page and download the app has in
   `codenameone_settings.properties` as `codename1.arg.install.<store>=https://...`
   (`appstore`, `testflight`, `play`, `huawei`, `samsung`, `amazon`, `apk`,
   `msstore`, `windows`, `macappstore`, `mac`, `flathub`, `snap`, `linux`, `web`,
   `xiaomi`, `rustore`, `onestore`, `fdroid`, and the beta signup pages `ios.beta`
   and `android.beta`).
   Every release build sends them; `mvn cn1:install-link` (Gradle:
   `cn1InstallLink`) sends them now, prints `https://cn1.co/<slug>` and saves the
   QR code. The page offers the visitor's own platform first. It is public, so get
   an explicit yes before adding the hints: the next release build publishes them.

Every later release is the same loop: re-capture what changed, render,
`ListingCopy`, `metadata-push`, build, submit. The storyboard and the listing
text are files in the project, so the next set is a diff, not a redo.

## Don't

- Don't submit to production without the user's explicit yes for that destination.
- Don't skip the two approval gates (storyboard, images and copy) or push without an explicit yes.
- Don't stretch, repaint or fake a screen. Re-capture.
- Don't use another app's name, a trademark you don't own, or a price claim
  in an image or title.
- Don't commit captures that contain real personal data.
