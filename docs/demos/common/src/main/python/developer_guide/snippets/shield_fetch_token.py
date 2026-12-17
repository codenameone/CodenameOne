# Python twin of shield-fetch-token (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.io import Log
from java.com.codename1.security.shield import AppShield


def snippet(sendToMyBackend):
    # tag::shield-fetch-token[]
    pending = AppShield.fetchToken()
    pending.ready(lambda token: sendToMyBackend(token.getValue()))

    def onSucess(error):
        status = error.getStatus()
        Log.p("AppShield: no token (" + status.getId() + ")")
    pending.except_(onSucess)
    # end::shield-fetch-token[]
