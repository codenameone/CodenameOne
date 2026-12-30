package com.codenameone.developerguide.advancedtopics;

import com.codename1.ui.CN;

// tag::appProperties[]
class AppPropertiesSnippet {
    String ordersUrl() {
        return CN.getProperty("orders.url", "https://www.example.com");
    }
}
// end::appProperties[]
