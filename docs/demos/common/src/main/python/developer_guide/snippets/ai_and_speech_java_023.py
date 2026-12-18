# Python twin of ai-and-speech-java-023 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.ai import ChatMessage, ChatRequest, ConversationStore


def snippet(openai):
    # tag::ai-and-speech-java-023[]
    store = ConversationStore("chat-history")
    history = store.load()        # empty list on first call

    history.add(ChatMessage.user("Hello"))
    resp = openai.chat(ChatRequest.builder().messages(history).build()).get()  # blocking helper, EDT-safe
    history.add(resp.getAssistantMessage())
    store.save(history)
    # end::ai-and-speech-java-023[]
