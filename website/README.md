# Ai'sHub website

The website of [Ai'sHub](https://github.com/official-hub-000/Ai-s-Hub): home page, showcase, how it works, and the docs. Built with [SolidJS](https://solidjs.com) and Vite.

## Help improve the docs

The docs are new and still need work: some pages are thin, some screenshots are missing, and the app keeps changing. If you use Ai'sHub and want to help, contributions are very welcome:

- **Add a guide** for something you figured out (a setup, a workflow, a fix for a problem), so the next person doesn't have to ask.
- **Fix or update a page** that's wrong, unclear or out of date with the app.
- **Add screenshots** where a picture helps: `pnpm shots` lists the ones pages already ask for.
- **Simplify** text that's hard to follow.

Every docs page has an **Edit this page on GitHub** link at the bottom, which is the quickest way to suggest a change. For bigger additions, fork this repository, add or edit pages in `src/content/docs/` (see [Writing docs](#writing-docs) below), and open a pull request. Not sure where something belongs? Ask in the [Discord](https://discord.gg/pJvvTDTc6G) or open an issue.

```bash
pnpm install
pnpm dev        # http://localhost:5173/aishub/
pnpm build      # static site in dist/
pnpm preview    # serve dist/ to check the build
pnpm images     # small copies of new screenshots in media/screens/
pnpm shots      # list the screenshots the docs ask for that don't exist yet
```

## Where things are

```
.
  index.html                  page shell, meta tags, theme script (runs before the first paint)
  vite.config.ts              base path, extra routes for the build
  plugins/
    docs.ts                   finds the docs pages, makes the sidebar + search index, writes one HTML file per route
    markdown.ts               Markdown -> HTML at build time (callouts, steps, screenshots, code colors)
  media/screens/              original screenshots (big)
  public/screens/480, 960/    small copies made by `pnpm images` (these are what the site loads)
  src/
    pages/                    Home, Showcase, HowItWorks, NotFound, docs/ (layout, page)
    components/               Header, Footer, ThemePicker, Search, Viewer, docs/ (blocks for .tsx pages)
    content/docs/             THE DOCS: one file per page
    lib/site.ts               links (GitHub, Discord, releases…) used everywhere
    lib/screens.ts            the screenshot list used by the home and showcase pages
    lib/theme.ts              the themes list
    styles/                   themes.css (colors), base.css, home.css, pages.css, docs.css
```

## Writing docs

Every `.md` file in `src/content/docs` is a page; every folder is a sidebar group. The number in front of a name sets the order and is left out of the URL:

```
src/content/docs/01-getting-started/02-installation.md  ->  /docs/getting-started/installation
```

Start each file with front matter:

```md
---
title: Install Ai'sHub
description: One line. Shown under the title, in search and in link previews.
sidebar: Installation   # optional, shorter sidebar name
draft: true             # optional, shows a "Draft" badge
---
```

Put a value in quotes if it contains `: `.

On top of normal Markdown you get callouts (`> [!TIP]`), numbered steps (`:::steps`), screenshots (`![Caption](/screens/name.webp "phone")`), galleries, cards, fold-outs and highlighted code with a copy button. The full guide, with examples, is a docs page: run `pnpm dev` and open **Docs → Writing these docs → Markdown guide** (`src/content/docs/13-writing-docs/01-markdown-guide.md`).

Need something Markdown can't do? Write the page as a `.tsx` Solid component instead. See `13-writing-docs/02-solid-pages.tsx`: front matter goes in a `/* --- … --- */` comment at the top, and `~/components/docs` has `Steps`, `Step`, `Shot`, `Callout`, `Gallery`, `Cards`, `Card` and `Code`.

`PLAN.md` is the plan for the whole docs: every page, what it covers and which app code it comes from, in phases. Pages still marked `draft: true` have placeholder text: write them from the plan, then remove `draft: true`.

## Screenshots

1. Put the screenshot in `media/screens/` (PNG, JPG or WebP).
2. Run `pnpm images`. It writes `public/screens/480/<name>.webp` and `public/screens/960/<name>.webp`.
3. Use it as `/screens/<name>.webp` in Markdown, or `<Shot src="<name>" />` in a `.tsx` page. The browser picks the size it needs.

Use `"phone"` for screenshots that already have a phone frame (like the current ones) and `"frame"` for plain screen captures.

**Screenshots that don't exist yet.** A page can ask for a screenshot before anyone has taken it: write it as usual, with a caption that says what to capture. The production build leaves a missing screenshot out completely (no broken image, no gap). `pnpm dev` shows a dashed "Screenshot needed" box instead, and a pill in the corner of docs pages hides them so you can see the page as readers will. Add the file to `media/screens/` and run `pnpm images`: the page picks it up without an edit. `pnpm shots` lists every missing one (`--md` for a checklist).

## Themes

Six themes plus "Match device": Midnight, Daylight, AMOLED, Nebula, Aurora and Sand. To add one, add a block to `src/styles/themes.css`, an entry to `src/lib/theme.ts`, and its name to the small script in `index.html`.

## The version badge

The "New vX is out" badge on the home page reads the app's `version.json` from the aishub repo (`site.versionJson` in `src/lib/site.ts`) in the browser, so it shows each new release without rebuilding this site.

## Fast on phones

- Only the home page is in the first download (about 34 KB of gzipped JS). Every other page and every docs page loads when opened.
- Markdown and code highlighting are done at build time: no Markdown or highlighter code runs in the browser.
- Screenshots come in two sizes, with set width and height so nothing jumps while they load.
- Animations only move or fade things (no layout work), the frosted header is desktop-only, sections below the fold skip rendering until they come near, and "reduce motion" is respected.

## Deploying

The site is published at **https://official-hub-000.github.io/Ai-s-Hub/**, the GitHub Pages of the Ai'sHub app repository ([official-hub-000/Ai-s-Hub](https://github.com/official-hub-000/Ai-s-Hub)). Its source stays here: the app repository's **Website** workflow (`.github/workflows/website.yml` there) checks out this repository, runs `pnpm build` and deploys `dist/`. `pnpm build` writes a static site with an `index.html` per page (so shared links open the right page and show the right preview) and a `404.html`. The base path `/aishub/` and the address in `.env` already match.

**Publishing:** after you push changes here, open the app repository on GitHub and run **Actions → Website → Run workflow**. A minute or two later the site is updated.

**One-time setup:** in the app repository, **Settings → Pages → Build and deployment → Source: GitHub Actions**.

This repository must stay public, so the app repository's workflow can check it out without a token.

**Another address:** to serve the site somewhere else (a custom domain, or another repository's Pages), build with `SITE_BASE=/` (or `/<repo>/`) and set `VITE_SITE_URL` in `.env` to the new address.

`public/google64cb7fc0d9f55b2e.html` is the Google Search Console verification file from the old site, kept so the verification still works.
