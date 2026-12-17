# Python twin of ai-and-speech-java-017.
from java.com.codename1.ai import StreamingListener
from java.com.codename1.io import Log
from java.java.lang import StringBuilder


class _Deltas(StreamingListener):
    def __init__(self, buffer, streaming):
        self.buffer = buffer
        self.streaming = streaming

    def onContentDelta(self, delta):
        self.buffer.append(delta)
        self.streaming.appendText(delta)

    def onToolCallDelta(self, index, id, name, argumentsFragment):
        pass

    def onUsage(self, usage):
        pass

    def onError(self, t):
        Log.e(t)


# tag::ai-and-speech-java-017[]
def snippet(chatView, openai, req):
    buffer = StringBuilder()

    # Open the assistant bubble first. appendToLastMessage() writes to
    # whichever bubble is newest, which is nothing at all on a fresh view
    # and the user's own message once one has been added.
    streaming = chatView.beginAssistantStream()

    def on_ready(resp):
        # getUsage() is null when the provider omits token accounting, which
        # OpenAI-compatible endpoints commonly do.
        if resp.getUsage() is not None:
            Log.p("Total tokens: " + str(resp.getUsage().getTotalTokens()))

    openai.chatStream(req, _Deltas(buffer, streaming)).ready(on_ready)
# end::ai-and-speech-java-017[]
