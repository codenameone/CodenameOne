# Python twin of the-components-of-codename-one-java-140.
from java.com.codename1.components import FloatingActionButton
from java.com.codename1.ui import Button, Component, FontImage, Form, TextField


def snippet():
    # tag::the-components-of-codename-one-java-140[]
    hi = Form("Badge")

    chat = Button("Chat")
    FontImage.setMaterialIcon(chat, FontImage.MATERIAL_CHAT, 7)

    badge = FloatingActionButton.createBadge("33")
    hi.add(badge.bindFabToContainer(chat, Component.RIGHT, Component.TOP))

    changeBadgeValue = TextField("33")

    def onChange(i, ii):
        badge.setText(changeBadgeValue.getText())
        badge.getParent().revalidate()
    changeBadgeValue.addDataChangedListener(onChange)
    hi.add(changeBadgeValue)

    hi.show()
    # end::the-components-of-codename-one-java-140[]
