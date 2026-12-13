# Python twin of smart-home-java-003 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.home import SmartHome, Trait, TraitReadRequest, TraitUnit
from java.com.codename1.io import Log


def snippet(thermostat, thermostatService, label):
    # tag::smart-home-java-003[]
    request = (TraitReadRequest()
            .add(thermostat, thermostatService, Trait.CURRENT_TEMPERATURE)
            .add(thermostat, thermostatService, Trait.CURRENT_HUMIDITY))

    def on_readings(readings, err):
        if err is not None:
            Log.e(err)
            return
        for reading in readings:
            if reading.isFailed():
                label.setText("unavailable")
            elif not reading.hasValue():
                # Not an error, and not zero: the accessory has nothing to
                # report yet. Rendering this as 0 degrees is the bug this
                # check exists to prevent.
                label.setText("no reading yet")
            elif reading.getTrait() == Trait.CURRENT_TEMPERATURE:
                label.setText(str(reading.getValue().getDouble(TraitUnit.CELSIUS)) + " C")

    SmartHome.getInstance().read(request).onResult(on_readings)
    # end::smart-home-java-003[]
