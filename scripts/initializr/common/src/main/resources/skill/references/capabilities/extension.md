# com.codename1.extension

Public API in `com.codename1.extension` and its subpackages.

`name | also known as | where (import / goal / tool / MCP server) | what it does | see`

BrowserExtension | browser extension, Chrome extension, web extension, Firefox add-on, Edge add-on, Manifest V3, toolbar badge, extension popup, chrome.runtime | com.codename1.extension.BrowserExtension | The application's side of its companion browser extension. | 
com.codename1.extension |  | com.codename1.extension | Browser extensions for Codename One web applications. | 
com.codename1.extension.spi |  | com.codename1.extension.spi | The platform seam of the com.codename1.extension API. | 
ExtensionBridge |  | com.codename1.extension.spi.ExtensionBridge | Carries messages from the framework to an installed browser extension. | 
Guide | guided tour, walkthrough, coach marks, onboarding tour, product tour, step-by-step guide on another website, Shepherd, Intro.js | com.codename1.extension.Guide | A walk-through of a task on another web site, run by the browser extension. | 
GuideListener |  | com.codename1.extension.GuideListener | Follows a running Guide. | 
GuideSession |  | com.codename1.extension.GuideSession | A running Guide, returned by BrowserExtension.startGuide(Guide, GuideListener). | 
GuideStep |  | com.codename1.extension.GuideStep | One step of a Guide: what to tell the user, what to point at, and which values the step collects. | 
Locator | element locator, getByRole, getByText, getByLabel, Playwright locator, selector, XPath | com.codename1.extension.Locator | Finds an element on a page a Guide runs on. | 
