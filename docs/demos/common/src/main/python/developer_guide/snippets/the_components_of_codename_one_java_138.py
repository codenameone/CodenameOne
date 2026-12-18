# Python twin of the-components-of-codename-one-java-138.
from java.com.codename1.components import FloatingActionButton, ToastBar
from java.com.codename1.ui import FontImage


def snippet(form):
    # tag::the-components-of-codename-one-java-138[]
    fab = FloatingActionButton.createFAB(FontImage.MATERIAL_ADD)
    fab.addActionListener(lambda e: ToastBar.showErrorMessage("Not implemented yet..."))
    fab.bindFabToContainer(form.getContentPane())
    # end::the-components-of-codename-one-java-138[]
