# Python twin of backend-signin-leeway.


def snippet(authorizer):
    # tag::backend-signin-leeway[]
    # Renew a token that has less than two minutes left.
    authorizer.setRefreshLeeway(120)
    # end::backend-signin-leeway[]
