# Invite a teammate

Invite lets a project owner create a one-time invite link for an email so that person can join the project.

## Sub-features

- `invite-open-team` opens the team tab.
- `invite-create-link` creates a link for a target email.
- `invite-copy-ready` shows the one-time link and enables copy.

## How to get to it (user POV)

- Open `/p/game/team?mock=owner` and choose `초대 링크 만들기`.

## Driving it with cursor-ide-browser

Preconditions:

- `control-garlic doctor` is ok.
- Mock `owner` on `game` (members cannot create owner invites the same way).

- **Open team.** Navigate to `/p/game/team?mock=owner`. Region/card `사람 초대` shows fields `메일 주소` and `자리`, and button `초대 링크 만들기`.
- **Create.** Fill `메일 주소` with `verify-invite@example.com`. Leave `자리` as 팀원 unless testing approver. Click `초대 링크 만들기`.
- **Observe link.** A textarea labeled like `/에게 건넬 초대 링크/` appears, `링크 복사` is enabled, and help warns the link is not shown again after leaving.
- **Proof.** Snapshot the invite region under `artifacts/invite-teammate/` showing the email and link control. Do not paste real secrets; mock links are fake values.

## Gotchas

- The plaintext invite URL is shown once in-session; leaving the screen clears it from the UI even though mock may keep the pending invite row.
- Canceling an invite is a separate flow (`초대 취소`); not required for create proof.
