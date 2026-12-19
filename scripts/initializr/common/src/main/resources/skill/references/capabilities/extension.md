# com.codename1.extension

Public API in `com.codename1.extension` and its subpackages.

`name | also known as | where (import / goal / tool / MCP server) | what it does | see`

BrowserExtension | browser extension, Chrome extension, web extension, Firefox add-on, Edge add-on, Manifest V3, toolbar badge, extension popup, chrome.runtime | com.codename1.extension.BrowserExtension | The application's side of its companion browser extension. | 
BrowserTab |  | com.codename1.extension.BrowserTab | A browser tab, as the extension sees it. | 
com.codename1.extension |  | com.codename1.extension | Browser extensions for Codename One web applications. | 
Extension | chrome.storage, chrome.alarms, chrome.contextMenus, chrome.notifications, chrome.tabs, chrome.action.setBadgeText, browser.storage, extension storage, optional host permissions | com.codename1.extension.Extension | The browser's extension APIs, for code running in an ExtensionApplication: storage, alarms, the toolbar badge, notifications, context menus, tabs, host permissions and messaging. | 
ExtensionApplication | Chrome extension in Java, write a browser extension, background service worker, background script, chrome.runtime.onInstalled, extension popup, options page, side panel, sidebar_action, WebExtension | com.codename1.extension.ExtensionApplication | The entry point of a browser extension written in Codename One. | 
ExtensionException |  | com.codename1.extension.ExtensionException | A browser extension call the browser refused: a missing permission, a closed tab, a page the extension cannot run on. | 
ExtensionMessage |  | com.codename1.extension.ExtensionMessage | A message delivered to ExtensionApplication.onMessage(ExtensionMessage). | 
ExtensionStorage |  | com.codename1.extension.ExtensionStorage | Extension storage: string values under string keys, shared by every part of the extension and kept across browser restarts. | 
Guide | guided tour, walkthrough, coach marks, onboarding tour, product tour, step-by-step guide on another website, Shepherd, Intro.js | com.codename1.extension.Guide | A walk-through of a task on another web site, run by the browser extension. | 
GuideListener |  | com.codename1.extension.GuideListener | Follows a running Guide. | 
GuideSession |  | com.codename1.extension.GuideSession | A running Guide, returned by BrowserExtension.startGuide(Guide, GuideListener). | 
GuideStep |  | com.codename1.extension.GuideStep | One step of a Guide: what to tell the user, what to point at, and which values the step collects. | 
Locator | element locator, getByRole, getByText, getByLabel, Playwright locator, selector, XPath | com.codename1.extension.Locator | Finds an element on a page a Guide runs on. | 
Page | content script, chrome.scripting.executeScript, DOM automation, read a web page, highlight an element, inject a panel into a page, MutationObserver | com.codename1.extension.Page | The document in one browser tab, driven from Java. | 
PageEvent |  | com.codename1.extension.PageEvent | Something that happened in a web page the extension drives; see Page.watch(String, Locator) and Page.showPanel(PagePanel). | 
PagePanel |  | com.codename1.extension.PagePanel | A small panel Page.showPanel(PagePanel) shows over a web page: a title, some text, labeled text fields and buttons. | 
