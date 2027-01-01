# Python twin of ai-and-speech-response-schema (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.ai import ChatMessage, ChatRequest


def snippet():
    # tag::ai-and-speech-response-schema[]
    req = (ChatRequest.builder()
           .responseJsonSchema('{"type":"object","properties":{'
                               '"city":{"type":"string"},'
                               '"size":{"type":"string","enum":["small","large"]}},'
                               '"required":["city","size"],'
                               '"additionalProperties":false}')
           .addMessage(ChatMessage.user("Describe Tel Aviv"))
           .build())
    # end::ai-and-speech-response-schema[]
