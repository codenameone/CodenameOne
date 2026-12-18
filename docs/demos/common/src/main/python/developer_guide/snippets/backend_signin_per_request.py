# Python twin of backend-signin-per-request.
from java.com.codename1.io import RequestAuthorizer
from java.com.codename1.io.rest import Rest


def snippet(other, SERVER, show):
    # tag::backend-signin-per-request[]
    # Another authorizer for one request.
    Rest.get("https://partner.example.org/feed").authorizer(other).fetchAsString(lambda r: show(r))

    # No authorizer for one request, not even the default.
    (Rest.get(SERVER + "/api/public/status")
         .authorizer(RequestAuthorizer.NONE)
         .fetchAsString(lambda r: show(r)))

    # A header you set yourself always wins.
    Rest.get(SERVER + "/api/notes").bearer("a-token-from-elsewhere").fetchAsString(lambda r: show(r))
    # end::backend-signin-per-request[]
