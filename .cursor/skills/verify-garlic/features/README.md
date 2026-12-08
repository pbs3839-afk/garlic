# Garlic person-UI verification map

Maintained source for verifying user-facing behavior of the Garlic React service UI in mock mode. Read this index before driving, then follow the matching feature file.

## Baseline preconditions

- Launch with `./.cursor/skills/verify-garlic/bin/control-garlic launch` from the Garlic repo root.
- Default base: `http://127.0.0.1:5179/p/game?mock=owner` (override port with `GARLIC_VERIFY_PORT`). Keep `?mock=` on full navigations.
- Run `control-garlic doctor` and require `doctor ok` for this run's pid/port/url.
- Never drive a Vite instance that was not started by `control-garlic launch`.
- Mock memory resets on full page reload. Prefer in-SPA navigation after mutations unless a feature says otherwise.
- Persona: most recipes start as `owner` on project `game` (`게임 프로젝트`). Use `?mock=member` only when the feature says so.

## Driving conventions

- Start every recipe from baseline unless its preconditions say otherwise.
- Prefer ARIA roles and accessible names over CSS selectors or coordinates.
- Browser actions go through Cursor IDE browser MCP (`browser_navigate`, `browser_snapshot`, `browser_click`, `browser_fill`, …).
- Treat Korean control names as literal.
- Restore or note mutated mock state in Gotchas; never delete proof under `artifacts/`.

## Proof and skip reporting

- Capture the user action and the resulting state (ARIA snapshot + screenshot).
- Mutation proof includes a second user-facing view in the same session.
- Record feature ID and entry point with every artifact folder.
- Report an unreachable entry point with the unmet precondition; do not claim it verified via a different path.

## Feature entry contract

Each feature file: H1 + one paragraph, then exactly four H2s — `Sub-features`, `How to get to it (user POV)`, `Driving it with cursor-ide-browser`, `Gotchas`.

## Features

- [Sign in (mock)](./sign-in-mock.md) covers the signed-out walk that ends on `/new`. `?mock=owner` is already signed in and is not that walk.
- [Approve a proposal](./approve-proposal.md) covers review queue open and approve on seeded `game`.
- [Create a project](./create-project.md) covers new-project form from projects list or landing for empty accounts.
- [Write team knowledge](./write-knowledge.md) covers `직접 적기` on team knowledge.
- [Invite a teammate](./invite-teammate.md) covers creating an invite link on the team tab.
