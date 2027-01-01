# Python twin of popup-menu.
from java.com.codename1.ui import Button, Command, Dialog
from java.com.codename1.ui.layouts import BoxLayout


# tag::popup-menu[]
def zoom_button():
    # A button that shows the current zoom and opens a menu of the others over itself.
    zoom = Button("100%")

    def on_zoom(e):
        menu = Dialog(BoxLayout.y())
        current = None
        for level in ("50%", "100%", "200%"):
            item = Button(Command(level))
            menu.add(item)
            if level == zoom.getText():
                current = item
        picked = menu.showPopupMenu(zoom, current)
        if picked is not None:
            zoom.setText(picked.getCommandName())

    zoom.addActionListener(on_zoom)
    return zoom
# end::popup-menu[]
