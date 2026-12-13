# Python twin of ai-and-speech-java-024 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.ai import PromptTemplate


def snippet():
    # tag::ai-and-speech-java-024[]
    t = PromptTemplate.of(
        "Translate the following from {source} to {target}: {text}")
    t.put("source", "English")
    t.put("target", "French")
    t.put("text", "good morning")

    user = t.asUser()                    # wraps the rendered string
    # end::ai-and-speech-java-024[]
