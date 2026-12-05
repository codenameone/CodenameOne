# Bundled help screenshots

The in-app help reads these offline. Names are `<scene>-<variant>.png`, one per scene in
`UsageDocs.scenes()` and variant (light/dark, desktop/phone). The gate in `UsageGuideTest`
fails when an entry names a scene whose four pictures are not bundled here.

Regenerate after a UI change:

1. `mvn -pl common -am test -DskipTests=false -Dtest=UsageScreensTest` (captures offscreen into
   `common/target/usage-guide/shots`, no window opens).
2. Copy them here scaled down: desktop to 960 px wide, phone to 640 px tall, e.g.
   `sips -Z 960 <in> --out <out>` (macOS) or `convert -resize`.
3. Optimize losslessly when a tool is available (`oxipng -o 4 *.png` or `optipng`).
