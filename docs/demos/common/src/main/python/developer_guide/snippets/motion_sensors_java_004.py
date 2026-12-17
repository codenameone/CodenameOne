# Python twin of motion-sensors-java-004 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.sensors import MotionSensorManager


def snippet():
    # tag::motion-sensors-java-004[]
    m = MotionSensorManager.getInstance()
    m.setShakeThreshold(15.0)  # require a more vigorous shake
    m.setTiltThreshold(0.5)  # tilt angle in radians
    m.setSamplingInterval(33)  # sample at about 30Hz for snappier gestures
    # end::motion-sensors-java-004[]
