# Python twin of push-notifications-java-002 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.push import PushMessage


def snippet():
    # tag::push-notifications-java-002[]
    message = (PushMessage.builder()
            .title("Order shipped")
            .body("Order 4815 is on its way")
            .deepLink("myapp://orders/4815")
            .imageUrl("https://example.com/orders/4815.png")
            .collapseKey("order-4815")
            .ttlSeconds(3600)
            .data("orderId", "4815")
            .build())
    # end::push-notifications-java-002[]
    return message
