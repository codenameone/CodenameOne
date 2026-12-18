# Python twin of realtime-motor-loop.
from java.com.codename1.hardware import Hardware
from java.com.codename1.realtime import Realtime, RealtimeParameters, RealtimeTask


def snippet():
    # tag::realtime-motor-loop[]
    class MotorLoop(RealtimeTask):
        def __init__(self):
            super().__init__()
            self.samples = [0.0] * 64   # <1>
            self.gains = [0.0] * 64
            self.pwm = None
            self.failed = False

        def setup(self):                              # <2>
            try:
                self.pwm = Hardware.getInstance().openPwm(0, 0)
            except Exception:
                self.failed = True

        def cycle(self):                              # <3>
            if self.failed:
                return
            out = 0.0
            for i in range(len(self.samples)):
                out += self.samples[i] * self.gains[i]
            try:
                self.pwm.setDutyCycle(out)
            except Exception:
                self.failed = True                    # no allocation on this path

        def periodsMissed(self, count):               # <4>
            # the loop overran; hold the output, count it, alarm if it persists
            pass

    def startLoop():
        return Realtime.getInstance().start("motor",
                RealtimeParameters()
                    .setPeriodNanos(1000000)    # 1 kHz
                    .setPriority(80)            # SCHED_FIFO 1..99
                    .setCpu(3),                 # pin to core 3
                MotorLoop())

    # end::realtime-motor-loop[]
    return startLoop
