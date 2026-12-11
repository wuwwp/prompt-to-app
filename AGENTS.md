# Repository Guidelines

## Project Structure & Module Organization

- `backend/` contains the Spring Boot 4 service, Flyway migrations, and Java tests under `backend/src/test`.
- `frontend/` contains the Vue 3 + TypeScript workbench and Vite configuration.
- `deploy/` contains Docker Compose and reverse-proxy examples for MySQL, Redis, and RabbitMQ; `deploy/server/` holds the single-host deployment recipe (2 vCPU / 4 GB Ubuntu, systemd unit, Nginx site) and the pitfalls that cost real debugging time.
- `scripts/eval/` contains holdout evaluation runners and browser-based checks.
- `docs/` contains current status, the platform refactor plan, evaluation records, and module notes. Start with `docs/STATUS.md`, `docs/PLAN-platform-refactor.md`, and `docs/EVALS.md`. `docs/STATUS.md` is authoritative for which host is live and what has actually been measured.

## Build, Test, and Development Commands

```bash
cd deploy && cp .env.example .env && docker compose up -d
cd backend && mvn test                    # run backend tests
cd frontend && npm install && npm run dev # start the Vite workbench
cd frontend && npm run build              # type-check and build production assets
node --test scripts/eval/holdout.test.mjs # run evaluation script tests
```

Use the repository root `.env.local` for backend secrets and service endpoints. Never commit credentials or generated deployment data.

## Coding Style & Naming Conventions

Use four-space indentation in Java and two spaces in Vue, TypeScript, YAML, and JSON. Follow existing Spring conventions: `PascalCase` types, `camelCase` methods and fields, and descriptive service boundaries. Use `PascalCase.vue` component names and `useXxx` names for Vue composables. Keep migrations numbered and immutable after they are applied. Prefer small, explicit changes over broad formatting churn.

## Testing Guidelines

Name Java tests after the class or behavior under test, for example `AcceptanceServiceTest` and `VersionServiceRollbackTest`. Add focused tests for changed behavior, then run the full backend suite and `npm run build`. Browser acceptance checks require a local Edge or Chrome channel and configured runtime services. Evaluation artifacts belong under the ignored `scripts/eval/.eval/` directory.

## Commit & Pull Request Guidelines

Use the repository's imperative, scoped style, such as `fix(generation): ...`, `feat(eval): ...`, or `docs: ...`. Keep commits focused. Pull requests should describe the behavior change, verification commands and results, migration or configuration impact, and include screenshots for visible UI changes. Link the relevant GitHub Issue when one exists.

## Agent-Specific Instructions

When a request concerns a library, framework, SDK, API, CLI tool, or cloud service, resolve its current documentation with Context7 first, then query the selected library documentation before writing or explaining code. For ordinary refactoring or repository inspection, use the local source and tests. Treat `docs/STATUS.md` and the current platform plan as authoritative during the refactor; older logs and plans are historical context.
