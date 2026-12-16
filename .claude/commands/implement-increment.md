---
description: Implement one increment of context/PLAN.md with the implementation agent
argument-hint: <increment-number>
disable-model-invocation: true
allowed-tools: Read, Grep, Agent
---

Implement increment **$ARGUMENTS** of `context/PLAN.md` using the `implementation` agent.

## 1. Validate before delegating

Do these checks yourself, in order. On the first failure, report it in one or two sentences and **stop**; do not invoke the agent.

1. `$ARGUMENTS` is a single positive integer. Otherwise reply: `Usage: /implement-increment <number>`.
2. `context/PLAN.md` contains a heading `### Increment $ARGUMENTS`. Otherwise report that the increment does not exist.
3. Read that increment's `**Status:**` and `**Depends on:**` lines. The status must be exactly `pending`.
   - `completed`: report that it is already done.
   - `in_progress` or `blocked`: report the status, point to the latest entry in `context/PROGRESS.md`, and ask the user to resolve it and set the status back to `pending` before retrying.
4. Every increment listed under `Depends on` has `Status: completed` (`none` means no dependencies). Otherwise list each unmet dependency with its current status.
5. No other increment has `Status: in_progress` (grep `\*\*Status:\*\* in_progress`). Otherwise name it and stop.

## 2. Delegate

Invoke the `implementation` agent (Agent tool, `subagent_type: "implementation"`) with a prompt that includes:

- the increment number `$ARGUMENTS` and its title;
- the statement that the preconditions in step 1 were checked and passed;
- the instruction to follow its own process, run the full test suite, update `context/PROGRESS.md` and `context/PLAN.md`, and stop after this increment.

Do not implement anything yourself and do not edit any file.

## 3. Report

When the agent returns, relay its final report: status, files changed, test results, criteria passed or not, and blockers. Then re-read the increment's `**Status:**` line in `context/PLAN.md` and confirm it matches what the agent reported; flag any mismatch.

Finish by telling the user to review the diff (`git status`, `git diff`) before running the command for the next increment. Do not start the next increment.
