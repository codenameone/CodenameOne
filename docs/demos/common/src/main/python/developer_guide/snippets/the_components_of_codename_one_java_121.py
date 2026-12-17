# Python twin of the-components-of-codename-one-java-121.
from java.com.codename1.components import ImageViewer
from java.com.codename1.ui import AutoCompleteTextField, Display, EncodedImage, Form, Image, Label, URLImage
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout
from java.com.codename1.ui.list import ListCellRenderer


# tag::the-components-of-codename-one-java-121[]
def snippet():
    characters = ["Tyrion Lannister", "Jaime Lannister", "Cersei Lannister", "Daenerys Targaryen",
                  "Jon Snow", "Petyr Baelish", "Jorah Mormont", "Sansa Stark", "Arya Stark", "Theon Greyjoy"
                  # snipped the rest for clarity
                  ]

    current = Form("AutoComplete", BoxLayout.y())

    ac = AutoCompleteTextField(characters)

    size = Display.getInstance().convertToPixels(7)
    placeholder = EncodedImage.createFromImage(Image.createImage(size, size, 0xffcccccc), True)

    actors = ["Peter Dinklage", "Nikolaj Coster-Waldau", "Lena Headey"]  # <1>
    pictures = [
        URLImage.createToStorage(placeholder, "tyrion", "http://i.lv3.hbo.com/assets/images/series/game-of-thrones/character/s5/tyrion-lannister-512x512.jpg"),
        URLImage.createToStorage(placeholder, "jaime", "http://i.lv3.hbo.com/assets/images/series/game-of-thrones/character/s5/jamie-lannister-512x512.jpg"),
        URLImage.createToStorage(placeholder, "cersei", "http://i.lv3.hbo.com/assets/images/series/game-of-thrones/character/s5/cersei-lannister-512x512.jpg"),
    ]

    ac.setCompletionRenderer(CompletionRenderer(characters, actors, pictures, placeholder))
    current.add(ac)

    current.show()


class CompletionRenderer(ListCellRenderer):
    def __init__(self, characters, actors, pictures, placeholder):
        super().__init__()
        self.characters = characters
        self.actors = actors
        self.pictures = pictures
        self.placeholder = placeholder
        self.focusLabel = Label()  # <2>
        self.line1 = Label(characters[0])
        self.line2 = Label(actors[0])
        self.icon = Label(pictures[0])
        self.selection = BorderLayout.center(BoxLayout.encloseY(self.line1, self.line2)).add(BorderLayout.EAST, self.icon)

    def getListCellRendererComponent(self, list, value, index, isSelected):
        for i in range(len(self.characters)):
            if self.characters[i] == value:
                self.line1.setText(self.characters[i])
                if len(self.actors) > i:
                    self.line2.setText(self.actors[i])
                    self.icon.setIcon(self.pictures[i])
                else:
                    self.line2.setText("")  # <3>
                    self.icon.setIcon(self.placeholder)
                break
        return self.selection

    def getListFocusComponent(self, list):
        return self.focusLabel
# end::the-components-of-codename-one-java-121[]
