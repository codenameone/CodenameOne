# Python twin of ai-and-speech-java-016 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.ai import ChatMessage, ChatRequest
from java.com.codename1.io import Log
from java.com.codename1.ui import Dialog


def snippet(openai):
    # tag::ai-and-speech-java-016[]
    req = (ChatRequest.builder()
           # No model named: the request uses the client's default, which
           # LlmClient#setDefaultModel sets and the simulator's Ollama
           # redirect sets for you. Naming a cloud model here would ask a
           # local server for one it has never heard of.
           .addMessage(ChatMessage.system("Reply in haiku."))
           .addMessage(ChatMessage.user("Describe a Codename One app."))
           .temperature(0.7)
           .maxTokens(200)
           .build())

    def onReply(resp):
        Dialog.show("Reply", resp.getText(), "OK", None)

    def onError(err):
        Log.e(err)

    openai.chat(req).ready(onReply).except_(onError)
    # end::ai-and-speech-java-016[]
