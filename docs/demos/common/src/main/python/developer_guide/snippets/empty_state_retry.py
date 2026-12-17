# Python twin of empty-state-retry.
from java.com.codename1.components import EmptyState
from java.com.codename1.ui import FontImage, Form
from java.com.codename1.ui.layouts import BorderLayout


def snippet():
    # tag::empty-state-retry[]
    form = Form("Orders", BorderLayout(BorderLayout.CENTER_BEHAVIOR_CENTER))
    form.add(BorderLayout.CENTER, EmptyState(FontImage.MATERIAL_CLOUD_OFF, "Can't load orders",
            "Check your connection and try again.")
            .setAction("Retry", lambda e: print("Retry tapped")))
    form.show()
    # end::empty-state-retry[]
