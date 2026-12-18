# Python twin of backend-signin-call.
from java.com.codename1.io.rest import Rest


def snippet(SERVER, show):
    # tag::backend-signin-call[]
    # No header to add: the authorizer covers every request under its base URL.
    def on_notes(response):
        if response.getResponseCode() == 200:
            show(response.getResponseData())

    Rest.get(SERVER + "/api/notes").acceptJson().fetchAsJsonMap(on_notes)

    # A blocking call waits through the renewal too.
    profile = Rest.get(SERVER + "/api/me").getAsString()
    # end::backend-signin-call[]
