# Python twin of shield-other-transports (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.io import WebSocket
from java.com.codename1.security.shield import AppShield


def snippet(browser, token):
    # tag::shield-other-transports[]
    # BrowserComponent: the INITIAL navigation only. Requests the loaded page makes
    # itself are invisible to the framework and cannot be given a token or pinned.
    headers = AppShield.headersFor("https://api.mybank.example/statement")
    browser.setURL("https://api.mybank.example/statement", headers)

    # WebSocket: the handshake carries the token. Emitted on Android, desktop,
    # Windows and Linux; silently dropped on iOS and in the browser, whose platform
    # sockets expose no way to add a header.
    (WebSocket.build("wss://api.mybank.example/stream")
            .header("X-CN1-Attest", token)
            .connect())
    # end::shield-other-transports[]
