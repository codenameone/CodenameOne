# Python twin of desktop-windows-java-012 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.ui import Desktop
from java.com.codename1.ui.events import WindowEvent


def snippet(w, rememberWindowGeometry, auditWindowEvent):
    # tag::desktop-windows-java-012[]
    def on_window_event(evt):
        we = evt
        if we.getType() == WindowEvent.Type.Resized:
            rememberWindowGeometry(we.getSource())
    w.addWindowListener(on_window_event)

    # Every window, from one place
    Desktop.getInstance().addWindowListener(lambda evt: auditWindowEvent(evt))
    # end::desktop-windows-java-012[]
