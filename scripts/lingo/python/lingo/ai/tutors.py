"""Which conversation partner this device uses, best first:

1. **The operating system's model** -- Apple Intelligence on iOS and macOS,
   Gemini Nano on Android -- when the device has one ready. Private, free,
   nothing to download.
2. **A model the app downloads** -- Qwen2.5 0.5B Instruct, 470 MB -- run on
   the device with llama.cpp. Private once downloaded, and the learner
   chooses when to fetch it.
3. **The cloud model**, through the server -- only if the learner turned it
   on in Settings, since what they say then leaves the phone.
4. **A scripted partner**, which always works.

``choose`` is that order and nothing else, so a test covers it without a
device. A partner has ``kind()`` and ``reply(languageTag, level, scenario,
turns, said, failed)``: ``said(text, correction)`` with the partner's next
line, or ``failed(why)``. An empty ``turns`` asks the partner to open."""
from java.com.codename1.ai import ChatMessage, ChatRequest, LlmClient, LocalLlmClient, SystemLlmClient, \
    SystemLlmFeature
from java.com.codename1.ai.inference import ModelCache
from java.com.codename1.appkit import Net
from java.com.codename1.io import FileSystemStorage, Preferences
from java.com.codename1.io.wifi import WiFi
from java.com.codenameone.examples.lingo.api import TutorPrompt, TutorRequestDto

from lingo import prefs, telemetry
from lingo.net import api

SYSTEM = "system"
LOCAL = "local"
CLOUD = "cloud"
SCRIPTED = "scripted"

# The model the app downloads. Pinned by digest: iOS refuses an unpinned
# download, and nobody should run a model that is not the one the app was
# tested with.
MODEL_URL = ("https://huggingface.co/Qwen/Qwen2.5-0.5B-Instruct-GGUF"
             "/resolve/main/qwen2.5-0.5b-instruct-q4_k_m.gguf")
MODEL_SHA256 = "74a4da8c9fdbcd15bd1f6d01d621410d31c6fc00986f5eb687824e7b93d7a9db"
MODEL_BYTES = 491400032
MODEL_KEY = "lingo-tutor-qwen2.5-0.5b-q4km"
_MODEL_PATH = "lingoTutorModelPath"

_engine = None
# The server said it has no cloud model; asked again next launch.
_cloudMissing = False
_downloading = None


def choose(systemReady, localSupported, modelDownloaded, cloudAllowed):
    """The partner to use, from what this device has."""
    if systemReady:
        return SYSTEM
    if localSupported and modelDownloaded:
        return LOCAL
    if cloudAllowed:
        return CLOUD
    return SCRIPTED


def engine():
    """The partner, chosen now."""
    global _engine
    kind = choose(_systemReady(), LocalLlmClient.isSupported(), modelPath() is not None,
                  prefs.cloudTutor() and not _cloudMissing)
    if _engine is not None and _engine.kind() == kind:
        return _engine
    if kind == SYSTEM:
        _engine = LlmTutor(LlmClient.system(), SYSTEM)
    elif kind == LOCAL:
        _engine = LlmTutor(LlmClient.local(modelPath()).setContextSize(2048), LOCAL)
    elif kind == CLOUD:
        _engine = CloudTutor()
    else:
        _engine = ScriptedTutor()
    return _engine


def describe(kind):
    """Who is answering, in words, for the conversation screen."""
    if kind == SYSTEM:
        return "On-device AI"
    if kind == LOCAL:
        return "Downloaded AI, on this phone"
    if kind == CLOUD:
        return "Cloud AI"
    return "Practice partner"


def _systemReady():
    try:
        return SystemLlmClient.getStatus(SystemLlmFeature.CHAT).isAvailable()
    except Exception:
        return False


def canDownload():
    """Whether offering the download makes sense: the device can run it and
    has no better model of its own."""
    return LocalLlmClient.isSupported() and not _systemReady() and modelPath() is None


def downloading():
    return _downloading is not None


def modelPath():
    """Where the downloaded model is, or None when it is not."""
    path = Preferences.get(_MODEL_PATH, "")
    if not path or not FileSystemStorage.getInstance().exists(path):
        return None
    return path


def onWifiOrUnknown():
    """Whether the device is on Wi-Fi as far as it will say: true when it
    cannot tell, and the download screen asks instead."""
    if not WiFi.isInfoSupported():
        return True
    ssid = WiFi.getCurrentSSID()
    return ssid is not None and len(ssid) > 0


