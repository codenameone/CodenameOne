#!/usr/bin/env python3
"""What ui-diff-test.sh expects of a report (the output of `ui-diff.jar json`)."""
import json
import os
import sys

FAILURES = []


def check(ok, message):
    if not ok:
        FAILURES.append(message)


def load(path):
    with open(path, encoding="utf-8") as f:
        report = json.load(f)
    return report, {s["name"]: s for s in report["screens"]}


def stable(screen, kind=None):
    return [c for c in screen["changes"] if not c["unstable"] and (kind is None or c["kind"] == kind)]


def one(screen, kind, words):
    found = [c for c in stable(screen, kind) if words in c["summary"]]
    check(len(found) == 1, f"{screen['name']}: expected one '{kind}' change with '{words}', got "
          + str([c["summary"] for c in stable(screen)]))
    return found[0] if found else None


def caused_by(report, change, file, words=""):
    if change is None:
        return
    known = {c["id"]: c for c in report["causes"]}
    causes = [known[i] for i in change["causes"]]
    # Whoever follows it goes to the first.
    check(causes and causes[0]["file"].endswith("/" + file) and words in causes[0]["text"],
          f"'{change['summary']}' should name {file} {words}, got {[c['file'] + ': ' + c['text'] for c in causes]}")


def unchanged(report, screens):
    check(sorted(report["variants"]) == ["phone-dark", "phone-light"], f"captured in {report['variants']}")
    for name in ("HomeForm", "SettingsForm", "CartForm", "OldForm", "order.Placed", "settings.Picked", "LoadingForm",
                 "ProfileForm"):
        check(name in screens, f"{name} was not captured: {sorted(screens)}")
    for s in screens.values():
        check(s["state"] in ("unchanged", "unstable", "uncovered"), f"{s['name']} is {s['state']}: {s['changes']}")
        check(not stable(s), f"{s['name']} reports changes: {[c['summary'] for c in stable(s)]}")
    check(screens["HomeForm"]["state"] == "unstable", "the clock on HomeForm is noise and has to be listed as such")
    check(screens["SettingsForm"]["state"] == "unchanged", "SettingsForm has nothing that moves")
    check("gaps" not in screens["SettingsForm"], "SettingsForm was captured everywhere: "
          + screens["SettingsForm"]["reason"])
    check(screens["order.Placed"]["class"] == "com.example.OrderForm" and "OrderForm" not in screens,
          "the flow shows OrderForm, so it is not uncovered")
    check(len([name for name in screens if name.startswith("settings._-")]) == 2,
          f"the two shots with Chinese names are not two screens: {sorted(screens)}")
    check(sorted(name.split("-")[0] for name in screens if "not compared: mobile data" in screens[name]["reason"])
          == ["SettingsForm", "settings._"], "what a flow ignores is left out of its later shots and of the form")
    check("BaseForm" not in screens, "an abstract form is no screen")
    check(screens["settings.Picked"]["state"] == "unchanged", "the flow could not tap a row by its two lines: "
          + screens["settings.Picked"]["reason"])
    for variant, shot in screens["settings.Picked"]["shots"].items():
        with open(shot["after"].rsplit(".", 1)[0] + ".tsv", encoding="utf-8") as model:
            check("\tHebrew\n" in model.read(), f"the tap on the row did nothing in {variant}")
    for name, first in (("order.First", True), ("order.Placed", False)):
        for variant, shot in screens[name]["shots"].items():
            with open(shot["after"].rsplit(".", 1)[0] + ".tsv", encoding="utf-8") as model:
                check(("\nSTART\n" in model.read()) == first, f"{name} in {variant}: is it the first screen?")
    films_are_the_same(screens)
    captured_as_themselves(screens)


FILMS = ("Layout", "Early", "Late", "Jump", "Hierarchy", "Unlayout", "Replace", "Sheet", "Next",
         "Timer", "Wait", "Two", "Hidden", "Long", "Sequence", "Load")


def film(screens, name, variant="phone-light"):
    return screens["motion." + name]["shots"].get(variant, {}).get("film", {})


