# Python twin of the-components-of-codename-one-java-067.
from java.com.codename1.ui import Display, Font, FontImage, Form, Slider
from java.com.codename1.ui.geom import Dimension
from java.com.codename1.ui.layouts import BoxLayout, FlowLayout
from java.com.codename1.ui.plaf import Border, Style


def snippet():
    # tag::the-components-of-codename-one-java-067[]
    def initStarRankStyle(s, star):
        s.setBackgroundType(Style.BACKGROUND_IMAGE_TILE_BOTH)
        s.setBorder(Border.createEmpty())
        s.setBgImage(star)
        s.setBgTransparency(0)

    def createStarRankSlider():
        starRank = Slider()
        starRank.setEditable(True)
        starRank.setMinValue(0)
        starRank.setMaxValue(10)
        fnt = Font.createTrueTypeFont("native:MainLight", "native:MainLight").derive(
            Display.getInstance().convertToPixels(5, True), Font.STYLE_PLAIN)
        s = Style(0xffff33, 0, fnt, 0)
        fullStar = FontImage.createMaterial(FontImage.MATERIAL_STAR, s).toImage()
        s.setOpacity(100)
        s.setFgColor(0)
        emptyStar = FontImage.createMaterial(FontImage.MATERIAL_STAR, s).toImage()
        initStarRankStyle(starRank.getSliderEmptySelectedStyle(), emptyStar)
        initStarRankStyle(starRank.getSliderEmptyUnselectedStyle(), emptyStar)
        initStarRankStyle(starRank.getSliderFullSelectedStyle(), fullStar)
        initStarRankStyle(starRank.getSliderFullUnselectedStyle(), fullStar)
        starRank.setPreferredSize(Dimension(fullStar.getWidth() * 5, fullStar.getHeight()))
        return starRank

    def showStarPickingForm():
        hi = Form("Star Slider", BoxLayout(BoxLayout.Y_AXIS))
        hi.add(FlowLayout.encloseCenter(createStarRankSlider()))
        hi.show()
    # end::the-components-of-codename-one-java-067[]
