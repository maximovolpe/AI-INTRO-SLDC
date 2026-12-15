---
name: evaluate-plan
description: Evaluate context/PLAN.md against TASK.md and write findings plus a verdict (READY, READY WITH MINOR CHANGES, or REVISE BEFORE IMPLEMENTATION) to context/PLAN_REVIEW.md. Use after the planner produces or revises a plan, or when asked to review/check the plan.
---

# evaluate-plan

Independent review of the implementation plan. Read-only on `TASK.md` and `context/PLAN.md`; the only file you write is `context/PLAN_REVIEW.md`.

## Steps

1. Read `TASK.md` and `context/PLAN.md`. If either is missing, stop and say which.
2. Build a checklist of every requirement in `TASK.md`: functional requirements, business rules, every state-machine edge and transition rule, role rules, acceptance criteria, tech constraints, out-of-scope items.
3. Review the plan on these dimensions:
   - **Coverage** — every requirement maps to at least one increment; every acceptance criterion has a testable completion criterion somewhere. Check the traceability table against the increments themselves, not only the table.
   - **Scope** — nothing from the out-of-scope list is planned; no gold-plating; no increment that is too large for one sitting.
   - **Ordering** — dependencies point backwards only, no cycles, each increment leaves the build green, risky logic (state machine, totals, RBAC) comes early.
   - **Assumptions** — each assumption is stated, reasonable, and does not contradict `TASK.md`.
   - **Testability** — completion criteria are concrete (command, test name, observable behaviour), not "works correctly".
   - **Consistency** — names, endpoints and statuses used in later increments match what earlier increments produce.
4. Inspect the repository only as needed to check claims the plan makes about existing code (e.g. skeleton already provides X).
5. Write `context/PLAN_REVIEW.md`:

```markdown
# Plan Review

> Reviewed <YYYY-MM-DD> — plan revision: <value of "Last revision" header>

## Verdict: <READY | READY WITH MINOR CHANGES | REVISE BEFORE IMPLEMENTATION>

<2–3 sentence justification>

## Findings

| ID | Severity | Dimension | Location | Issue | Suggested fix |
|----|----------|-----------|----------|-------|---------------|
| F1 | blocker/major/minor | Coverage | Increment 4 / TASK.md §4 rule 3 | ... | ... |

## Coverage matrix

| Requirement | Covered by | Status (covered / partial / missing) |
|-------------|------------|--------------------------------------|

## Strengths

Short bullets.
```

## Verdict rules

- **READY** — no blockers, no majors, at most trivial notes.
- **READY WITH MINOR CHANGES** — no blockers; any majors are small, local edits that do not change increment structure.
- **REVISE BEFORE IMPLEMENTATION** — at least one blocker (missing requirement, out-of-scope work, dependency cycle, untestable core increment) or several majors that change structure.

If the file already exists from an earlier review, overwrite the review but keep any `## Revision Response` section out of the new file (it belonged to the previous round); mention the previous verdict in one line instead.

Report the verdict and the top findings in your reply.
