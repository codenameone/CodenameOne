# Python twin of webrtc-hangup (scripts/developer-guide/guide_languages.rb).


def hangup(pc, media, remoteView):
    # tag::webrtc-hangup[]
    pc.close()
    media.release()
    if remoteView is not None:
        remoteView.release()
    # end::webrtc-hangup[]
