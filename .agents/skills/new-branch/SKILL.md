---
name: new-branch
description: Create a working branch off an up-to-date main for quarkus-flow. Use when starting any change that will become a PR.
---

# Create a new branch

## Steps

1. **Update `main` first** — always branch off fresh upstream code. The upstream remote is `upstream` if configured, or `origin` when it points at `quarkiverse/quarkus-flow` (e.g. a direct clone):

   ```bash
   git remote get-url upstream 2>/dev/null || git remote get-url origin
   git fetch <that-remote>
   git checkout main
   git pull --ff-only <that-remote> main
   ```

   If neither remote points at `quarkiverse/quarkus-flow`, stop and ask the user — a fork without an upstream remote can add one with `git remote add upstream git@github.com:quarkiverse/quarkus-flow.git`. `--ff-only` never creates a merge commit; if it refuses, stop and ask the user.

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
