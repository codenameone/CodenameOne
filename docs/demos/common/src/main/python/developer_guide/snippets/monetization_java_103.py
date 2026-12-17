# Python twin of monetization-java-103 (scripts/developer-guide/guide_languages.rb).


def snippet():
    # tag::monetization-java-103[]
    SKU_WORLD_1_MONTH = "com.codename1.world.month"
    SKU_WORLD_1_YEAR = "com.codename1.world.year"

    # Both periods of the same subscription group. Every Purchase method that
    # asks about status or expiry takes the whole group, so keeping them in
    # one array is what makes the later listings read the way they do.
    PRODUCTS = [SKU_WORLD_1_MONTH, SKU_WORLD_1_YEAR]

    # There is deliberately no Purchase field here. Receipts are cached on the
    # instance and loaded from storage the first time one is asked for, while
    # the synchronization that refreshes them is static and may be running on
    # an instance the port created. A held instance therefore keeps answering
    # from the snapshot it loaded; a fresh getInAppPurchase() reads what the
    # last completed synchronization persisted. It is a storage read, not a
    # network call.
    # end::monetization-java-103[]
