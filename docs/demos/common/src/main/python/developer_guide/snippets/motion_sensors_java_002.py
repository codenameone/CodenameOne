# Python twin of motion-sensors-java-002 (scripts/developer-guide/guide_languages.rb).


def deinitialize(accelerometer, listener):
    # tag::motion-sensors-java-002[]
    # in the same form's deinitialize(), before super.deinitialize()
    # getSensor returns null on a device without the hardware
    if accelerometer is not None:
        accelerometer.removeListener(listener)
    # end::motion-sensors-java-002[]
