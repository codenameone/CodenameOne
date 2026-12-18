# Python twin of skeleton-list.
from java.com.codename1.components import EmptyState, MultiButton, Skeleton
from java.com.codename1.ui import Container, FontImage, Form
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout
from java.com.codename1.ui.util import UITimer


def snippet():
    # tag::skeleton-list[]
    form = Form("Orders", BorderLayout())
    list = Container(BoxLayout.y())
    list.add(Skeleton.rows(5))
    form.add(BorderLayout.CENTER, list)
    form.show()

    # Stands in for a network call that answers after 2 seconds.
    def onAnswer():
        orders = ["Order #101", "Order #102", "Order #103"]
        list.removeAll()
        if len(orders) == 0:
            list.add(EmptyState(FontImage.MATERIAL_INBOX, "No orders yet",
                                "Orders you place show up here."))
        for order in orders:
            list.add(MultiButton(order))
        list.animateLayout(200)

    UITimer.timer(2000, False, form, onAnswer)
    # end::skeleton-list[]
