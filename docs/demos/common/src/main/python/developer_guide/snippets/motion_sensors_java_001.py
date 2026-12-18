# Python twin of motion-sensors-java-001.
from java.com.codename1.sensors import MotionSensorListener, MotionSensorManager
from java.com.codename1.ui import Form, Label


# tag::motion-sensors-java-001[]
class _Reading(MotionSensorListener):
    def __init__(self, form):
        super().__init__()
        self.form = form

    def motionReceived(self, evt):
        # x, y and z are in meters per second squared
        self.form.label.setText(str(evt.getX()) + ", " + str(evt.getY()) + ", " + str(evt.getZ()))
        self.form.label.getParent().revalidate()


class SensorForm(Form):
    def __init__(self):
        super().__init__()
        self.label = Label()
        self.add(self.label)
        self.accelerometer = None
        self.listener = None

    def initComponent(self):
        super().initComponent()
        m = MotionSensorManager.getInstance()
        self.accelerometer = m.getSensor(MotionSensorManager.TYPE_ACCELEROMETER)
        if self.accelerometer is not None:
            self.listener = _Reading(self)
            self.accelerometer.addListener(self.listener)
# end::motion-sensors-java-001[]
