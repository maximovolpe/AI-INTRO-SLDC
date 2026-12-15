# Claude Code Rules

Coding standards and guidelines that Claude follows when working in your repository.

---

## Available instructions

| File | Scope | Description |
|------|-------|-------------|

---

## How scoping works

- **Repository-wide** — `.claude/CLAUDE.md` applies to every Claude session in the repo
- **Path-specific** — `.claude/rules/*.md` files apply only when working with files matching their `paths` glob patterns
- Both are combined when applicable — a controller file gets both the repo-wide and the API design instructions

---

## Adding a new instruction file

1. Create `NAME.md` in this folder
2. Add YAML frontmatter with `paths` (list of glob patterns); omit it to apply the rule everywhere
3. Write the guidelines in Markdown below the frontmatter
4. See [Claude Code docs — Memory & rules](https://docs.claude.com/en/docs/claude-code/memory) for the full spec
