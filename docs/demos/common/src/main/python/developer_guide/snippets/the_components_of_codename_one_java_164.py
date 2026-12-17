# Python twin of the-components-of-codename-one-java-164 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.components import InfiniteScrollAdapter, MultiButton
from java.com.codename1.ui import EncodedImage, FontImage, Form, URLImage
from java.com.codename1.ui.layouts import BoxLayout
from java.com.codename1.ui.plaf import UIManager


def fetchPropertyData(town):
    # stands in for the application's own listing service: a list of maps
    return []


def snippet():
    # tag::the-components-of-codename-one-java-164[]
    hi = Form("InfiniteScrollAdapter", BoxLayout(BoxLayout.Y_AXIS))

    s = UIManager.getInstance().getComponentStyle("MultiLine1")
    p = FontImage.createMaterial(FontImage.MATERIAL_PORTRAIT, s)
    placeholder = EncodedImage.createFromImage(p.scaled(p.getWidth() * 3, p.getHeight() * 3), False)  # <1>

    def fetchMore():  # <2>
        data = fetchPropertyData("Leeds")  # <3>
        if data is None:  # the fetch failed, so there is nothing more to add
            InfiniteScrollAdapter.addMoreComponents(hi.getContentPane(), [], False)
            return
        cmps = []
        for currentListing in data:
            if currentListing is None:  # <4>
                InfiniteScrollAdapter.addMoreComponents(hi.getContentPane(), [], False)
                return
            thumb_url = currentListing.get("thumb_url")
            guid = currentListing.get("guid")
            summary = currentListing.get("summary")
            cmp = MultiButton(summary)
            cmp.setIcon(URLImage.createToStorage(placeholder, guid, thumb_url))
            cmps.append(cmp)
        # a Python list converts to the Component[] that addMoreComponents takes
        InfiniteScrollAdapter.addMoreComponents(hi.getContentPane(), cmps, len(data) > 0)  # <5>

    InfiniteScrollAdapter.createInfiniteScroll(hi.getContentPane(), fetchMore, True)  # <6>
    hi.show()
    # end::the-components-of-codename-one-java-164[]
