---
name: plan-from-task
description: Generate context/PLAN.md from TASK.md by launching the planner agent. Use when the user asks to plan the project, create or regenerate the implementation plan, or revise the plan from review findings. Checks that TASK.md exists first.
---

# plan-from-task

Launch the `planner` subagent to produce `context/PLAN.md` from `TASK.md`.

## Steps

1. Check that `TASK.md` exists in the repo root. If it does not, stop and tell the user to create it first (use the TASK.md sections: description, user flows, business rules, tech constraints, acceptance criteria, out of scope). Do not call the planner.
2. Check that `TASK.md` has non-trivial content (more than a few lines, and contains acceptance criteria and out-of-scope sections). If not, stop and report which sections are missing.
3. Pick the mode:
   - `context/PLAN.md` does not exist -> **Mode 1 (initial planning)**.
   - `context/PLAN.md` exists and `context/PLAN_REVIEW.md` exists with unaddressed findings (no `## Revision Response` section) -> **Mode 4 (revision)**.
   - `context/PLAN.md` exists otherwise -> ask the user whether to regenerate (Mode 1 would replace it), revise (Mode 4 needs a review first), or stop.
4. Invoke the `planner` agent with the Agent tool (`subagent_type: "planner"`), telling it the mode and pointing it at `TASK.md`, the repository, and the output file `context/PLAN.md`.
5. When the agent returns, verify `context/PLAN.md` exists and contains `### Increment 1`, a `Requirements Traceability` table, and `pending` statuses. Report the increment count and suggest running the `evaluate-plan` skill.

Do not write the plan yourself; the planner agent owns that file.
