# Python twin of ai-and-speech-java-028.
from java.com.codename1.ai import ChatMessage, ChatRequest, ImagePart, StreamingListener
from java.com.codename1.capture import Capture
from java.com.codename1.io import FileSystemStorage, Util
from java.com.codename1.media import TextToSpeech
from java.java.lang import StringBuilder


def read_all_bytes(path):
    # Helper outside the guide's region: the photo's bytes from the path the
    # capture reports. Returns None when the file cannot be read.
    stream = FileSystemStorage.getInstance().openInputStream(path)
    return Util.readInputStream(stream)


class _Deltas(StreamingListener):
    def __init__(self, full, streaming):
        self.full = full
        self.streaming = streaming

    def onContentDelta(self, d):
        self.full.append(d)
        # Append to the bubble this capture opened: a second photo
        # started mid-stream would otherwise take this text.
        self.streaming.appendText(d)

    def onToolCallDelta(self, index, id, name, argumentsFragment):
        pass

    def onUsage(self, usage):
        pass

    def onError(self, t):
        pass


# tag::ai-and-speech-java-028[]
def snippet(chatView, client):
    def on_photo(evt):
        # A cancelled capture arrives as a null event or a null source
        # depending on the port, and reading either would fail rather than
        # simply returning the user to the app.
        if evt is None or not isinstance(evt.getSource(), str):
            return
        path = evt.getSource()
        data = read_all_bytes(path)
        if data is None or len(data) == 0:
            # Nothing to describe. Sending an empty ImagePart produces a
            # data URL with no payload, which the provider rejects.
            return
        img = ImagePart(data, "image/jpeg")

        # No model named here: the request uses whatever default the
        # client carries. Whichever it is, it has to accept images.
        req = ChatRequest.builder().addMessage(
            ChatMessage.userWithImage("Describe the photo in one sentence.", img)).build()

        chatView.addMessage(req.getMessages().get(0))
        streaming = chatView.beginAssistantStream()
        full = StringBuilder()

        def on_ready(resp):
            TextToSpeech.speak(full.toString())

        # The same proxy client as the credentials sample above: on a device
        # LlmClient.openai(apiKey) would need the billable provider key to be
        # present here, which is exactly what that section says not to do.
        client.chatStream(req, _Deltas(full, streaming)).ready(on_ready)

    Capture.capturePhoto(on_photo)
# end::ai-and-speech-java-028[]
