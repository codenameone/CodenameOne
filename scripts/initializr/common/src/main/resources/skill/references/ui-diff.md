# UI Diff: What a Change Did to Every Screen

`cn1:ui-diff` builds the commit your work started from and the working tree, captures every screen of both, and reports the differences component by component, each with the CSS rule or Java class behind it. Nothing has to be prepared: the "before" comes from git, so there are no baseline images to record, commit or refresh.

Use it to **check your own work**. You edited `PayButton` in `theme.css` for one screen; the diff tells you which other screens use it.

## Run it

```bash
./mvnw cn1:ui-diff                       # Gradle: ./gradlew cn1UiDiff
```

The first run builds the base (minutes); later runs reuse its captures and take about as long as a build plus a minute. It opens no window you have to look at. On a Linux server it starts Xvfb itself (`apt-get install xvfb`).

It never fails because something differs. The output is one line a change:

```
CHANGED CartForm [new]
  5301a4a4 [new] restyled Button "Pay now" [PayButton]: bg 18794e -> aa2211
      from common/src/main/css/theme.css:11  PayButton {background-color, padding}
```

"cannot tell which revision this change started from" means the checkout has no main branch (a shallow clone, or a main branch with another name): fetch the history and pass `cn1.uidiff.base`. A `Note:` under the first line means the working tree is the base itself, and nothing was compared.

Options, with `-D` on Maven and `-P` on Gradle: `cn1.uidiff.module=shop` (only for a Maven project with several applications; it stops and lists them, and stops when the base does not have that application yet), `cn1.uidiff.base` (default: the main branch; `HEAD` compares with your last commit), `cn1.uidiff.forms=com.example.CartForm,...` (faster while you iterate on one screen; the first run with other forms, sizes or modes, or with a changed flow, builds the base again), `cn1.uidiff.sizes`, `cn1.uidiff.modes=light`.

## Audit the result

No window is involved. From the project root (Gradle: `build` in place of `target`):

```bash
uidiff() { java -jar target/cn1-ui-diff/ui-diff.jar "$@"; }
uidiff list                             # every screen and its state, approved and unstable ones included
uidiff show CartForm                    # values before and after, causes, and the paths of the pictures
uidiff json                             # all of it, for a script
uidiff approve CartForm --reason "asked for"
uidiff reject 5301a4a4 --reason "the button lost its brand colour"
uidiff comment 5301a4a4 --reason "intended?"
```

1. `list`. For each changed screen, decide whether the task asked for it.
2. `show` the ones you are unsure of and **open the before, after and diff pictures it names**. A "painted" change has nothing but the pictures to go by. It ends with a `--look` code: `approve CartForm --look CODE` is refused if the screens were compared again in between and this one is not the same now.
3. `reject` what is wrong, with the reason, fix the file and line it came from, and run `cn1:ui-diff` again.
4. What you fixed is under *NO LONGER THERE* as `resolved`; what looks different from what was approved is `reopened`.
5. Finish when nothing is `new`, `rejected` or `reopened` and nothing is under *REJECTED AND NOT CHECKED THIS TIME* (the run left out the screen, the size or the mode it was rejected in, or a flow ignores what was rejected: do not use `ignore` to answer a rejection), and tell the user which screens changed.

Verdicts are in `ui-review.jsonl` in the project root (for an application that is not in `common`, or in `app` without a `common`, in its own directory; `reviewFile` in `uidiff json` has the path), shared with the user's window: who, when, why. Yours are marked `(agent)`. Read their rejections there before you start fixing. Approve only what you looked at, and never edit the file by hand.

A form that is new and cannot be shown is `ADDED ... it cannot be shown: <what it threw>`, without pictures: fix it, or, if it only works after a login or with data, reach it with a flow.

An id stands for that change and for the "layout changes" that follow from it: what it pushed aside or stretched. The line names those that were resized, so check that the change explains them. A follower that is open on its own has its own line, and one you rejected by its own id stays rejected when you approve what it follows from. What an approved change pushes aside later is covered too; what it seems to resize later is `new`.

`painted ... another picture in another size` is a component with its own `paint` that was resized: whether it also draws something else is for you to see in the pictures.

A name is a screen's, as `list` prints it, or its form class when only one screen shows that class. `_start` is the screen the application opens on.

States that are not a difference: `unstable` (it differs between two captures of the same code, or only by the date and time: a clock, random data; put `ignore <label>` before the shot in a flow: it is left out of the flow's later shots and of the same form shown by itself, and the report says so per screen. For `_start`, use a flow that begins with `ignore <label>` and `shot <Name>`, before any `form` or `tap`; the words around a number, the way a date is written and the size of a random picture are still compared; the base's pictures are kept for later runs, so `7 days left` does show as a change and needs an `ignore` too), `uncompared` (one side could not be captured: read the reason, a crash counts), `uncovered` (no side can show the form without a flow, or it fails the same way on both, and no flow shows it yet). A screen can also say `not compared in <size-mode>`: look at why before you call it done.

