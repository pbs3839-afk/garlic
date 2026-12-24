-- 0039_invite_email_erase.sql : 탈퇴한 사람의 메일을 초대 기록에서 지운다 (MySQL 8.4)
--
-- invites.email : NULL이면 그 메일의 사람이 탈퇴해서 지운 것이다. 초대한 사람, 자리, 때, 수락한 계정 번호는 남긴다.
--                 열린 초대에는 메일이 꼭 있다(ck_invites_open_email).
--
-- 탈퇴는 users의 메일을 비우지만 초대 기록의 메일은 남겼다. 이제 탈퇴할 때 서버가 같이 비운다(InviteRepository.eraseEmail).
-- 이미 탈퇴한 사람의 메일은 여기서 비운다. users에는 메일이 없어서 그 사람이 수락한 초대로 메일을 안다.
-- 탈퇴한 때(users.updated_at) 뒤에 새로 보낸 초대는 건드리지 않는다.

ALTER TABLE invites
  MODIFY email VARCHAR(320) NULL,
  ADD CONSTRAINT ck_invites_open_email CHECK (email IS NOT NULL OR status <> 'pending');

-- 탈퇴하기 전에 받은 열린 초대는 취소한다. 같은 메일로 다시 가입한 사람이 있으면 그 사람이 쓸 수 있게 둔다.
UPDATE invites i
  JOIN (SELECT a.email, MAX(u.updated_at) AS left_at FROM invites a JOIN users u ON u.id = a.ended_by_user
        WHERE a.status = 'accepted' AND u.email IS NULL AND a.email IS NOT NULL GROUP BY a.email) gone ON gone.email = i.email
  LEFT JOIN users again ON again.email = i.email
SET i.status = 'canceled', i.ended_at = GREATEST(gone.left_at, i.created_at)
WHERE i.status = 'pending' AND i.created_at <= gone.left_at AND again.id IS NULL;

UPDATE invites i
  JOIN (SELECT a.email, MAX(u.updated_at) AS left_at FROM invites a JOIN users u ON u.id = a.ended_by_user
        WHERE a.status = 'accepted' AND u.email IS NULL AND a.email IS NOT NULL GROUP BY a.email) gone ON gone.email = i.email
SET i.email = NULL
WHERE i.status <> 'pending' AND i.created_at <= gone.left_at;
