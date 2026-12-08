# Sign in (mock)

Sign in lets a signed-out person reach Garlic without leaving for Google. Mock mode keeps the same `Google 계정으로 계속` control and runs `fakeSignIn` on this origin.

## Sub-features

- `signin-landing` opens `/` and starts.
- `signin-choose-personal` chooses the personal-account path.
- `signin-continue` runs the Google continue control and lands on `/new`.

## How to get to it (user POV)

Cold sign-in has no `?mock=` query. That is scenario `new`, person kim.

1. Open `/`.
2. Choose `시작하기`.
3. On `/start`, choose `개인 계정으로`.
4. On `/login`, choose `Google 계정으로 계속`.
5. Land on `/new`. kim has no project, so the app opens the new-project form. It does not open `/projects` or a project home.

`?mock=owner` is person lee and is already signed in. Do not walk the steps above for that persona.

- After the account loads, `/` shows `내 프로젝트로`, not `시작하기`.
- `/start` and `/login` redirect to `/projects`. lee has two open projects, `게임 프로젝트` and `주문 앱`, so the app does not open one project home.

## Driving it with cursor-ide-browser

Preconditions:

- `control-garlic doctor` is ok.
- Cold proof opens `http://127.0.0.1:5179/` with no `mock` query. Do not add `?mock=owner` for this walk.
- Owner proof is a different check. Open `http://127.0.0.1:5179/?mock=owner` and stop when `내 프로젝트로` is visible, or open `/projects?mock=owner` and record `게임 프로젝트`.

- **Start.** Open the origin root with no `mock` query. Click `시작하기`. The URL is `/start`. The heading is `어떻게 쓰나요?`.
- **Choose personal.** Click the link whose name starts with `개인 계정으로`. The heading `로그인` appears, with the link `Google 계정으로 계속`.
- **Continue.** Click `Google 계정으로 계속`. The origin stays here. The URL is `/new`. The heading is `새 프로젝트`.
- **Proof.** Save an ARIA snapshot and a screenshot under `artifacts/sign-in-mock/` of the `/new` form, with `프로젝트 이름` visible. Record that the query had no `mock` value.

## Gotchas

- `?mock=owner` cannot walk `시작하기`, then `/start`, then `/login`. The account is already signed in, and those two routes redirect to `/projects`.
- Omitting `?mock=` and using `?mock=new` are the same scenario. The continue control is a link. Mock calls `fakeSignIn` and stays on this origin. `npm run dev` without mock mode follows `/auth/...`. That is a different proof.
- Capture proof before a full reload. A reload resets mock memory.
- The owner's project list is not the result of this sign-in. kim has zero projects, so the app sends them to `/new`.
