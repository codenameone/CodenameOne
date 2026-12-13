# Python twin of vault-secret (scripts/developer-guide/guide_languages.rb).
from java.java.util import Arrays


def snippet(vault, token, useToken):
    # tag::vault-secret[]
    vault.putSecret("api.token", token)

    def onSecret(value):
        useToken(value)
        # The caller owns the characters and can clear them; a String could not be.
        Arrays.fill(value, "\0")

    vault.getSecret("api.token").ready(onSecret)
    # end::vault-secret[]
