"""One look at the player's face, reduced to the few numbers a tell shows up
in. Every value is relative to the face's own size, so leaning toward the
phone does not read as a reaction."""


class FaceSample:
    def __init__(self, smile, eyes, yaw, pitch, roll, present):
        # Smile, 0 to 1: the detector's probability where it has one, else
        # the mouth's width against the face's.
        self.smile = smile
        # Eyes against the face's height: raised brows and wide eyes lift them.
        self.eyes = eyes
        # Head angles in degrees.
        self.yaw = yaw
        self.pitch = pitch
        self.roll = roll
        # False when no face was in the frame: looking away is a tell too.
        self.present = present


# Nobody in the frame.
ABSENT = FaceSample(0.0, 0.0, 0.0, 0.0, 0.0, False)
