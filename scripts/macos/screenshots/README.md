# macOS screenshot baselines

Reference images for the native macOS (AppKit) build, target `mac-os-x-native`.
The macOS suite of the `apple` job in
[`.github/workflows/scripts-ios.yml`](../../../.github/workflows/scripts-ios.yml)
compares `scripts/hellocodenameone` output against these PNGs via
[`scripts/run-macos-ui-tests.sh`](../../run-macos-ui-tests.sh).

## Adopting the first baseline

1. Run the `apple` job and download the `macos-ui-tests` artifact.
2. Review every capture against the rules below.
3. Commit the accepted PNGs in one commit that names the run that produced them.
4. Run the suite a second time. It must be strict-green with zero differences.
   Anything else means the port is nondeterministic, and the fix is the port or a
   pinned window geometry -- not a tolerance file.

## Review rules

Open each new golden beside its counterpart in `../../ios/screenshots-metal-27/`
as a **review aid, never as a source**. Then:

- **Layout differences are bugs.** A widget that is shifted, clipped, wrapped
  differently or missing is a defect in this port. Fix the port; do not adopt
  the frame.
- **Rendering differences are expected and adopted.** AppKit text rasterization,
  the real title bar, AppKit scrollbars, and backing-scale-driven size changes
  are what a native port looks like.
- **A `Window-*` capture the same size as the requested window is a blocker.**
  It means the window manager is not producing a real `NSWindow`, which is the
  whole claim of this port.

  Not "a capture with no chrome in it", which is how this read at first and is
  wrong: `Window.capture()` returns the CONTENT view, so no run will ever show a
  title bar inside the frame. The evidence for real chrome is arithmetic --
  requesting 400x300 and getting 400x272 back means 28 points went somewhere, and
  28 points is a standard macOS title bar. Content equal to the requested size is
  what says there is no chrome at all.

  `WindowHostTest` allows `CHROME_ALLOWANCE = 64` below the request, so an inset
  anywhere in that range is within tolerance and is not by itself a finding. What
  matters is that it is the SAME on every run, and step 3 below is what proves
  that.

## Tolerance sidecars

Start with none, and add one only when a test is shown to be nondeterministic
between two runs of the same binary. "AppKit rasterizes text differently from
iOS" is deterministic and permanent: the answer is this baseline, which is
what this directory is for.

## Window layout progress references

The three `Window-Layout-*.png` references come from
[run 35169743013](https://github.com/codenameone/CodenameOne/actions/runs/35169743013)
at `e1a67fc944`. This fixture uses a generic `Slider`, whose rounded rectangle
border retains its legacy height and painting. The thin native capsule remains
available through the `ProgressBar` styles; treating every border as a capsule
would discard application border geometry.

All 157 other captures matched. In these three images, every changed pixel is
inside the progress strip at rows 193 through 208; text, surrounding layout, and
window dimensions are unchanged. No tolerance was changed.

## macOS 15 references

The suite moved from the `xcode-27` image to `macos-15`, and 126 references come
from [run 51931403001](https://github.com/codenameone/CodenameOne/actions/runs/51931403001),
the first ones taken there. [Run 51870098937](https://github.com/codenameone/CodenameOne/actions/runs/51870098937),
on another branch, produced the same 126 pictures pixel for pixel. The other 182
references matched and are unchanged.

- Most differ in glyph smoothing alone. The `Window-*` content is 4 points taller,
  or 11 where the screen limits it, because the title bar is 28 points here.
- `AppReviewDialog`, `ChatView_*`, `Tabs*` and `DesktopCompatSwingContainers`
  also catch up with changes to the core that the other ports' references
  already had.
- `BrowserComponent` never shows its page: `cacheDisplayInRect:` does not draw what
  a `WKWebView` renders in its own process. The empty view is white on this system
  and took the page's background on the newer one. The test checks the page's text
  through `execute()`.
