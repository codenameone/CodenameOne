"""Grades a poker face. It learns what the player's face does when nothing is
happening -- the baseline -- and then watches the second and a half after
each moment that matters: looking at new cards, facing a bet. A face that
moves away from its baseline then is a tell, and a tell that moves the same
way every time the cards are good is one the bots can use.

Pure arithmetic, no camera and no UI, so a test drives it with made-up
faces. Samples arrive on the EDT, moments and reads on the game thread; every
method that touches the record holds one lock."""
import math
import threading

from java.com.codenameone.examples.tells.poker import TellRead

# How long after a moment the face is watched, in milliseconds.
WINDOW = 1500
# Samples taken before the baseline is trusted.
WARMUP = 15


class Reaction:
    """One watched moment and what the face did."""

    def __init__(self, label, strength, size, smile):
        self.label = label
        # How good the cards were, 0 to 1.
        self.strength = strength
        # How far the face moved from its baseline, in standard deviations.
        self.size = size
        # Which way the smile went, in standard deviations, signed.
        self.smile = smile


class _Stat:
    """A running mean and variance (Welford), with a floor on the deviation
    so a face that never moved does not turn a twitch into a scream."""

    def __init__(self, floor):
        self._floor = floor
        self._n = 0
        self._mean = 0.0
        self._m2 = 0.0

    def add(self, v):
        self._n += 1
        d = v - self._mean
        self._mean += d / self._n
        self._m2 += d * (v - self._mean)

    def z(self, v):
        sd = 1.0 if self._n < 2 else math.sqrt(self._m2 / (self._n - 1))
        return (v - self._mean) / max(sd, self._floor)


def grade(composure):
    """The grade on the result card."""
    grades = ["F", "D", "D+", "C-", "C", "C+", "B-", "B", "B+", "A-", "A", "A+"]
    floors = [0, 40, 48, 54, 60, 66, 71, 76, 81, 86, 91, 96]
    g = grades[0]
    for i in range(len(floors)):
        if composure >= floors[i]:
            g = grades[i]
    return g


class FaceTellAnalyzer:
    def __init__(self):
        self._lock = threading.Lock()
        self._smile = _Stat(0.04)
        self._eyes = _Stat(0.01)
        self._yaw = _Stat(1.5)
        self._pitch = _Stat(1.5)
        self._roll = _Stat(1.5)
        self._samples = 0
        self._absentRun = 0
        self._label = None
        self._strength = 0.0
        self._until = -1
        self._sumSize = 0.0
        self._sumSmile = 0.0
        self._windowSamples = 0
        self._windowAbsent = 0
        self._reactions = []

    def sample(self, s, now):
        """A look at the face, ``now`` in milliseconds."""
        with self._lock:
            self._closeIfDue(now)
            if not s.present:
                self._absentRun += 1
                if self._until >= 0:
                    self._windowAbsent += 1
                return
            self._absentRun = 0
            if self._until >= 0 and self._samples >= WARMUP:
                ds = self._smile.z(s.smile)
                size = (abs(ds) + abs(self._eyes.z(s.eyes)) * 0.8
                        + (abs(self._yaw.z(s.yaw)) + abs(self._pitch.z(s.pitch)) + abs(self._roll.z(s.roll))) * 0.5)
                self._sumSize += size
                self._sumSmile += ds
                self._windowSamples += 1
                return
            # Calm moments teach the baseline.
            self._smile.add(s.smile)
            self._eyes.add(s.eyes)
            self._yaw.add(s.yaw)
            self._pitch.add(s.pitch)
            self._roll.add(s.roll)
            self._samples += 1

    def moment(self, what, strength, now):
        """Something happened that a face might give away: ``strength`` is
        how good the player's cards really are, 0 to 1."""
        with self._lock:
            self._closeIfDue(now)
            if self._until >= 0:
                self._close()
            self._label = what
            self._strength = strength
            self._until = now + WINDOW
            self._sumSize = 0.0
            self._sumSmile = 0.0
            self._windowSamples = 0
            self._windowAbsent = 0

    def isCalibrated(self):
        """True once the baseline is learned."""
        with self._lock:
            return self._samples >= WARMUP

    def _closeIfDue(self, now):
        if self._until >= 0 and now >= self._until:
            self._close()

    def _close(self):
        self._until = -1
        if self._samples < WARMUP or self._windowSamples + self._windowAbsent == 0:
            return
        size = 0.0 if self._windowSamples == 0 else self._sumSize / self._windowSamples
        # Looking away from the table when it matters is a tell of its own.
        size += 3.0 * self._windowAbsent / (self._windowSamples + self._windowAbsent)
        sm = 0.0 if self._windowSamples == 0 else self._sumSmile / self._windowSamples
        self._reactions.append(Reaction(self._label, self._strength, size, sm))

    def composure(self):
        """0 to 100: how still the face stayed, over the whole session."""
        with self._lock:
            if len(self._reactions) == 0:
                return 100 if self._samples >= WARMUP else 0
            total = 0.0
            for r in self._reactions:
                total += r.size
            mean = total / len(self._reactions)
            # A face inside its own noise (about one deviation summed over
            # the features) is a perfect one; four or more is an open book.
            score = 100 - max(0.0, mean - 1.2) * 30
            return int(math.floor(max(0.0, min(100.0, score)) + 0.5))

    def read(self):
        """What the bots see: from the latest reaction, how strong the cards
        look and how sure that read is. The direction is learned -- some
        people smile at good cards, some freeze -- from how the smile and the
        real strength have moved together so far."""
        with self._lock:
            if len(self._reactions) < 2:
                return TellRead.NONE
            last = self._reactions[-1]
            link = self._smileLink()
        confidence = max(0.0, min(1.0, (last.size - 1.2) / 3)) * min(1.0, abs(link) * 2)
        x = last.smile * (1 if link >= 0 else -1)
        strength = 0.5 + 0.5 * x / (1 + abs(x))
        return TellRead(strength, confidence)

    def _smileLink(self):
        """Correlation between the smile's movement and the cards' strength,
        -1 to 1, over the reactions so far."""
        rs = self._reactions
        n = len(rs)
        if n < 2:
            return 0.0
        ms = 0.0
        mx = 0.0
        for r in rs:
            ms += r.smile
            mx += r.strength
        ms /= n
        mx /= n
        cov = 0.0
        vs = 0.0
        vx = 0.0
        for r in rs:
            cov += (r.smile - ms) * (r.strength - mx)
            vs += (r.smile - ms) * (r.smile - ms)
            vx += (r.strength - mx) * (r.strength - mx)
        return 0.0 if vs <= 1e-9 or vx <= 1e-9 else cov / math.sqrt(vs * vx)

    def worst(self):
        """The moment the face gave away most, for the result card."""
        with self._lock:
            worst = None
            for r in self._reactions:
                if worst is None or r.size > worst.size:
                    worst = r
            return worst

    def reactionCount(self):
        with self._lock:
            return len(self._reactions)

    def isLookingAway(self):
        """True while the player has been out of frame for a couple of seconds."""
        with self._lock:
            return self._absentRun > 20
