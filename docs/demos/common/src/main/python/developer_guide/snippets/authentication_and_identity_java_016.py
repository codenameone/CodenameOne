# Python twin of authentication-and-identity-java-016.


def snippet(client):
    # tag::authentication-and-identity-java-016[]
    def on_tokens(tokens):
        if tokens is None:
            # No saved tokens, or they expired and we have no refresh token.
            client.authorize()
        else:
            # Reuse `tokens.getAccessToken()` -- still valid (refreshed if needed).
            pass

    client.refreshIfExpired(60).ready(on_tokens)
    # end::authentication-and-identity-java-016[]
