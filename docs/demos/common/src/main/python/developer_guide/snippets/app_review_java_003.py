# Python twin of app-review-java-003.
from java.com.codename1.appreview import AppReview, FeedbackListener


class _Backend:
    # stands in for the application's own feedback service
    def submitFeedback(self, rating, text):
        pass


def snippet(myBackend=_Backend()):
    # tag::app-review-java-003[]
    class _Feedback(FeedbackListener):
        def lowRating(self, rating):
            # return true to present your own feedback UI and suppress the
            # built-in e-mail composer
            return False

        def feedback(self, rating, text):
            # called with the free text the user typed in the built-in composer
            myBackend.submitFeedback(rating, text)

    AppReview.getInstance().setFeedbackListener(_Feedback())
    # end::app-review-java-003[]
    return None
