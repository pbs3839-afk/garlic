# Create a project

Create project lets a signed-in person add a named project with an address key and land on that project's home.

## Sub-features

- `create-open-form` opens the new-project form.
- `create-fill` sets display name and key.
- `create-submit` persists the project in mock memory and navigates to `/p/{key}`.

## How to get to it (user POV)

- From `/projects`, choose `새 프로젝트`.
- Or open `/new` after sign-in.

## Driving it with cursor-ide-browser

Preconditions:

- `control-garlic doctor` is ok.
- Signed-in mock persona that can create projects (`owner` or default `kim`).
- Chosen key is unused in this mock session (example: `verify-demo`).

- **Open form.** From owner URL, go to `/projects` if needed, click `새 프로젝트`. Heading `새 프로젝트` and fields `프로젝트 이름`, `주소에 들어갈 키` appear.
- **Fill.** Fill `프로젝트 이름` with `검증 데모`. Ensure `주소에 들어갈 키` is `verify-demo` (type the key field if auto-key from Hangul is empty). Wait until help text shows `쓸 수 있는 키예요.` when the check finishes.
- **Submit.** Click `프로젝트 만들기`. Browser navigates to `/p/verify-demo` (or the key used).
- **Confirm.** Snapshot project home chrome for `검증 데모` / setup tiles such as `에이전트 연결하기`.
- **Proof.** Save ARIA + screenshot under `artifacts/create-project/`.

## Gotchas

- Hangul-only names may leave the key empty until the user types an English key; assert the key field, not only the name.
- Key check is debounced (~400ms); clicking create too early can fail validation.
- Full reload drops the new project from mock memory.
