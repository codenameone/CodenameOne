# Python twin of ai-and-speech-java-019 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.ai import ChatMessage, ChatRequest, ResponseFormat


def snippet():
    # tag::ai-and-speech-java-019[]
    req = (ChatRequest.builder()
           # No model named: the client's default applies, and the
           # simulator's Ollama redirect sets that for you. Naming a
           # cloud model asks a local server for one it lacks.
           .responseFormat(ResponseFormat.JSON_OBJECT)
           .addMessage(ChatMessage.system(
               "Return a JSON object with keys city and population."))
           .addMessage(ChatMessage.user("Tel Aviv"))
           .build())
    # end::ai-and-speech-java-019[]
