# Python twin of miscellaneous-features-java-031 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.ui import FontImage
from java.com.codename1.ui.layouts import BorderLayout


def snippet(f, accr, addEntry):
    # tag::miscellaneous-features-java-031[]
    f.getToolbar().addMaterialCommandToRightBar("", FontImage.MATERIAL_ADD, lambda e: addEntry(accr))
    addEntry(accr)
    f.add(BorderLayout.CENTER, accr)
    f.show()
    # end::miscellaneous-features-java-031[]
