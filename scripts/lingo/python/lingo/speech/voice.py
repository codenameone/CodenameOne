"""The device's voice and ears: text to speech for the model phrase, speech
recognition for the learner's answer, both in the lesson's language.

Both run on the device -- iOS's and Android's own engines -- so a
pronunciation drill works offline. Where there is no recognizer (the
simulator, some desktops) the lesson offers a keyboard instead.

What was heard arrives on the EDT through a ``Heard``: ``partial(text)``
while the learner is still speaking, ``heard(text, confidence,
alternatives)`` for the final transcript (confidence 0 to 1, or below 0 when
the recognizer gives none), ``nothing(why)`` when nothing was heard."""
from java.com.codename1.media import RecognitionCallback, RecognitionOptions, SpeechRecognizer, TextToSpeech, \
    TtsOptions
from java.com.codename1.ui import CN


class Heard:
    def partial(self, text):
        pass

    def heard(self, text, confidence, alternatives):
        pass

    def nothing(self, why):
        pass


class _Callback(RecognitionCallback):
    """The platform recognizer's callbacks may come on any thread; each is
    moved to the EDT, and only the first ending is passed on."""

    def __init__(self, heard):
        super().__init__()
        self._heard = heard
        self._ended = False

    def _end(self, then):
        if not self._ended:
            self._ended = True
            then()

    def onPartialResult(self, transcript):
        def tell():
            if not self._ended:
                self._heard.partial(transcript)

        CN.callSerially(tell)

    def onResult(self, transcript, confidence, alternatives):
        text = "" if transcript is None else transcript
        CN.callSerially(lambda: self._end(lambda: self._heard.heard(text, confidence, alternatives)))

    def onEnd(self):
        CN.callSerially(lambda: self._end(
            lambda: self._heard.nothing("Nothing was heard. Tap the microphone and speak.")))

    def onError(self, t):
        CN.callSerially(lambda: self._end(
            lambda: self._heard.nothing("Listening failed. Check the microphone permission.")))


# Slower than a native speaker by default: this is a model to copy.
_RATE = 0.85


def canSpeak():
    return TextToSpeech.isSupported()


def canListen():
    return SpeechRecognizer.isSupported()


def speak(text, languageTag, slow):
    """Says ``text`` in ``languageTag``. ``slow`` slows the pace, for the
    "say it slowly" button."""
    if not canSpeak() or not text:
        return
    TextToSpeech.stop()
    TextToSpeech.speak(text, TtsOptions().setLanguageTag(languageTag).setRate(_RATE * 0.6 if slow else _RATE))


def listen(languageTag, heard):
    TextToSpeech.stop()
    SpeechRecognizer.recognize(RecognitionOptions().setLanguageTag(languageTag)
                               .setPartialResults(True).setMaxResults(5), _Callback(heard))


def stop():
    SpeechRecognizer.stop()
    if canSpeak():
        TextToSpeech.stop()
