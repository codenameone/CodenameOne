# Python twin of ai-and-speech-java-025 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.ai import LlmClient
from java.com.codename1.security import SecureStorage


def snippet():
    # tag::ai-and-speech-java-025[]
    # Your server keeps the provider key and proxies the calls. The device
    # holds only a short-lived, user-scoped token for your own endpoint, so
    # a stolen one expires and can be revoked for that user alone.
    sessionTokenFromServer = "token issued by your server at sign-in"
    store = SecureStorage.getInstance()
    saved = store.set("ai.session.token", sessionTokenFromServer)

    # Treat the store as a cache, not as the source of truth. When the write
    # fails -- no secure storage on this port, or the keychain refused it --
    # reading back gives either nothing or the previous, now expired, token.
    # The one just issued is the good one, so use it and let persistence be
    # best effort.
    token = store.get("ai.session.token") if saved else sessionTokenFromServer
    if token is None:
        token = sessionTokenFromServer
    client = LlmClient.localOpenAiCompatible(
        "https://api.example.com/ai/v1", token, "gpt-6-luna")
    # end::ai-and-speech-java-025[]