def films_are_the_same(screens):
    """Both sides are the same code: every picture of every film has to be the same file, byte for byte."""
    for name in FILMS:
        check("motion." + name in screens, f"motion.{name} was not captured: {sorted(screens)}")
        if "motion." + name not in screens:
            continue
        f = film(screens, name)
        check("before" in f and "after" in f, f"{name} was not filmed on both sides: {f}")
        if "before" not in f or "after" not in f:
            continue
        if name == "Long":
            check(f["before"]["cut"], "a transition of four seconds was not cut")
        elif name != "Hidden":
            check(not f["before"]["cut"] and 200 <= f["before"]["end"] <= 500,
                  f"{name} ends at {f['before']['length']}")
        check([p for p in f["problems"] if not p["hint"]] == [], f"{name} is right and is said to be broken: "
              + str(f["problems"]))
        sides = [[(x["ms"], open(x["picture"], "rb").read()) for x in f[side]["frames"]] for side in ("before", "after")]
        check(sides[0] == sides[1], f"two films of {name} are not the same")
        check(name == "Hidden" or len({data for _, data in sides[0]}) > 4, f"nothing moves in the film of {name}")
        if "phone-dark" in screens["motion." + name]["shots"]:
            check("film" not in screens["motion." + name]["shots"]["phone-dark"], f"{name} was filmed in dark mode")


def films_differ(report, screens):
    for name, kind, line in (("Early", "nothing-to-animate", "// early"), ("Late", "laid-out", "// late"),
                             ("Jump", "jump", "box.animateLayout(300)"), ("Wait", "laid-out", "// waiting"),
                             ("Two", "jump", "box.animateLayout(160)"),
                             ("Sequence", "laid-out", "// the second one waits")):
        found = [p for p in film(screens, name)["problems"] if not p["hint"]]
        check({p["kind"] for p in found} == {kind}, f"{name} should have the problem {kind}, has {found}")
        broken = stable(screens["motion." + name], "broken")
        # Each of the two moves what is below it.
        check(len(broken) == (2 if name == "Two" else 1), f"{name} is broken in {len(broken)} ways")
        for change in broken[:1]:
            caused_by(report, change, "MotionForm.java", line)
    flash = [p for p in film(screens, "Late")["problems"] if p["kind"] == "laid-out"]
    check(flash and os.path.isfile(flash[0].get("picture", "")), "there is no picture of what showed for a moment")
    for name, words, line in (("Layout", "length 304 ms -> 608 ms", "animateLayout(600)"),
                              ("Replace", "fade 300 ms -> fade 150 ms", "createFade(150)"),
                              ("Next", "slide horizontal 300 ms -> slide horizontal forward 300 ms", "setTransitionOutAnimator")):
        caused_by(report, one(screens["motion." + name], "animated", words), "MotionForm.java", line)
        check(not stable(screens["motion." + name], "broken"), f"{name} is right")
        check(os.path.isfile(film(screens, name).get("sheet", "")), f"{name} has no frames side by side")
    for name in ("Hierarchy", "Unlayout", "Sheet", "Timer", "Hidden", "Long", "Load"):
        check(screens["motion." + name]["state"] == "unchanged", f"{name} is {screens['motion.' + name]['state']}: "
              + str([c["summary"] for c in screens["motion." + name]["changes"]]))


def captured_as_themselves(screens):
    check(screens["LoadingForm"]["class"] == "com.example.LoadingForm",
          f"the picture of LoadingForm is of {screens['LoadingForm']['class']}, which was showing before it")
    check(screens["CartForm"]["class"] == "com.example.CartForm", "CartForm was not captured")
    other = screens.get("com_example_archive_CartForm", {})
    check(other.get("state") == "uncovered", f"the other CartForm has to be listed beside the first: {other}")


