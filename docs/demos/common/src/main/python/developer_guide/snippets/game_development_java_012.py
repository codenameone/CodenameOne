# Python twin of game-development-java-012 (scripts/developer-guide/guide_languages.rb).


def snippet(sfx, onEffectFinished):
    # tag::game-development-java-012[]
    if sfx.isVoiceCompletionSupported():
        sfx.setVoiceListener(lambda voiceId: onEffectFinished(voiceId))
    # end::game-development-java-012[]
