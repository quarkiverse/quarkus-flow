---
name: open-pr
description: Open a succinct GitHub pull request for quarkus-flow with proof of verification. Use when the user asks to open/create a PR or when work on a branch is complete.
---

# Open a PR

Same rule as issues: humans don't read. Short description, brief change list, and proof it works.

## Before opening

1. Confirm with the user that the work is complete and commits are in place (never commit/push without asking).
2. **Verify — every PR carries proof of verification.** Run the repo's required pre-PR build (integration tests included) and record the exact commands and their outcomes:

   ```bash
   ./mvnw clean install -DskipITs=false   # or the module-scoped equivalent for the change
   ```

   If anything fails, the PR is not ready — report the failure instead.

## PR body structure

1. **Description** — 1–3 sentences: what changed and why. Link the issue: `Closes #123`.
2. **Changes** — brief bullet list, one line per meaningful change.
3. **Proof of verification** — the commands run and their outcomes (test counts, build result). A "before/after" or test name is better than prose.

```markdown
Closes #123

## Description
Routes workflow CloudEvents to per-type channels based on the event-type channel name.

## Changes
- Publisher sends mapped types through the type-named channel
- Consumer dispatches type-channel messages to the engine

## Proof of verification
- `./mvnw clean install -pl messaging -am` — all tests pass (47)
- `HelloMessagingTypeRoutingIT` — new IT covers emit + listen through type-named channels
```

## Command

```bash
gh pr create --repo quarkiverse/quarkus-flow --title "<conventional-commit-style title>" --body-file <draft.md>
```

Draft the body in the conversation first; open only after the user approves.
