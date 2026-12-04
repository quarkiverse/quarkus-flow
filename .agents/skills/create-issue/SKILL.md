---
name: create-issue
description: Open a succinct GitHub issue for quarkus-flow. Use when the user asks to create/open/file an issue, or to draft one for review.
---

# Create an issue

Humans don't read long issues. Write the minimum a maintainer needs to understand the problem and decide — leave alternatives and implementation details to be settled during implementation, then update the issue afterwards.

## Structure

1. **Title** — imperative, one line, states the problem or goal.
2. **Problem** — what's broken or missing, 2–4 sentences. One concrete example (workflow YAML, config snippet, or reproduction) beats a paragraph of prose.
3. **Proposed solution** — a sketch, not a spec: a config example and a few bullets of expected behavior. Do **not** prescribe implementation; describe the outcome.
4. **Notes** — only *validated* constraints and gotchas (verified in code or against the actual dependency version). Distinguish "SmallRye throws when X" (verified) from "we could maybe Y" (idea).
5. **Acceptance criteria** — checkboxes, each independently testable.

## Rules

- Validate every technical claim before filing: read the actual code, check the actual dependency version in the local repo (`~/.m2`), or verify against docs. Never file an unverified assumption — if it can't be verified, label it explicitly as an open question.
- If multiple solutions exist, describe the problem and the trade-off in one or two lines each; let the maintainers pick. Don't preclude the solution with a detailed design.
- Reference related issues (`#123`) when they compose or overlap.
- Draft the issue in the conversation first; only run `gh issue create` after the user approves the text.
- After filing, update any related issues with cross-references.

## Command

```bash
gh issue create --repo quarkiverse/quarkus-flow --title "<title>" --body-file <draft.md>
```
