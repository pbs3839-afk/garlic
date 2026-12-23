# Approve a proposal

Approve lets an owner or approver clear a waiting agent proposal from the review queue so it becomes followed team knowledge.

## Sub-features

- `approve-open-queue` opens the review UI from home or the review tab.
- `approve-accept` approves the focused proposal with `승인 A`.
- `approve-result` shows a status confirmation and advances or empties the queue.

## How to get to it (user POV)

- From project home `/p/game`, choose `검토 시작` (or `검토를 기다리는 제안`).
- Or open `/p/game/review?mock=owner` directly. Without `?mock=owner`, a full navigation lands on `/login`.

## Driving it with cursor-ide-browser

Preconditions:

- `control-garlic doctor` is ok.
- Session is mock `owner` (`?mock=owner`).
- Seeded project `game` still has at least one waiting proposal (default mock seed includes titles like `주문 목록 API는 한 번에 50건씩 준다`).

- **Enter project.** Navigate to `control-garlic url` (`/p/game?mock=owner`). Do not open `/p/game` without `?mock=owner`.
- **Open review.** Click link matching `/^검토 시작/` (or `/^검토를 기다리는 제안/`). A level-2 heading for the current proposal title appears. Button matching `/승인/` is enabled for owner.
- **Approve.** Click `승인 A`. A status node appears with text matching `/승인했어요:/`.
- **Confirm effect.** Snapshot the status and either the next proposal heading or the empty-queue copy. Optionally click the `팀 지식` tab (do not navigate by URL; a full load resets mock memory) and confirm the approved title appears among knowledge controls/rows in the same session.
- **Proof.** Write `artifacts/approve-proposal/03-review-after-approve.aria.txt` (or MCP snapshot dump) and `artifacts/approve-proposal/03-review-after-approve.png` showing the status text and Garlic project chrome.

Local Playwright (when the IDE browser cannot open `127.0.0.1`):

```bash
(cd .cursor/skills/verify-garlic && npm run drive:approve-proposal)
```

That script performs the same role/name clicks and writes `artifacts/approve-proposal/` (`PROOF.txt`, screenshots, page text in `*.aria.txt`, status text).

## Gotchas

- `?mock=member` hides `승인 A`; that is a different assertion (read-only), not this feature.
- Approving consumes the seeded proposal; a later recipe in the same SPA session may see a different first title or an empty queue. Prefer a fresh launch for an independent approve proof.
- Keyboard `A` also approves when focus allows; prefer the named button for harness stability.
