# Write team knowledge

Write team knowledge lets a person add an item through `직접 적기` so terminology becomes followed immediately, or decisions wait for approval.

## Sub-features

- `knowledge-open-writer` opens the write dialog from the items tab.
- `knowledge-term-save` saves a 용어 item that becomes followed without approval.
- `knowledge-secret-reject` shows the server-style refusal when a secret-looking summary is submitted.

## How to get to it (user POV)

- Open `/p/game/items?mock=owner` (팀 지식) and choose `직접 적기`.

## Driving it with cursor-ide-browser

Preconditions:

- `control-garlic doctor` is ok.
- Mock `owner` (or `member`; members can also write).
- On project `game`.

- **Open tab.** Navigate to `/p/game/items?mock=owner`. Click `직접 적기`. Dialog named `팀 지식 직접 적기` appears.
- **Fill term.** Select classification `용어` (label `분류`). Fill `제목(한 문장)` with `검증용 용어 하나`. Fill `요약` with `브라우저 검증에서만 쓰는 문장`. Press `공통` so it is pressed if required by the form.
- **Save.** Click `적기`. Status text matching `/적었어요:/` appears and a control/row for the title shows on the list.
- **Proof.** Snapshot list + status under `artifacts/write-knowledge/`.

Optional secret refusal: submit a summary containing `password=hunter2` and expect an alert about 비밀 값; fix the summary and save again.

## Gotchas

- Decisions/rules/promises need a reason and land in review, not followed — do not use those kinds for the happy-path term proof.
- Dialog must be closed/confirmed via UI; do not assert only that the dialog opened.
