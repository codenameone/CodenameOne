# Python twin of ai-and-speech-system-llm (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.ai import ChatMessage, ChatRequest, LlmClient, SystemLlmClient, SystemLlmFeature
from java.com.codename1.io import Log
from java.com.codename1.ui import Label


def snippet():
    # tag::ai-and-speech-system-llm[]
    answer = Label()
    if SystemLlmClient.getStatus(SystemLlmFeature.CHAT).isAvailable():
        llm = LlmClient.system()
        (llm.chat(ChatRequest.builder()
                         .addMessage(ChatMessage.system("Answer in one sentence."))
                         .addMessage(ChatMessage.user("What is a monad?"))
                         .build())
                .ready(lambda r: answer.setText(r.getText())).except_(lambda err: Log.e(err)))
    # end::ai-and-speech-system-llm[]
