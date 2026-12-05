# Ai'sHub skills pack

Over a hundred ready-made agent skills, one folder each, one `SKILL.md` each —
the same format Claude Code, Codex, Antigravity and OpenCode already load.

## Use them in the app

1. Open **Settings → Skills & Plugins → Add skills from GitHub** (or any agent's
   **Skills** panel — Claude, Codex, OpenCode, AGY).
2. Tap **Get the Ai'sHub pack · 100+ skills** — or paste
   `https://github.com/official-hub-000/Ai-s-Hub/tree/main/skills` and tap **Find**.
3. Keep the skills you want ticked (they all come ticked), tap **Add**.

They land in that agent's own skills folder and behave exactly like every other
skill: start a new chat, say what you want, and the right skill loads — or turn
any of them off from the same panel.

## What's inside

Writing, coding, productivity, learning, business, marketing, data, creative,
life, phone, science and fun — each skill's description starts with when to use
it, so the agent picks the right one instead of guessing.

## Add your own

Create `skills/<skill-id>/SKILL.md` with YAML front matter (`name`,
`description`) and a short playbook, then merge to `main`. Keep `name` equal to
the folder name (lowercase letters, digits and hyphens). The pack link above
picks up new folders automatically.
