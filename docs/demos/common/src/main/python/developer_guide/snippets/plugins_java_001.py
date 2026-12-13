# Python twin of plugins-java-001 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.plugin.event import IsGalleryTypeSupportedEvent
from java.com.codename1.ui import Display


def actionPerformed(evt):
    # tag::plugins-java-001[]
    if isinstance(evt, IsGalleryTypeSupportedEvent):
        if evt.getType() == Display.GALLERY_VIDEO:
            # answer instead of the platform, and stop the dispatch
            evt.setPluginEventResponse(True)
            evt.consume()
    # end::plugins-java-001[]
