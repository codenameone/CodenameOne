# Python twin of ai-and-speech-java-020 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.ai import ChatMessage, ChatRequest, ImagePart


def snippet(receiptBytes):
    # tag::ai-and-speech-java-020[]
    photo = ImagePart(receiptBytes, "image/jpeg")
    msg = ChatMessage.userWithImage(
        "Extract the line items from this receipt.", photo)

    req = (ChatRequest.builder()
           # No model named: the client's default applies, and the
           # simulator's Ollama redirect sets that for you. This request
           # carries an image, so whichever default is in play has to
           # accept one -- the redirect's own default is text-only, so
           # point cn1.ai.ollamaModel at a vision-capable model to run
           # this locally.
           .addMessage(msg)
           .build())
    # end::ai-and-speech-java-020[]
