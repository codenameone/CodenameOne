# Python twin of embedded-linux-java-001 (Embedded-Linux.asciidoc).
from java.com.codename1.hardware import GpioPin, Hardware
from java.com.codename1.io import Log


def snippet():
    # tag::embedded-linux-java-001[]
    hw = Hardware.getInstance()
    try:
        if hw.isSupported(Hardware.FEATURE_GPIO):
            led = hw.openGpioOutput("gpiochip0", 17, False)
            led.setHigh(True)
            button = hw.openGpioInput("gpiochip0", 27, GpioPin.BIAS_PULL_UP, GpioPin.EDGE_FALLING)

            def on_edge(pin, rising, nanos):
                try:
                    led.setHigh(not led.isHigh())
                except RuntimeError as e:
                    Log.e(e)

            button.setListener(on_edge)
        if hw.isSupported(Hardware.FEATURE_I2C):
            sensor = hw.openI2c(1, 0x48)
    except RuntimeError as e:
        Log.e(e)
    # end::embedded-linux-java-001[]
