"""A short list of choices in a sheet from the bottom."""
from java.com.codename1.ui import Button, Dialog
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout

from plaza.ui import lang


def show(title, labels, picked):
    """``picked(index)`` hears the chosen row."""
    dialog = Dialog(lang.tr(title))
    dialog.setLayout(BoxLayout.y())
    for i in range(len(labels)):
        choice = Button(lang.tr(labels[i]), "PzSheetRow")
        choice.setName("pick-" + str(i))
        choice.addActionListener(lambda e, i=i: (dialog.dispose(), picked(i)))
        dialog.add(choice)
    cancel = Button(lang.tr("Cancel"), "PzSheetCancel")
    cancel.setName("pick-cancel")
    cancel.addActionListener(lambda e: dialog.dispose())
    dialog.add(cancel)
    dialog.showStretched(BorderLayout.SOUTH, True)
