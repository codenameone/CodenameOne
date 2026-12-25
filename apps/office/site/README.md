# Quantum Office website

The marketing site for Quantum Office: six static pages (`index.html`,
`tutorials.html`, `faq.html`, `storage.html`, `self-host.html`, `privacy.html`),
one stylesheet (`site.css`), one small script for the light/dark toggle
(`theme.js`) and the app icon (`icon.svg`, copied from
`apps/office/common/icon.svg`).

The site is served at the root of an Office server, with the web app at `app/`
on the same server; the "Open web app" links point there. The marketing
screenshots, `shots/site-*.png`, are kept in this folder: the real web app with
sample files open, shot in light and dark. Every other screenshot is read from
`shots/<scene>-<light|dark>-<desktop|phone>.png`, which the server build copies
from `apps/office/common/src/main/resources/usage/shots/`. Those are not kept
here, so a plain static host shows them as broken images unless they are copied
into `shots/` beside the pages. Keep the `site-` prefix on anything added here,
so it can never collide with a guide screenshot of the same name.

There is no build step and nothing is loaded from another site: no fonts, CDNs,
analytics or trackers. The pages follow the system light/dark setting, and the
toggle overrides it and remembers the choice in the browser. Without JavaScript
the toggle is hidden and the system setting applies.

## Preview

Open `index.html` in a browser, or serve the folder:

```bash
cd apps/office/site
python3 -m http.server 8000
# then open http://localhost:8000/
```

## Deploy

Copy the folder's files to any static host (an object storage bucket, a CDN, or
an Office server's static directory). All links are relative, so the site works
at the root of a domain or under a path.

If the host sends a Content Security Policy, `script-src 'self'` is enough for
the toggle. The one inline script in each page's `<head>` only applies a saved
theme before the first paint; if a policy blocks it, `theme.js` applies it after
the page loads.

## Editing

- `.css` and `.js` files carry the full Codename One license header, which
  `scripts/check-copyright-headers.sh` checks. HTML files carry the one-line
  notice after the doctype.
- Colors are tokens on `:root` in `site.css`, redefined for dark mode both under
  `prefers-color-scheme` and under `[data-theme="dark"]`. Inline illustrations
  use the `p-*` and `k-*` classes so they follow the theme.
- Each screenshot is a `<picture>` whose dark `<source>` carries `data-dark`;
  `theme.js` points that source at the theme the toggle picked. Give every
  image its real `width`/`height` (`sips -g pixelWidth -g pixelHeight`).
- Tutorials follow the in-app guide's task text
  (`apps/office/common/src/main/resources/usage/tasks.md`); change them together.
- Keep claims to what the product does today. Store and download links go in
  the `#get` section of `index.html` once they exist.