## Reach screens that need taps or data

A flow is a text file in `common/src/test/ui-flows/` (Gradle: `src/test/ui-flows/`), one step a line:

```
form com.example.CartForm
tap Add to cart
type Email = me@example.com
settle
shot Cart
```

`tap` finds a control by its name, its text, its accessibility identifier or label, or for a container with a lead component by all the texts in it (`tap Language, English`).

Steps: `form`, `tap`, `type`, `back`, `wait <ms>`, `settle`, `ignore <label>`, `shot <Name>` (each name once in a flow, whatever its case), `film <Name> = <tap, type, back or form step>`. Without `form` it starts on the application's first screen. When you have just driven the simulator to a screen, write the flow down while you do it:

```bash
S=.agent-skills/codename-one/tools/Sim.java
java $S flow start order                 # at the first screen; or: flow start order com.example.CartForm
java $S tap "Add to cart" && java $S flow shot Cart
java $S flow film Added && java $S tap "Add to cart"   # film what the next step starts
java $S flow save
```

Commit flows: they make the screen part of every later comparison.

## Film animations, and find the broken ones

```
form com.example.CartForm
film Added = tap Add to cart
```

`film` runs the step with the animation clock held, moves it on 16 ms at a time until nothing moves, and compares both films at the same millisecond; the screen at rest is compared as `cart.Added`. Use it for whatever you animate: `animateLayout`, `animateHierarchy`, `replace`, a transition, a sheet, a dialog. `java ui-diff.jar show cart.Added` prints the contact sheet (`frames side by side`, before above after) and the directory of single frames: open the sheet and look. `cn1.uidiff.transitions=true` also films how every form comes up.

`broken` is a fault in the code, with its line, and fails `expect` even on a screen you named:

| It says | Cause | Fix |
|---|---|---|
| laid out while it was moving | `revalidate()` or `forceRevalidate()` during the animation, often from a network callback or `callSerially` (from a `UITimer` it does no harm: the animation moves on before the next paint) | do it in the callback, or after `animateLayoutAndWait` |
| laid out before its animation began | `revalidate()` before `animateLayout()` | remove the `revalidate()`: `animateLayout` lays out itself |
| what is around it jumped | `inner.animateLayout()` and the parent has to grow | animate the parent that holds both |
| hint: grows out of the corner | a new component has no bounds yet | fine if meant; else give it a start with `setX`/`setY`/`setWidth`/`setHeight` |

`broken at the base too` is not yours; fix it or leave it, but say so. In a running simulator, `java $S freeze`, `tap`, then `java $S film out.png` reports the same problems.

## Seconds, not minutes: marks

While `cn1:agent` runs, an edit to `theme.css` or a GUI Builder form shows in it at once. Mark the screen on both sides of the edit, with no build:

```bash
java $S mark cart
# edit theme.css
java $S settle && java $S mark cart after   # prints the command that compares the two
```

That comparison builds nothing. Its result is in `diff` beside the two marks, with a `ui-diff.jar` of its own to review it with; the last full comparison stays as it is.

Finish with a full `cn1:ui-diff` all the same: a mark sees one screen in one size.

## Fail on what was not meant to change

```bash
./mvnw cn1:ui-diff -Dcn1.uidiff.expect=CartForm,Checkout    # or expect=none
```

A form's name stands for every screen that shows it, flows included; `order.Cart` is that one shot. Where two packages have a form of that name, give the full class name.

An empty `expect` is the same as none given and checks nothing. Exits with an error when any other screen differs or could not be compared. Set it only when asked to, or to hold yourself to a refactoring that must change nothing.

## Show it to the user

`target/cn1-ui-diff/index.html` is one self-contained page, side by side. In a window: `./mvnw cn1:visualize &`, then

```bash
java $S --visualizer call visualizer_show '{"view":"screens","target":"CartForm","note":"The total is new; nothing else moved."}'
```

The Screens view shows the last comparison side by side, under a slider or faded, with the code behind each change, and the user approves or rejects there. Outlines: green new, red removed, amber changed, gray only moved or resized (off at first; the legend switches each). Both pictures zoom and pan together, and hovering says what became of a component. *Grid*, *Rulers* and *Measure* check positions: when the user names a distance or an edge, read the same numbers yourself with `java $S --visualizer call visualizer_model '{"request":"ui parts {\"screen\":\"CartForm\",\"variant\":\"phone-light\"}"}'` (box `[x,y,w,h]`, and padding and margin as top,right,bottom,left, in pixels; `in` is the index of the parent). See `references/code-visualizer.md`.
