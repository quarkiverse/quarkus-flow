# Quarkus Flow - Bob-Shell Shortcuts

Quick access to project documentation and resources.

## Project Documentation

For complete project information, refer to these files in the project root:
- **AGENTS.md** - Guide for working with Quarkus Flow (build commands, testing, conventions, etc.)
- **CONTRIBUTING.md** - Contribution guidelines
- **README.md** - Project overview and quick start

When the user asks about project conventions, testing, or build processes, read the relevant sections from AGENTS.md.

## Key Commands

```bash
# CRITICAL: Run before creating any PR
./mvnw clean install -DskipITs=false

# Standard build (unit tests only)
./mvnw clean install

# Quick build (skip tests)
./mvnw clean install -DskipTests

# Run docs locally
./mvnw -pl docs -am quarkus:dev
```

## External Resources

- [Open Workflow Spec](https://github.com/open-workflow-specification/specification)
- [LangChain4j Agentic Workflows](https://docs.langchain4j.dev/tutorials/agents)
- [Quarkus Extension Guide](https://quarkus.io/guides/writing-extensions)
- [Project Documentation](https://docs.quarkiverse.io/quarkus-flow/dev/)
- [GitHub Issues](https://github.com/quarkiverse/quarkus-flow/issues)

## Quick Reference

For detailed information, read the corresponding sections in AGENTS.md:
- **Testing**: See AGENTS.md "Build & test" section
- **Code Conventions**: See AGENTS.md "Conventions" section
- **Git & PR Guidelines**: See the [`.agents/skills/`](../../.agents/skills/) skills