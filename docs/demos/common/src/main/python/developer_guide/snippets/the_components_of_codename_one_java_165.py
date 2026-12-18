# Python twin of the-components-of-codename-one-java-165.
from java.com.codename1.components import MultiButton
from java.com.codename1.ui import EncodedImage, FontImage, Form, InfiniteContainer, URLImage
from java.com.codename1.ui.layouts import BorderLayout
from java.com.codename1.ui.plaf import UIManager


def fetchPropertyData(city):
    # stands in for the application's data source: one dict per listing
    return [{"thumb_url": "https://example.com/" + city + "/1.jpg", "guid": "1",
             "summary": "A listing in " + city}]


def snippet():
    # tag::the-components-of-codename-one-java-165[]
    class LeedsListings(InfiniteContainer):
        def __init__(self, placeholder):
            super().__init__()
            self.pageNumber = 1
            self.placeholder = placeholder

        def fetchComponents(self, index, amount):
            if index == 0:
                # a pull to refresh asks for the start of the list again
                self.pageNumber = 1
            data = fetchPropertyData("Leeds")
            if data is None:
                # the fetch failed, so there is nothing more to add
                return None
            cmps = [None] * len(data)
            for i in range(len(cmps)):
                currentListing = data[i]
                if currentListing is None:
                    return None
                thumb_url = currentListing.get("thumb_url")
                guid = currentListing.get("guid")
                summary = currentListing.get("summary")
                cmps[i] = MultiButton(summary)
                cmps[i].setIcon(URLImage.createToStorage(self.placeholder, guid, thumb_url))
            return cmps

    hi = Form("InfiniteContainer", BorderLayout())
    s = UIManager.getInstance().getComponentStyle("MultiLine1")
    p = FontImage.createMaterial(FontImage.MATERIAL_PORTRAIT, s)
    placeholder = EncodedImage.createFromImage(p.scaled(p.getWidth() * 3, p.getHeight() * 3), False)
    ic = LeedsListings(placeholder)
    hi.add(BorderLayout.CENTER, ic)
    hi.show()
    # end::the-components-of-codename-one-java-165[]
