# Design Import examples

Every example here was written by `ExamplesTest` and is rewritten the same way:

```bash
cd scripts/designimport
mvn -o install -Dtest=ExamplesTest -Dsurefire.failIfNoSpecifiedTests=false \
  -DargLine="-Ddesignimport.examples=$PWD/examples" -Dmaven.repo.local=../../maven/.m2-repo
```

Each folder holds `before.png` (the design, rendered), `after.png` (the generated form,
running), the generated `*Base.java`, `*.css` and `*Test.java`, and `issues.md`: the warnings,
TODOs and CSS compromises the import raised. `scores.md` has the numbers.

- **`svg/`** -- the twelve GUI Builder demo forms (`scripts/guibuilder/demo-project`), built
  with a fixed theme, exported to SVG with every layer renamed the way a design tool names
  layers nobody named ("Group 8", "Rectangle 9"), and imported again. The answer is known, so
  `RoundTripTest` scores it: 71 of 74 components come back as the right kind of component.
- **`psd/`** -- the same forms written as PSD, which flattens shapes and text to pixels. The
  result is an image of a UI, and the import says so with a `flattened` warning rather than
  passing it off; its high scores are a picture matching itself.
- **`adaptive/`** -- one form laid out for a phone and a tablet, as two frames named
  `Login / Phone` and `Login / Tablet`. They are linked as variants of one form, which
  switches layout at a width breakpoint.
- **`skin/`** -- the phone screen pasted into a device mockup with a bezel and a status bar.
  The import steps past the skin and imports the screen.

| Example | Before | After |
|---|---|---|
| `svg/LoginForm` | ![](svg/LoginForm/before.png) | ![](svg/LoginForm/after.png) |
| `svg/GridLayoutForm` | ![](svg/GridLayoutForm/before.png) | ![](svg/GridLayoutForm/after.png) |
| `svg/TableLayoutForm` | ![](svg/TableLayoutForm/before.png) | ![](svg/TableLayoutForm/after.png) |
| `svg/NestedLayoutsForm` | ![](svg/NestedLayoutsForm/before.png) | ![](svg/NestedLayoutsForm/after.png) |
| `adaptive/Login` | ![](adaptive/Login/before.png) | ![](adaptive/Login/after.png) |
| `skin/Login` | ![](skin/Login/before.png) | ![](skin/Login/after.png) |
| `psd/BorderDropForm` | ![](psd/BorderDropForm/before.png) | ![](psd/BorderDropForm/after.png) |
