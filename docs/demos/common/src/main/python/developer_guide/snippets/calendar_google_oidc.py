# Python twin of calendar-google-oidc (Calendar-Integration.asciidoc).
from java.com.codename1.calendar import CalendarManager, CalendarSource, GoogleCalendarSource, OidcCalendarTokenProvider
from java.com.codename1.io.oidc import OidcClient


def snippet(clientId, redirectUri):
    # tag::calendar-google-oidc[]
    def on_discover(oidc):
        (oidc.setClientId(clientId)
                .setRedirectUri(redirectUri)
                .setScopes(GoogleCalendarSource.SCOPE_CALENDAR,
                           GoogleCalendarSource.SCOPE_TASKS))

        def on_tokens(tokens):
            google = GoogleCalendarSource(OidcCalendarTokenProvider(oidc, tokens))
            CalendarManager.getInstance().registerSource(google)

        oidc.authorize().ready(on_tokens)

    OidcClient.discover("https://accounts.google.com").ready(on_discover)
    # end::calendar-google-oidc[]
