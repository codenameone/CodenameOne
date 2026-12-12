# Python twin of backend-signin-signout.


def snippet(authorizer, client):
    # tag::backend-signin-signout[]
    current = authorizer.getTokens()
    if current is not None and current.getRefreshToken() is not None:
        client.revoke(current.getRefreshToken())
    authorizer.signOut()
    # end::backend-signin-signout[]
