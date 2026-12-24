# Quantum Office website

The marketing site for Quantum Office: four static pages (`index.html`,
`storage.html`, `self-host.html`, `privacy.html`), one stylesheet (`site.css`),
one small script for the light/dark toggle (`theme.js`) and the app icon
(`icon.svg`, copied from `apps/office/common/icon.svg`).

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
- Keep claims to what the product does today. Store and download links go in
  the `#get` section of `index.html` once they exist.
