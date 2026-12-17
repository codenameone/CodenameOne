# Python twin of analytics-java-011.
from java.com.codename1.analytics.invite import InviteAttribution, InviteListener, Invites


# tag::analytics-java-011[]
class _InviteEvents(InviteListener):
    def inviteReceived(self, attribution):
        # attribution.getCampaign(), getCode(), getPayload()
        if Invites.MATCH_APP_CLIP == attribution.getMatchType():
            # An iOS App Clip received the link and handed the code
            # over. Exact, like every other match type.
            pass

    def attributionUnavailable(self, reason):
        # The ordinary outcome: most installs are not invited.
        pass


def check_for_invite():
    Invites.setInviteListener(_InviteEvents())
    Invites.checkForInvite()
# end::analytics-java-011[]
