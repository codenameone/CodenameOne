# Python twin of component-selector-java-001 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.ui import Button, ComponentSelector, FontImage


def snippet():
    # tag::component-selector-java-001[]
    # ...

    slide_up = (ComponentSelector.select(Button("Slide Up"))  # <1>
                .setIcon(FontImage.MATERIAL_EXPAND_LESS)  # <2>
                .addActionListener(lambda e:  # <3>
                                   ComponentSelector.select(e)  # <4>
                                   .getParent()  # <5>
                                   .find(">*")  # <6>
                                   .slideUpAndWait(1000)  # <7>
                                   .slideDownAndWait(1000))  # <8>
                .asComponent(Button))  # <9>
    # end::component-selector-java-001[]
