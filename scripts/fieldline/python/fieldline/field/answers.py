"""What the server answers about a day and a job, looked at before it is used.

The page of a network that wants a password first reads as an answer with
nothing in it. It is a failure, not a day without work or a job that is gone."""
from java.com.codename1.appkit import Net

NOBODY = "Could not reach the server. Check your connection."


def job(ok, failed):
    """A callback that hands a whole job to ``ok``."""
    def got(answer):
        if answer is not None and answer.id() and answer.checklist() is not None:
            ok(answer)
        else:
            failed(0, NOBODY)

    return Net.to(got, failed)


def day(ok, failed):
    """A callback that hands a whole day to ``ok``."""
    def got(answer):
        if answer is not None and answer.me() is not None and answer.me().id() and answer.jobs() is not None:
            ok(answer)
        else:
            failed(0, NOBODY)

    return Net.to(got, failed)
