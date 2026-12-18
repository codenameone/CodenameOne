# Python twin of graphics-java-075.
from java.com.codename1.ui import EncodedImage, FontImage, Form
from java.com.codename1.ui.layouts import BorderLayout
from java.com.codename1.ui.list import DefaultListModel, MultiList
from java.com.codename1.ui.plaf import UIManager


def createListEntry(a: str, b: str, c: str) -> dict:
    return {}


def snippet():
    # tag::graphics-java-075[]
    s = UIManager.getInstance().getComponentStyle("Button")
    p = FontImage.createMaterial(FontImage.MATERIAL_PORTRAIT, s)
    placeholder = EncodedImage.createFromImage(p.scaled(p.getWidth() * 3, p.getHeight() * 4), False)

    hi = Form("MultiList", BorderLayout())

    data = []

    data.append(createListEntry("A Game of Thrones", "1996", "https://www.georgerrmartin.com/wp-content/uploads/2013/03/GOTMTI2.jpg"))
    data.append(createListEntry("A Clash Of Kings", "1998", "https://www.georgerrmartin.com/wp-content/uploads/2012/08/clashofkings.jpg"))
    data.append(createListEntry("A Storm Of Swords", "2000", "https://www.georgerrmartin.com/wp-content/uploads/2013/03/stormswordsMTI.jpg"))
    data.append(createListEntry("A Feast For Crows", "2005", "https://www.georgerrmartin.com/wp-content/uploads/2012/08/feastforcrows.jpg"))
    data.append(createListEntry("A Dance With Dragons", "2011", "https://georgerrmartin.com/gallery/art/dragons05.jpg"))
    data.append(createListEntry("The Winds of Winter", "2016 (please, please, please)", "https://www.georgerrmartin.com/wp-content/uploads/2013/03/GOTMTI2.jpg"))
    data.append(createListEntry("A Dream of Spring", "Ugh", "https://www.georgerrmartin.com/wp-content/uploads/2013/03/GOTMTI2.jpg"))

    model = DefaultListModel(data)
    ml = MultiList(model)
    ml.getUnselectedButton().setIconName("icon_URLImage")
    ml.getSelectedButton().setIconName("icon_URLImage")
    ml.getUnselectedButton().setIcon(placeholder)
    ml.getSelectedButton().setIcon(placeholder)
    hi.add(BorderLayout.CENTER, ml)
    hi.show()
    # end::graphics-java-075[]