def download(done):
    """Fetches the model. ``done`` runs on the EDT with True once it is in
    place, False when the download failed."""
    global _downloading
    if _downloading is not None:
        return

    def fetched(source):
        global _downloading, _engine
        _downloading = None
        Preferences.set(_MODEL_PATH, source.getPath())
        _engine = None
        telemetry.modelDownloaded(True)
        done(True)

    def failed(error):
        global _downloading
        _downloading = None
        telemetry.modelDownloaded(False)
        done(False)

    _downloading = ModelCache.fetch(MODEL_URL, MODEL_KEY, MODEL_SHA256).ready(fetched).except_(failed)


def forgetModel():
    """Deletes the downloaded model, to give the space back."""
    global _engine
    path = modelPath()
    if path is not None:
        FileSystemStorage.getInstance().delete(path)
    Preferences.delete(_MODEL_PATH)
    _engine = None


def _cloudUnavailable():
    global _cloudMissing, _engine
    _cloudMissing = True
    _engine = None


class LlmTutor:
    """A partner run by a language model on the device: the operating
    system's own or the one the app downloaded. Nothing the learner says
    leaves the phone."""
    # The turns sent: a small model's context is short, and the scenario
    # needs only the last few.
    RECENT = 12

    def __init__(self, client, kind):
        self._client = client
        self._kind = kind

    def kind(self):
        return self._kind

    def reply(self, languageTag, level, scenario, turns, said, failed):
        request = (ChatRequest.builder()
                   .addMessage(ChatMessage.system(TutorPrompt.system(languageTag, level, scenario)))
                   .maxTokens(160)
                   .temperature(0.7))
        if not turns:
            request.addMessage(ChatMessage.user(TutorPrompt.OPENING))
        for turn in turns[max(0, len(turns) - LlmTutor.RECENT):]:
            request.addMessage(ChatMessage.assistant(turn.text()) if turn.role() == "assistant"
                               else ChatMessage.user(turn.text()))

        def answered(response):
            parts = TutorPrompt.split(response.getText())
            if len(parts[0]) == 0:
                failed("The tutor had nothing to say. Try again.")
            else:
                said(parts[0], parts[1])

        self._client.chat(request.build()).ready(answered).except_(
            lambda error: failed("The tutor could not answer: " + str(error.getMessage())))


class CloudTutor:
    """A partner run by a cloud model, through the Lingo server. Only for a
    learner who turned it on in Settings: what they say is sent to the server
    and on to the model's provider."""

    def kind(self):
        return CLOUD

    def reply(self, languageTag, level, scenario, turns, said, failed):
        def answered(answer):
            if not answer.available():
                # The server has no model configured: the scripted partner
                # keeps the lesson going.
                _cloudUnavailable()
                ScriptedTutor().reply(languageTag, level, scenario, turns, said, failed)
            else:
                said(answer.text(), answer.correction())

        api.learn().tutor(TutorRequestDto(languageTag, level, scenario, list(turns)),
                          Net.to(answered, lambda status, message: failed(message)))


_SPANISH = [
    "¡Hola! Bienvenido. ¿Qué te pongo hoy?",
    "Muy bien. ¿Y para beber?",
    "Perfecto. ¿Algo más?",
    "Ahora mismo te lo traigo. ¿Eres de aquí?",
    "¡Qué bien! ¿Te gusta la ciudad?",
    "Me alegro. ¡Que aproveche!",
]
_FRENCH = [
    "Bonjour ! Qu'est-ce que je vous sers ?",
    "Très bien. Et avec ça ?",
    "Parfait. Vous êtes en vacances ?",
    "C'est super. Vous aimez Paris ?",
    "Moi aussi ! Vous avez visité le Louvre ?",
    "Bonne journée !",
]
_ENGLISH = [
    "Hello! What can I get you today?",
    "Great choice. Anything to drink?",
    "Perfect. Are you visiting?",
    "Lovely. How do you like it here?",
    "Glad to hear it. Enjoy your day!",
]


class ScriptedTutor:
    """A partner with no model at all: a short scripted exchange in the
    lesson's language. It is what a device with no model, no download and no
    cloud opt-in gets -- and the simulator, and the tests -- so a
    conversation lesson always runs, if less freely."""

    def kind(self):
        return SCRIPTED

    def reply(self, languageTag, level, scenario, turns, said, failed):
        lines = scriptedLines(languageTag)
        answered = 0
        for turn in turns:
            if turn.role() == "assistant":
                answered += 1
        said(lines[min(answered, len(lines) - 1)], "")


def scriptedLines(languageTag):
    if languageTag is not None and languageTag.startswith("es"):
        return _SPANISH
    if languageTag is not None and languageTag.startswith("fr"):
        return _FRENCH
    return _ENGLISH
