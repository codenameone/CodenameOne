# Python twin of ai-and-speech-java-001 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.ai import LlmClient


def snippet(apiKey):
    # tag::ai-and-speech-java-001[]
    # OpenAI (also drives Ollama, vLLM, llama.cpp, and other
    # OpenAI-compatible endpoints).
    openai = LlmClient.openai(apiKey)

    # Local Ollama on the default port (http://localhost:11434).
    ollama = LlmClient.ollama("llama3.2")

    # Any OpenAI-compatible endpoint (Together, Groq, Fireworks, vLLM, null).
    together = LlmClient.localOpenAiCompatible(
        "https://api.together.xyz/v1",
        apiKey,
        "meta-llama/Llama-3.3-70B-Instruct-Turbo")

    # Anthropic and Google Gemini, both via their OpenAI-compatible
    # endpoints. The wire format is identical; only the base URL,
    # default model, and auth differ.
    anthropic = LlmClient.anthropic(apiKey)
    gemini = LlmClient.gemini(apiKey)
    # end::ai-and-speech-java-001[]
