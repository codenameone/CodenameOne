# Python twin of component-selector-java-007 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.ui import Button, ComponentSelector, FontImage, Label
from java.com.codename1.ui.animations import CommonTransitions


def snippet():
    # tag::component-selector-java-007[]
    def on_replace(e):
        siblings = ComponentSelector.select(e).getParent().find(">*")  # <1>

        def to_label(c):  # <2>
            return (ComponentSelector.select(Label("Replacement"))  # <3>
                    .putClientProperty("origComponent", c)  # <4>
                    .asComponent())

        replaced = siblings.replaceAndWait(to_label, CommonTransitions.createFade(1000))  # <5>

        def restore(c):
            orig = c.getClientProperty("origComponent")
            if orig is not None:
                c.putClientProperty("origComponent", None)
                return orig  # <6>
            return c

        replaced.replaceAndWait(restore, CommonTransitions.createCover(CommonTransitions.SLIDE_HORIZONTAL, False, 1000))  # <7>

    replace = (ComponentSelector.select(Button("Replace Fade/Slide"))
               .setIcon(FontImage.MATERIAL_REDEEM)
               .addActionListener(on_replace)
               .asComponent(Button))
    # end::component-selector-java-007[]
