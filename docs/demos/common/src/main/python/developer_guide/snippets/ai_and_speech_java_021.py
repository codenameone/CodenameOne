# Python twin of ai-and-speech-java-021 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.ai import EmbeddingRequest


def snippet(openai):
    # tag::ai-and-speech-java-021[]
    req = (EmbeddingRequest.builder()
           # Embeddings need an embedding model, and the client carries a
           # single default that is normally a chat one -- so name it here.
           # Against a local Ollama, name an embedding model you pulled.
           .model("text-embedding-3-small")
           .addInput("a cat sat on the mat")
           .addInput("a feline rested on the rug")
           .build())

    def onEmbeddings(resp):
        v0 = resp.getData().get(0).getVector()
        v1 = resp.getData().get(1).getVector()
        # Compute cosine similarity, persist to Storage, etc.

    openai.embed(req).ready(onEmbeddings)
    # end::ai-and-speech-java-021[]
