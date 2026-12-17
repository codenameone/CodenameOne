# Python twin of the-components-of-codename-one-java-093.
from java.com.codename1.components import SpanButton, SpanLabel
from java.com.codename1.ui import Display, EncodedImage, Form, Image, Label, Toolbar, URLImage
from java.com.codename1.ui.layouts import BoxLayout
from java.com.codename1.ui.plaf import Style


def snippet():
    # tag::the-components-of-codename-one-java-093[]
    Toolbar.setGlobalToolbar(True)

    hi = Form("Toolbar", BoxLayout(BoxLayout.Y_AXIS))
    placeholder = EncodedImage.createFromImage(Image.createImage(hi.getWidth(), hi.getWidth() // 5, 0xffff0000), True)
    background = URLImage.createToStorage(placeholder, "400px-AGameOfThrones.jpg",
        "http://awoiaf.westeros.org/images/thumb/9/93/AGameOfThrones.jpg/400px-AGameOfThrones.jpg")
    background.fetch()
    stitle = hi.getToolbar().getTitleComponent().getUnselectedStyle()
    stitle.setBgImage(background)
    stitle.setBackgroundType(Style.BACKGROUND_IMAGE_SCALED_FILL)
    stitle.setPaddingUnit(Style.UNIT_TYPE_DIPS, Style.UNIT_TYPE_DIPS, Style.UNIT_TYPE_DIPS, Style.UNIT_TYPE_DIPS)
    stitle.setPaddingTop(15)
    credit = SpanButton("This excerpt is from A Wiki Of Ice And Fire. Please check it out by clicking here!")
    credit.addActionListener(lambda e: Display.getInstance().execute("http://awoiaf.westeros.org/index.php/A_Game_of_Thrones"))
    (hi.add(SpanLabel("A Game of Thrones is the first of seven planned novels in A Song of Ice and Fire, an epic fantasy series by American author George R. R. Martin. It was first published on 6 August 1996. The novel was nominated for the 1998 Nebula Award and the 1997 World Fantasy Award,[1] and won the 1997 Locus Award.[2] The novella Blood of the Dragon, comprising the Daenerys Targaryen chapters from the novel, won the 1997 Hugo Award for Best Novella. "))
        .add(Label("Plot introduction", "Heading"))
        .add(SpanLabel("A Game of Thrones is set in the Seven Kingdoms of Westeros, a land reminiscent of Medieval Europe. In Westeros the seasons last for years, sometimes decades, at a time.\n\n" +
            "Fifteen years prior to the novel, the Seven Kingdoms were torn apart by a civil war, known alternately as \"Robert's Rebellion\" and the \"War of the Usurper.\" Prince Rhaegar Targaryen kidnapped Lyanna Stark, arousing the ire of her family and of her betrothed, Lord Robert Baratheon (the war's titular rebel). The Mad King, Aerys II Targaryen, had Lyanna's father and eldest brother executed when they demanded her safe return. Her second brother, Eddard, joined his boyhood friend Robert Baratheon and Jon Arryn, with whom they had been fostered as children, in declaring war against the ruling Targaryen dynasty, securing the allegiances of House Tully and House Arryn through a network of dynastic marriages (Lord Eddard to Catelyn Tully and Lord Arryn to Lysa Tully). The powerful House Tyrell continued to support the King, but House Lannister and House Martell both stalled due to insults against their houses by the Targaryens. The civil war climaxed with the Battle of the Trident, when Prince Rhaegar was killed in battle by Robert Baratheon. The Lannisters finally agreed to support King Aerys, but then brutally... "))
        .add(credit))

    title = hi.getToolbar().getTitleComponent().createStyleAnimation("Title", 200)
    hi.getAnimationManager().onTitleScrollAnimation(title)
    hi.show()
    # end::the-components-of-codename-one-java-093[]
