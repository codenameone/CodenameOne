# Python twin of analytics-java-010 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.analytics.invite import InviteRequest, Invites


def snippet():
    # tag::analytics-java-010[]
    invite = Invites.create(InviteRequest.create()
                            .campaign("spring")
                            .channel("share_sheet")
                            .title("Join me")
                            .description("I am using this and thought of you.")
                            .build())
    Invites.share(invite, "Come and try this with me")
    # end::analytics-java-010[]
