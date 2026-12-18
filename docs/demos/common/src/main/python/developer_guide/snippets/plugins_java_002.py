# Python twin of plugins-java-002 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.ui import CN


def snippet(galleryPlugin):
    # tag::plugins-java-002[]
    support = CN.getPluginSupport()
    p = galleryPlugin
    support.registerPlugin(p)
    # ... later, when the plugin should stop taking part
    support.deregisterPlugin(p)
    # end::plugins-java-002[]
