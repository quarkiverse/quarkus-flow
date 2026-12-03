---
name: new-branch
description: Create a working branch off an up-to-date main for quarkus-flow. Use when starting any change that will become a PR.
---

# Create a new branch

## Steps

1. **Update `main` first** — always branch off fresh upstream code:

   ```bash
   git fetch upstream
   git checkout main
   git pull --ff-only upstream main
   ```

   `--ff-only` never creates a merge commit; if it refuses, stop and ask the user.

2. **Create the branch** from `main`:

   ```bash
   git checkout -b <name>
   ```

   - Work tied to an issue: `issue/<number>` (e.g. `issue/1206`)
   - Otherwise: `chore/`, `fix/`, or `feat/` + short kebab-case topic (e.g. `chore/agents-md-skills`)

## Rules

- **Never commit without asking the user first.** Stage and propose; wait for explicit approval.
- **Never add Co-Authored-By lines** to commit messages.
- Conventional commits, imperative mood, atomic — one logical change per commit.
- Never discard uncommitted work (`restore`, `reset`, `clean`, `stash drop`) or rewrite history (`rebase`, `amend`, force push) without explicit permission.
- Untracked files the agent didn't create are user work-in-progress — leave them alone.
