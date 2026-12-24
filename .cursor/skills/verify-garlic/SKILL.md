---
name: verify-garlic
description: Drive Garlic's person-facing React UI (mock Vite) with the browser harness to prove user flows. Use when verifying UI changes, before claiming a screen feature works, or when a proof artifact is required.
---

# Verify Garlic (person UI, mock mode)

Garlic has a Spring Boot MCP/API server and a React person UI. This skill proves **user-visible UI behavior** by launching the documented local mock surface (`web/` + `npm`/`vite --mode mock`), then driving it with Cursor's browser tools the way a person would. Mock mode uses the real React screens with an in-memory `ServiceApi` (`web/src/service/data/mock.ts`). It does **not** prove MySQL, session cookies, CSRF, or MCP token auth — those stay on the optional live stack path below and are out of scope for default runs.

Secondary surfaces (do not use as the default drive target for this skill): agent MCP at `/p/{key}/mcp`, HTTP `/api` with a real session, Claude/Codex/Gemini plugins.

## Launch

From the Garlic repo root:

```bash
(cd web && npm ci)

./.cursor/skills/verify-garlic/bin/control-garlic launch
./.cursor/skills/verify-garlic/bin/control-garlic doctor
```

- Default URL: `http://127.0.0.1:5179/p/game?mock=owner` (port `GARLIC_VERIFY_PORT`, default `5179`).
- Ready means HTTP 200 on that URL **and** an HTML body that looks like the service page (not only that something listens).
- Mock personas are selected **only on the first document load** via `?mock=` (`owner`, `member`, `invited`, `stranger`, or omit for first-time `kim`). Keep `?mock=` on every full navigation. In-SPA clicks keep the in-memory API; a bare `/p/game` reload drops the persona.
- Isolation: one active verify run via `/tmp/garlic-verify-active`. Launch refuses if the chosen port returns any HTTP status. A failed launch stops the Vite it started and clears that active run. Do **not** attach to a Vite/dev server you did not start with `control-garlic launch`.
- Teardown: `./.cursor/skills/verify-garlic/bin/control-garlic cleanup` (kills only the recorded pid).

Optional live stack (not covered by `control-garlic`; only when a proof explicitly needs real sessions): dedicated MySQL container on a non-shared port, `GARLIC_FAKE_LOGIN=true`, `GARLIC_PUBLIC_URL` matching the browser origin, jar on a free port, then `GARLIC_DEV_SERVER=… npm run dev`. Never reuse the developer's everyday MySQL on `:3306`.

## Doctor

```bash
./.cursor/skills/verify-garlic/bin/control-garlic doctor
```

Requires: recorded vite pid alive, port listening, `GET` owner mock URL returns 200. Run this first whenever the page looks wrong, stale, or owned by another process.

## Drive

Harness (preferred when it can reach the host): **Cursor IDE browser** (`cursor-ide-browser` MCP). Prefer `browser_navigate` → `browser_lock` → `browser_snapshot` → role/name clicks and fills → unlock when fully done.

Harness (local proof / when the IDE browser cannot open `127.0.0.1`): **Playwright** via the skill's helper. Install once under this skill folder, then drive a mapped feature:

```bash
(cd .cursor/skills/verify-garlic && npm ci && npx playwright install chromium)
(cd .cursor/skills/verify-garlic && npm run drive:approve-proposal)
```

Evidence is written under `artifacts/approve-proposal/`. Add more `bin/drive-*.mjs` scripts the same way when expanding coverage.

Stable handles (from UI tests and components — prefer these over CSS/coordinates):

| Intent | Handle |
| --- | --- |
| Start | link/button text `시작하기` |
| Choose personal | `개인 계정으로` |
| Sign-in control | link name `Google 계정으로 계속` (mock intercepts; no Google) |
| Open seeded project | link matching `/^게임 프로젝트/` → `/p/game` |
| Review queue | link `/^검토 시작/` or `/^검토를 기다리는 제안/` |
| Approve | button `승인 A` |
| Reject flow | button matching `반려`, then label `반려 이유` |
| New project | link `새 프로젝트`, fields `프로젝트 이름` / `주소에 들어갈 키`, button `프로젝트 만들기` |
| Knowledge write | button `직접 적기`, dialog `팀 지식 직접 적기` |
| Team invite | button `초대 링크 만들기` |

Recipe index: [features/README.md](features/README.md). Drive mapped entry points from that map; do not invent a shorter path and call the feature verified.

```bash
./.cursor/skills/verify-garlic/bin/control-garlic url
./.cursor/skills/verify-garlic/bin/control-garlic status
```

## Evidence

Store proof under `.cursor/skills/verify-garlic/artifacts/<feature-id>/` (create the folder per run). Keep:

1. **Action + result**: browser snapshot (ARIA) after the user action and after the resulting state.
2. **Screenshot** with Garlic chrome/identity visible (heading, project name, or brand).
3. **Side effects** visible in UI (status role text, list/table row, disabled control). Mock mode has no DB; persistence proof is a second navigation that still shows the change **within the same SPA session** (no full reload that resets mock memory unless the feature says reload is required).

Proof standards:

- Exercise the real user path (landing → … → target), not `openAt` test helpers or direct React state setters.
- Capture the action and the resulting state, not only the final screen.
- Do not treat Vitest/jsdom green as UI proof for this skill.
- Mock mode is the intentional local boundary for Google OAuth and the API server; do not pretend it proved cookie/CSRF/MCP.

## Cleanup

```bash
./.cursor/skills/verify-garlic/bin/control-garlic cleanup
```

Kills only the pid written at launch. Does **not** delete `artifacts/`. After cleanup, confirm evidence files still exist at the paths you wrote.

## Helpers

| Command | Purpose |
| --- | --- |
| `bin/control-garlic launch` | Start isolated mock Vite; print run id + URL |
| `bin/control-garlic doctor` | Read-only health for that run |
| `bin/control-garlic url` | Print owner mock URL |
| `bin/control-garlic status` | Show active run |
| `bin/control-garlic cleanup` | Tear down recorded vite only |

Executable path from repo root: `.cursor/skills/verify-garlic/bin/control-garlic`.
