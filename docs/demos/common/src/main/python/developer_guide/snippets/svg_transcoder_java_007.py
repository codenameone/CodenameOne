# Python twin of svg-transcoder-java-007 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.io import Log
from java.com.codename1.ui import Display
from java.com.codename1.ui.util import Resources
from java.com.codename1.ui.events import AnimationEvent


def snippet():
    # tag::svg-transcoder-java-007[]
    img = Resources.getGlobalResources().getImage("juice.riv")

    def on_animation(ev):
        if ev.getType() == AnimationEvent.TYPE_OPEN_URL:
            Display.getInstance().execute(ev.getUrl())
        else:
            Log.p("Rive event " + str(ev.getName()) + " " + str(ev.getProperties()))

    img.addAnimationListener(on_animation)
    # end::svg-transcoder-java-007[]
