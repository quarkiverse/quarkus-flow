# Quarkus Flow - Agent Guide

**Quarkus Flow** is a lightweight workflow engine for Quarkus based on the [Open Workflow spec](https://open-workflow-specification.org/). Multi-module Maven project (Java 21+): `core/`, `messaging/`, `langchain4j/`, `persistence/`, `durable-kubernetes/`, `scheduler/`, `grpc/`, `runner/`, `examples/`, `docs/` (Antora), `bom/`.

## Session start

Task skills live in [`.agents/skills/`](.agents/skills/) — load the one matching the task before doing it:

- [create-issue](.agents/skills/create-issue/SKILL.md) — open succinct GitHub issues
- [new-branch](.agents/skills/new-branch/SKILL.md) — branch safely off an up-to-date `main`
- [open-pr](.agents/skills/open-pr/SKILL.md) — open PRs with proof of verification

## 🚨 Critical rules

**Git safety — never without explicit user permission:** `commit`, `amend`, `restore`, `reset`, `clean`, `stash drop/clear`, `rebase`, `cherry-pick`, `push --force*`, `branch -D`, or anything that discards uncommitted work or rewrites history. User work-in-progress is sacred.

**Production code — never modify `src/main/` without explicit permission.** Describe the change, wait for approval. You may freely change: test files when asked to write/fix tests, docs when asked, and files you created this session. You are an advisor, not an implementer — unless explicitly asked to implement.

**Knowledge graph — query before reading files:** `/graphify query "..."` (see `GRAPHIFY.md`, stats in `.graphify/GRAPH_REPORT.md`). Run `/graphify update .` after pulling. Then read files only for implementation details.

## Build & test

```bash
./mvnw clean install              # standard build incl. unit tests
./mvnw clean install -DskipTests  # quick build
./mvnw clean install -pl core -am # single module (+deps)
./mvnw -pl docs -am quarkus:dev   # docs site locally ('w' to open)
```

- Unit tests: Surefire (`*Test.java`), run by default. Integration tests: Failsafe (`*IT.java`), need `-DskipITs=false`, use Dev Services (Testcontainers).
- Test rules: AssertJ; mock LLMs (never real API calls); no fixed ports; `snake_case` + `@DisplayName`; examples use `quarkus-mockito`, ITs use WireMock; isolated Maven profiles for optional deps.
- Run the full build with ITs before every PR.

## Conventions

- Quarkus extension split: `runtime/` vs `deployment/` — never reference deployment code from runtime.
- Build items are the contract between `@BuildStep`s; runtime beans use CDI.
- Workflows extend `io.quarkiverse.flow.Flow`; fluent DSL or YAML.
- New dependencies: check `quarkus-bom` and `serverlessworkflow-bom` first; shared versions go in the parent pom's `<properties>`/`<dependencyManagement>`.
- ADRs live in `adr/` (`YYYY-MM-DD-<topic>-design.md`): context, decision, consequences, alternatives — no implementation code.
- Conventional commits, atomic, imperative; reference issues (`Fix #123`). **No Co-Authored-By lines.**

## Reference

- Issues/Discussions: https://github.com/quarkiverse/quarkus-flow
- Docs: https://docs.quarkiverse.io/quarkus-flow/dev/
- Quarkus extension guide: https://quarkus.io/guides/writing-extensions
