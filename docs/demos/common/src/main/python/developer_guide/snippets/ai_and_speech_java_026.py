# Python twin of ai-and-speech-java-026.
from java.com.codename1.ai import ChatMessage, ChatRequest, StreamingListener
from java.com.codename1.components import ChatView
from java.com.codename1.io import Log
from java.com.codename1.ui import Form
from java.com.codename1.ui.layouts import BorderLayout
from java.java.util import ArrayList


class _Deltas(StreamingListener):
    def __init__(self, streaming):
        self.streaming = streaming

    def onContentDelta(self, d):
        self.streaming.appendText(d)

    def onToolCallDelta(self, index, id, name, argumentsFragment):
        pass

    def onUsage(self, usage):
        pass

    def onError(self, t):
        pass


# tag::ai-and-speech-java-026[]
def snippet(client):
    chat = Form("Assistant", BorderLayout())
    view = ChatView()
    chat.add(BorderLayout.CENTER, view)

    view.addMessage(ChatMessage.assistant("How can I help?"))

    # One request at a time. A second send while the first is still
    # streaming builds its request without the first reply, and the two
    # completions then append to the history in whatever order they finish,
    # producing turns like user A, user B, assistant B, assistant A.
    sending = [False]

    def on_send(e):
        if sending[0]:
            return
        sending[0] = True
        text = view.getInput().getText()
        view.getInput().clear()
        view.addMessage(ChatMessage.user(text))
        view.setTypingIndicatorVisible(True)

        # Snapshot the history before opening the assistant bubble. The view
        # records streamed text as it arrives, so completed replies are
        # already in there; the one thing to leave out is the empty
        # placeholder that beginAssistantStream() is about to append.
        #
        # No model named: the client's default applies, and the simulator's
        # Ollama redirect sets that for you.
        req = ChatRequest.builder().messages(ArrayList(view.getHistory())).build()

        # Append to the bubble this send opened, not to whichever is
        # newest: a second send while this one is still streaming
        # would otherwise divert this response into that bubble.
        streaming = view.beginAssistantStream()

        def on_ready(resp):
            sending[0] = False
            view.setTypingIndicatorVisible(False)

        def on_error(err):
            # Without this the indicator stays up for good on a failure, and
            # the guard above would block every later send.
            sending[0] = False
            view.setTypingIndicatorVisible(False)
            Log.e(err)

        # The proxy client from the credentials section: on a device
        # LlmClient.openai(apiKey) would need the billable provider key to
        # be present there, which that section says not to do.
        client.chatStream(req, _Deltas(streaming)).ready(on_ready).except_(on_error)

    view.setOnSend(on_send)
    chat.show()
# end::ai-and-speech-java-026[]
