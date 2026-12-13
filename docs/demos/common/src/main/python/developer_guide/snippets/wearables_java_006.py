# Python twin of wearables-java-006 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.surfaces import WidgetKind, WidgetSize


def snippet():
    # tag::wearables-java-006[]
    # A complication is a widget in a watch family, published from the same timeline.
    steps = (WidgetKind("steps")
            .setDisplayName("Steps")
            .addSupportedSize(WidgetSize.WATCH_CIRCULAR)
            .addSupportedSize(WidgetSize.WATCH_RECTANGULAR))
    # end::wearables-java-006[]
    return steps
