---
title: Themes
description: Light, dark or automatic, 25 built-in color themes, and your own themes made by an agent.
updated: 2.0.4-beta.2
---

Ai'sHub has a light theme and a dark theme in use at any time, and a mode that picks between them. Choose from 25 built-in themes, or have an agent make one for you.

**Where:** ☰ → **Settings** → **Themes**. Faster: ☰ → the **Themes** button (palette icon, next to **Settings**) opens a small theme panel over the app.

## Mode

### Color Theme

**Default:** **Dark**.

- **Auto (System)**: follows your phone. Light when the phone is light, dark when it's dark.
- **Light**: always the light theme.
- **Dark**: always the dark theme.

## Picking themes

![The Themes page in light mode: the Color Theme switch and the light theme gallery](/screens/themes_light.webp "phone")

Below the mode, the gallery has two lists:

- **Light theme**: used in Light mode, and by Auto when the system is light.
- **Dark theme**: used in Dark mode, and by Auto when the system is dark.

Tap a theme to use it; the one in use has a check mark (**In use**), and the default has a star. If you tap a dark theme while the mode is **Light** (or the other way round), the mode switches to match. The first themes in each list are the recommended ones, and the first is the default.

In the quick theme panel from the drawer, tap a theme to try it: the app changes behind the panel. Tap outside or **Close** when you're happy.

## Built-in themes

**Light**

| Theme | Look |
| :--- | :--- |
| **Porcelain** (default) | Ai'sHub's original clean light look with the amber accent |
| Lavender | Soft lilac with a violet accent |
| Sky | Crisp, airy light blue |
| Sakura | Soft cherry-blossom pink with a magenta accent |
| Mint | Fresh, clean light green |
| Linen | Warm minimal off-white with a burnt-orange accent |
| Paper | Warm sepia paper with a rust accent, easy on the eyes |
| Solarized Light | The classic low-glare cream palette |

**Dark**

| Theme | Look |
| :--- | :--- |
| **Midnight Aurora** (default) | Deep ink-blue midnight with luminous violet, aurora teal and rose accents |
| Amber Night | Ai'sHub's original warm dark look with the amber accent |
| Obsidian | Refined deep black with layered surfaces and a soft periwinkle glow |
| Graphite | Warm charcoal with a glowing amber accent |
| Midnight | Pure black for OLED screens, with an electric cyan accent |
| High Contrast | Maximum readability: white on black with bold yellow |
| Mocha | Cozy pastel dark: lavender, pink and sky on deep cocoa-blue |
| Neon City | Night-time city blues with electric violet |
| Aurora | Northern-lights teal and violet over a deep night sky |
| Nord | Calm arctic blue-grey |
| Dracula | Dark purple with vivid pink, green and cyan |
| Velvet | Dusky rose and soft violet on deep plum |
| Deep Ocean | Deep navy with a sky-blue accent |
| Ember | Retro warm dark: toasted browns with orange and gold |
| Forest | Dark pine green with a fresh leaf accent |
| Sunset | Warm plum dusk with an orange glow |
| Solarized Dark | The classic low-glare teal-black palette |

A theme colors the whole app: the chat, the code editor, diffs and the terminal.

> [!TIP]
> On an OLED screen, **Midnight** (pure black) saves the most battery. For bright sunlight, try **High Contrast**.

## Make your own theme

Themes you make show up in the gallery with the others, marked **Custom**.

1. Add the **Theme** preset to an agent's MCP servers (for example **Settings → Claude Code → MCP servers**, or **Settings → Antigravity → MCP Servers**). See [Built-in MCP servers](../04-tools-and-extensions/02-built-in-mcp-servers.md#theme).
2. Start a new chat and ask, for example: "create a neon cyberpunk dark theme and apply it".
3. The agent creates it, checks the colors are readable, and applies it. Ask for changes ("make the accent less bright").

Jarvis can switch themes by voice too. See the step-by-step guide: [Make your own theme](../07-guides/09-make-a-theme.md).

### Delete a custom theme

Tap the trash icon (**Delete**) on the custom theme's card in the gallery, then confirm. If it's in use, the default theme takes its place. Built-in themes can't be deleted or changed (ask the agent to duplicate one first, then change the copy).

## Terminal colors

The terminal follows the theme. Its font, cursor and color options are in [Terminal settings](./06-terminal.md).

## Chat text size

**Chat Text Scaling** is on the [Appearance](./03-appearance.md) page.
