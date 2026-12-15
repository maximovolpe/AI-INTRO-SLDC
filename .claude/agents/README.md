# Claude Code Subagents

Custom subagents for Claude Code. Each agent is a specialised role with its own tools and model. Handoffs are driven by the main session / orchestrator (subagents cannot invoke each other).

[Back to .claude/](../CLAUDE.md) · [Back to root](../../README.md)

---

## Available agents

| Agent | File | Description |
|-------|------|-------------|
| **orchestrator** | [`orchestrator.md`](orchestrator.md) | Coordinates the full development workflow — delegates to other agents, never writes code directly |
| **planner** | [`planner.md`](planner.md) | Researches the codebase and creates detailed implementation plans without making code changes |
| **implementation** | [`implementation.md`](implementation.md) | Writes production-ready Java code following project conventions |
| **code-review** | [`code-review.md`](code-review.md) | Two-pass review: code quality + increment specification coverage |
| **refactor** | [`refactor.md`](refactor.md) | Improves code structure and readability without changing external behaviour |
| **test-runner** | [`test-runner.md`](test-runner.md) | Runs tests, analyses failures, reports coverage — does not modify files |

---

## Workflow

The agents are designed to work together via handoffs:

```
orchestrator
  ├── planner
  │       │
  │       ▼
  │   implementation
  │       ├──────────────┐
  │       ▼              ▼
  │   code-review    test-runner  ← parallel
  │       └──────┬───────┘
  │          Both pass? ──no──→ retry (max 3)
  │              │              3x fail → planner (re-scope)
  │              ▼
  │       git commit → next increment or done
  │
  └── refactor (on demand)
```

---

## Shared Context

All agents read and write to `.claude/context/` in your project:

| File | Purpose |
|------|---------|
| `.claude/context/PLAN.md` | Ordered increments with acceptance criteria |
| `.claude/context/PROGRESS.md` | Actual outcomes — what really exists after each increment |

---

## Adding a new agent

1. Create `NAME.md` in this folder
2. Add YAML frontmatter with `name`, `description`, `tools` (comma-separated, e.g. `Read, Grep, Glob, Edit, Bash`), and `model` (`sonnet` / `opus` / `haiku` / `inherit`)
3. Describe handoffs to other agents in the body — Claude Code has no `handoffs` frontmatter
4. See [Claude Code docs — Subagents](https://docs.claude.com/en/docs/claude-code/sub-agents) for the full spec
