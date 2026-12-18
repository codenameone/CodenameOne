# Python twin of ai-and-speech-java-027 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.ai import ChatMessage, ChatRequest, LlmChatBinding


def snippet(view, client):
    # tag::ai-and-speech-java-027[]
    LlmChatBinding.bind(view,
                        # The proxy client from the credentials section, not
                        # LlmClient.openai(apiKey): a shipped build must not carry the
                        # provider key on the device.
                        client,
                        # The template's messages are sent ahead of the conversation on
                        # every request, so this is where a system prompt belongs.
                        # build() also rejects an empty message list.
                        ChatRequest.builder()
                        .addMessage(ChatMessage.system("You are a helpful assistant."))
                        .build())
    # end::ai-and-speech-java-027[]
