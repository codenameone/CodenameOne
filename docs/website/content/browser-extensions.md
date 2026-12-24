---
title: Put Your App in Every Browser, Safari Included
url: /browser-extensions/
layout: product
description: "Build browser extensions for Chrome, Edge, Firefox and Safari from one Java project. The popup is an ordinary form, permissions are worked out from your code, and guides walk users through other websites."
keywords:
- browser extension in Java
- Safari web extension
- cross-browser extension
- Manifest V3 Java
product:
  eyebrow: Browser extensions
  sub: "Write the extension in Java, with the components and the CSS of your app. One project covers Chrome, Edge, Firefox, and Safari on the Mac and the iPhone."
  ctas:
  - label: Create a project
    href: /initializr/
    event: ext-hero-project
  - label: Read the guide
    href: /developer-guide/#_browser_extensions
    event: ext-hero-guide
    variant: secondary
  visual:
    img: /blog/media-1225/extension-guide-1.png
    alt: A guide panel on a web page, with a button highlighted
    caption: A guide from an extension, on a made-up developer portal.
  tldr:
  - big: 4 browsers
    text: "Chrome, Edge, Firefox and Safari, plus the rest of the Chromium family, from one project."
  - big: iPhone too
    text: "The extension ships inside your iOS and Mac app, signed with it."
  - big: No manifest
    text: "The build reads your code and asks for the permissions it uses."
  - big: Other tabs
    text: "Read a page, point at a button, and walk the user through it."
  sections:
  - kind: split
    eyebrow: Guides
    title: Hold your customer's hand on somebody else's site
    sub: "\"Go to your provider and create a key\" is where customers give up."
    body: "A guide highlights the button to press, waits for the result, reads the value off the page, and collects the file. The user does the clicking and reviews everything before it's sent to your app."
    visual:
      img: /blog/media-1225/extension-guide-2.png
      alt: The second step of a guide, with a value read from the page
  - kind: split
    reverse: true
    eyebrow: User interface
    title: Your popup is a form you already know how to write
    sub: "The same components, layouts and CSS as the rest of your app."
    body: "Options pages and side panels work the same way. The background code answers context menus, alarms, shortcuts, messages and page events, in Java."
    visual:
      img: /blog/media-1225/extension-popup.png
      alt: A reading list popup written in Java
      phone: true
  - kind: split
    eyebrow: Safari
    title: The browser other extensions skip
    sub: "Safari takes an extension only inside a signed app. You have one."
    body: "Build your app for the Mac or the iPhone and the extension goes in with it. The certificate wizard creates its identifiers and profiles along with the app's."
    visual:
      lang: text
      code: |-
        Web build    MyApp-extension.zip     Chrome, Edge, Firefox
        Mac build    MyApp.app, extension in  Safari on the Mac
        iOS build    MyApp.ipa, extension in  Safari on iPhone and iPad
      caption: Three builds of one project.
  - kind: cards
    eyebrow: Ideas
    title: What an extension adds to an app
    cards:
    - title: Save from any page
      text: "Recipes, products, articles, leads: one click, and your server has it on every device."
    - title: Read the page
      text: Take the order total, the address or the ticket number without retyping it.
    - title: Stay in sight
      text: A badge in the toolbar with the number that matters.
    - title: Finish the setup
      text: A guide for the step that loses you customers.
    detail: |-
      - An extension written in Java extends `ExtensionApplication`. The web build writes a Manifest V3 zip beside the web app, for the Chrome Web Store, Edge Add-ons and addons.mozilla.org.
      - A web app written in Java, Kotlin or Python can have a companion extension, with a badge, guides, and its widgets and live activities in the popup.
      - Firefox 128 or newer, and iOS 15 or newer for Safari.
      - You name the sites the extension may touch. A pattern that matches every site fails the build, because that permission scares users and slows down the review.
      - Safari needs an app around the extension, so a project that is only an extension builds for the other browsers.
    detail_title: How it works
  final:
    title: Be on a shelf your rivals forgot
    text: "Extension galleries are small stores full of people with a problem to solve right now."
    ctas:
    - label: Create a project
      href: /initializr/
      event: ext-final-project
    - label: More places to ship
      href: /app-distribution/
      event: ext-final-dist
      variant: secondary
---
{{< post-link path="/blog/build-a-browser-extension" text="Build a browser extension that runs in Safari too" >}} tells how we ended up here, with the code.
