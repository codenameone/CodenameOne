# Python twin of the-components-of-codename-one-java-139.
from java.com.codename1.components import FloatingActionButton
from java.com.codename1.ui import FontImage


def snippet(form):
    # tag::the-components-of-codename-one-java-139[]
    fab = FloatingActionButton.createFAB(FontImage.MATERIAL_ADD)
    fab.createSubFAB(FontImage.MATERIAL_PEOPLE, "")
    fab.createSubFAB(FontImage.MATERIAL_IMPORT_CONTACTS, "")
    fab.bindFabToContainer(form.getContentPane())
    # end::the-components-of-codename-one-java-139[]