def changed(report, screens):
    states = {"CartForm": "changed", "NewForm": "added", "OldForm": "removed", "order.Placed": "changed",
              "SettingsForm": "unchanged", "settings.Picked": "unchanged", "LoadingForm": "unchanged",
              "MotionForm": "unchanged", "HomeForm": "unstable", "ProfileForm": "changed", "CrashForm": "added"}
    for name, state in states.items():
        check(name in screens and screens[name]["state"] == state,
              f"{name} should be {state}, is {screens.get(name, {}).get('state')}")
    films_differ(report, screens)
    captured_as_themselves(screens)
    cart = screens["CartForm"]
    caused_by(report, one(cart, "restyled", "RoundButton"), "theme.css", "RoundButton")
    caused_by(report, one(cart, "reworded", "Total"), "CartForm.java")
    caused_by(report, one(cart, "restyled", "PayButton"), "theme.css", "PayButton")
    caused_by(report, one(cart, "added", "Add a gift card"), "CartForm.java")
    caused_by(report, one(cart, "removed", "Ten percent off today"), "CartForm.java")
    one(cart, "moved", "Free delivery")
    one(cart, "painted", "Badge")
    check(any(c["kind"] == "resized" and "Pay now" in c["summary"] or c["kind"] == "restyled"
              and "padding" in c["summary"] for c in stable(cart)), "the larger padding is not reported")
    profile = screens["ProfileForm"]
    caused_by(report, one(profile, "added", "Tap the photo to change it"), "ProfileForm.java")
    for what in ("ImageViewer", "Slider", "Switch"):
        one(profile, "restyled", what)
    crash = screens["CrashForm"]
    check("cannot be shown" in crash["reason"] and "no account" in crash["reason"],
          f"a new form that crashes has to say so: {crash['reason']}")
    caused_by(report, one(screens["order.Placed"], "reworded", "Thanks for your order"), "OrderForm.java")
    for s in screens.values():
        for variant, shot in s["shots"].items():
            for side in ("before", "after", "diff"):
                check(side not in shot or os.path.isfile(shot[side]), f"{s['name']} {variant}: no file {shot.get(side)}")
    check(set(cart["shots"]) == {"phone-light", "phone-dark"},
          f"expected light and dark, got {list(cart['shots'])}")


def audited(report, screens, rejected):
    gone = {g["id"]: g for g in report["resolved"]}
    check(rejected in gone and gone[rejected]["verdict"] == "rejected", f"{rejected} is not resolved: {gone}")
    for name in ("NewForm", "OldForm"):
        check(screens[name]["review"] == "approved", f"{name} was approved and is {screens[name]['review']}")
    check(not stable(screens["CartForm"], "reworded"), "the wording was put back")
    check(screens["CartForm"]["review"] == "new", "nobody decided on the rest of CartForm")


def waits(shots):
    """The pictures of waits/flows/waits.flow: each has to be of the screen the step before it led to."""
    for name, expected in (("_start", "Sign in"), ("waits.First", "Sign in"), ("waits.Home", "Basket"),
                           ("waits.Paid", "Paid"), ("waits.Asked", "Yes"), ("waits.Deleted", "Deleted")):
        path = os.path.join(shots, name + ".tsv")
        if not os.path.isfile(path):
            FAILURES.append(f"{name} was not captured: {sorted(os.listdir(shots))}")
            continue
        with open(path, encoding="utf-8") as f:
            texts = [t for line in f if line.startswith("C\t") for t in line.rstrip("\n").split("\t")]
        check(expected in texts, f"{name} does not show '{expected}'")
        check(name != "waits.Deleted" or "Yes" not in texts, "the question is still there after the answer")


def toured(out):
    """screens.tsv of the run with WaitingTour, which ends the process at its third screen."""
    with open(os.path.join(out, "screens.tsv"), encoding="utf-8") as f:
        rows = {r[0]: r[1:] for r in (line.rstrip("\n").split("\t") for line in f)}
    for name, expected in (("waits.Home", ["flow", "waits.flow", "ok"]),
                           ("waits.Tour", ["tour", "com.example.WaitingTour", "ok"])):
        check(rows.get(name) == expected, f"{name} is listed as {rows.get(name)}")
    check(rows.get("Ends", ["", "", "ok"])[2] != "ok", f"Ends is listed as {rows.get('Ends')}")
    check(os.path.isfile(os.path.join(out, "phone-light", "tour-step-1.error.txt")),
          "nothing says that waits.Home was taken")


def main():
    mode, path = sys.argv[1], sys.argv[2]
    if mode == "waits":
        waits(path)
        return done()
    if mode == "toured":
        toured(path)
        return done()
    report, screens = load(path)
    if mode == "id":
        print(stable(screens[sys.argv[3]], sys.argv[4])[0]["id"])
        return 0
    {"unchanged": unchanged, "changed": changed, "audited": audited}[mode](report, screens, *sys.argv[3:])
    return done()


def done():
    for f in FAILURES:
        print("FAIL: " + f, file=sys.stderr)
    return 1 if FAILURES else 0


if __name__ == "__main__":
    sys.exit(main())
