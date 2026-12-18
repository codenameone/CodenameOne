# Python twin of motion-sensors-java-003 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.sensors import GestureEvent, MotionSensorManager
from java.com.codename1.ui import Dialog

shakeListener = None


def listenForShake():
    # tag::motion-sensors-java-003[]
    global shakeListener
    shakeListener = lambda evt: Dialog.show("Shaken", "You shook the device", "OK", None)
    MotionSensorManager.getInstance().addGestureListener(GestureEvent.TYPE_SHAKE, shakeListener)
    # end::motion-sensors-java-003[]


def stopListeningForShake():
    # the accelerometer stays powered while any gesture listener is registered
    MotionSensorManager.getInstance().removeGestureListener(GestureEvent.TYPE_SHAKE, shakeListener)
