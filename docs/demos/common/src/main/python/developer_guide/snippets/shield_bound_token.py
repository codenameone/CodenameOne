# Python twin of shield-bound-token (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.security.shield import AppShield


def snippet(payload, sha256, sendToMyBackend):
    # tag::shield-bound-token[]
    # The digest travels in the token, so a token lifted off this request and
    # replayed on another one does not verify against the other one's body.
    AppShield.fetchToken(sha256(payload)).ready(lambda token: sendToMyBackend(token.getValue()))
    # end::shield-bound-token[]
