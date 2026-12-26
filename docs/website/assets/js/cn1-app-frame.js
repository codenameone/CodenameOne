// The page around an app that fills the viewport: keeps the frame's height and theme in
// step with the site, points the frame at the app, and holds the loading screen until the
// app has painted. Inlined by layouts/partials/app-frame.html.
window.cn1AppFrame = function (options) {
  var body = document.body;
  var root = document.documentElement;
  var id = options.id;
  var frame = document.getElementById("cn1-" + id + "-frame");
  var loader = document.getElementById("cn1-" + id + "-loader");
  var siteHeader = document.querySelector(".header");
  var mediaQuery = window.matchMedia ? window.matchMedia("(prefers-color-scheme: dark)") : null;
  var themeClass = "cn1-" + id + "-dark";

  function syncHeight() {
    var h = siteHeader ? siteHeader.offsetHeight : 76;
    root.style.setProperty("--cn1-appframe-header-height", h + "px");
  }

  function syncTheme() {
    var pref = "";
    try {
      pref = localStorage.getItem("pref-theme") || "";
    } catch (e) {
      pref = "";
    }
    var dark = pref === "dark" || (pref !== "light"
      && (body.classList.contains("dark") || !!(mediaQuery && mediaQuery.matches)));
    body.classList.toggle("cn1-appframe-dark", dark);
    // The app inside polls this page's body for the class with its own name.
    body.classList.toggle(themeClass, dark);
    // The app is on this origin, so it shares this storage. Its own loading
    // screen reads this key before it paints (the javascript.splash.* hints
    // make it follow the key); without it, a visitor who chose the dark site
    // on a light OS got a white screen while the app started.
    try {
      localStorage.setItem("cn1.splashAppearance", dark ? "dark" : "light");
    } catch (e) {
      // Storage blocked: the app's loading screen follows the OS instead.
    }
  }

  root.classList.add("cn1-appframe-page-html");
  body.classList.add("cn1-appframe-page-body");
  syncHeight();
  syncTheme();
  window.addEventListener("resize", syncHeight);
  document.addEventListener("click", function (evt) {
    if (evt.target && evt.target.id === "theme-toggle") {
      window.requestAnimationFrame(syncTheme);
    }
  });
  if (mediaQuery && mediaQuery.addEventListener) {
    mediaQuery.addEventListener("change", syncTheme);
  } else if (mediaQuery && mediaQuery.addListener) {
    mediaQuery.addListener(syncTheme);
  }
  if (window.MutationObserver) {
    new MutationObserver(syncTheme).observe(body, {
      attributes: true,
      attributeFilter: ["class"]
    });
  }
  if (!frame || !loader) {
    return;
  }

  var loaderHidden = false;
  var factTimer = 0;
  function hideLoader() {
    if (loaderHidden) {
      return;
    }
    loaderHidden = true;
    if (factTimer) {
      window.clearInterval(factTimer);
    }
    loader.classList.add("done");
  }

  // Something to read while the app downloads.
  var facts = [];
  try {
    facts = JSON.parse(loader.getAttribute("data-facts")) || [];
  } catch (e) {
    facts = [];
  }
  var factEl = document.getElementById("cn1-" + id + "-fact");
  var reduceMotion = window.matchMedia && window.matchMedia("(prefers-reduced-motion: reduce)").matches;
  if (factEl && facts.length > 1 && !reduceMotion) {
    var factIndex = 0;
    factTimer = window.setInterval(function () {
      factEl.classList.add("swap");
      window.setTimeout(function () {
        factIndex = (factIndex + 1) % facts.length;
        factEl.textContent = facts[factIndex];
        factEl.classList.remove("swap");
      }, 280);
    }, 3600);
  }

  // The loader stays until the app has painted its first, already themed form
  // ("cn1-<id>-ui-ready"). Giving up a few seconds after the frame's document
  // loaded uncovered the app's own loading screen half way through on a slow
  // connection. "cn1-app-ready" is the port's generic signal that a form is up:
  // if the app's own message never follows it, the form is still better than a
  // loader. The last timer only keeps a broken load from hiding behind an
  // endless animation.
  window.addEventListener("message", function (evt) {
    if (evt.source !== frame.contentWindow || !evt.data) {
      return;
    }
    if (evt.data.type === "cn1-" + id + "-ui-ready") {
      window.requestAnimationFrame(hideLoader);
    } else if (evt.data.type === "cn1-app-ready") {
      window.setTimeout(hideLoader, 2000);
    } else if (options.onMessage) {
      options.onMessage(evt);
    }
  });
  window.setTimeout(hideLoader, 60000);
  frame.src = frame.getAttribute("data-src");
};
