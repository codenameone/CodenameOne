# Python twin of smart-home-java-002 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.home import SmartHome, Trait, TraitUnit, TraitValue, TraitWrite
from java.com.codename1.io import Log
from java.com.codename1.ui import Slider


def snippet(lamp):
    # tag::smart-home-java-002[]
    svc = lamp.getPrimaryService()
    dimming = svc.getConstraint(Trait.BRIGHTNESS)

    # The accessory's own range, not the trait's nominal 0..100. A slider
    # built from the wrong one offers values the lamp refuses -- and a
    # refused write is an error rather than a silent clamp.
    slider = Slider()
    slider.setMinValue(int(dimming.getMinimum()))
    slider.setMaxValue(int(dimming.getMaximum()))

    def on_written(result, err):
        if err is not None:
            Log.e(err)
        elif not result.isApplied():
            Log.p("the lamp refused: " + str(result.getError()))

    SmartHome.getInstance().write(TraitWrite(lamp, svc, Trait.BRIGHTNESS,
            TraitValue.of(slider.getProgress(), TraitUnit.PERCENT))).onResult(on_written)
    # end::smart-home-java-002[]
