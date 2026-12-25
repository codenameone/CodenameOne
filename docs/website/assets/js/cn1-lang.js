(() => {
  // The reader's language track: "java" (Java and Kotlin, the root pages) or
  // "python" (everything under /python/). A page under a track prefix sets it;
  // a generic page (home, blog, pricing) shows the remembered one. Nothing is
  // redirected: the track only chooses which variant of shared content shows.
  const KEY = "cn1-lang-track";
  const TRACKS = ["java", "python"];
  const JAVA_ROOTS = ["/developer-guide/", "/javadoc/", "/backend/javadoc/", "/how-do-i/",
    "/getting-started/", "/download/", "/cn1libs/", "/build-tools/", "/demo-", "/demos/"];

  function stored() {
    try { const v = localStorage.getItem(KEY); return TRACKS.includes(v) ? v : null; }
    catch (_) { return null; }
  }
  function remember(track) {
    try { localStorage.setItem(KEY, track); } catch (_) { /* private window */ }
  }
  function fromPath() {
    const p = location.pathname;
    if (p === "/python" || p.startsWith("/python/")) return "python";
    if (p === "/java" || p.startsWith("/java/")) return "java";
    // The Java track's own pages at the root: their track is theirs, never
    // the remembered one (generate_lunr_index.py JAVA_ONLY_PREFIXES).
    if (JAVA_ROOTS.some(r => p.startsWith(r))) return "java";
    return null;
  }

  // The Playground is one page for both; a link to it names the language of its code,
  // which is no reason to change what the reader chose for the rest of the site.
  const asked = location.pathname.startsWith("/playground/")
    ? new URLSearchParams(location.search).get("lang") : null;
  const pageTrack = document.documentElement.dataset.cn1Track || fromPath();
  const track = pageTrack || (TRACKS.includes(asked) ? asked : null) || stored() || "java";
  if (pageTrack) remember(pageTrack);
  document.documentElement.dataset.cn1ActiveTrack = track;

  function apply(t) {
    document.querySelectorAll("[data-cn1-track-homes]").forEach(el => {
      try {
        const home = JSON.parse(el.dataset.cn1TrackHomes)[t];
        if (home) el.setAttribute("href", home);
      } catch (_) { /* keep the rendered link */ }
    });
    document.querySelectorAll("[data-cn1-lang-show]").forEach(el => {
      el.hidden = el.dataset.cn1LangShow !== t;
    });
    document.querySelectorAll("[data-cn1-lang]").forEach(el => {
      el.classList.toggle("is-active", el.dataset.cn1Lang === t);
    });
  }
  apply(track);

  document.addEventListener("click", e => {
    const el = e.target.closest("[data-cn1-lang]");
    if (!el || !TRACKS.includes(el.dataset.cn1Lang)) return;
    remember(el.dataset.cn1Lang);
    if (!el.getAttribute("href")) { e.preventDefault(); apply(el.dataset.cn1Lang); }
  });

  window.cn1LangTrack = () => document.documentElement.dataset.cn1ActiveTrack;
})();
