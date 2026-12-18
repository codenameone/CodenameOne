# Python twin of the-components-of-codename-one-java-015.
from java.com.codename1.components import InteractionDialog
from java.com.codename1.ui import Button, Display, Label
from java.com.codename1.ui.layouts import BorderLayout


def snippet():
    # tag::the-components-of-codename-one-java-015[]
    dlg = InteractionDialog("Hello")
    dlg.setLayout(BorderLayout())
    dlg.add(BorderLayout.CENTER, Label("Hello Dialog"))
    close = Button("Close")
    close.addActionListener(lambda ee: dlg.dispose())
    dlg.addComponent(BorderLayout.SOUTH, close)
    pre = dlg.getContentPane().getPreferredSize()
    displayWidth = Display.getInstance().getDisplayWidth()
    dialogWidth = max(pre.getWidth() + pre.getWidth() // 6, displayWidth * 2 // 3)
    dlg.show(0, 0, displayWidth - dialogWidth, 0)
    # end::the-components-of-codename-one-java-015[]
