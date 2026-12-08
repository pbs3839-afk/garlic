import { describe, expect, test } from 'vitest';
import { createServiceMock } from './mock';

describe('프로젝트 키', () => {
  test('모양이 틀린 키, 예약어, 이미 쓰는 키를 거절한다', async () => {
    const api = createServiceMock({ scenario: 'owner', delayMs: 0 });
    expect(await api.checkKey('Game')).toMatchObject({ ok: false });
    expect(await api.checkKey('admin')).toMatchObject({ ok: false });
    expect(await api.checkKey('game')).toMatchObject({ ok: false });
    expect(await api.checkKey('shop-final')).toEqual({ ok: true });
  });

  test('초대로 들어온 팀원도 키를 묻고 프로젝트를 만들어 주인이 된다', async () => {
    const api = createServiceMock({ scenario: 'member', delayMs: 0 });
    expect(await api.checkKey('shop-final')).toEqual({ ok: true });
    const account = (await api.account())!;
    const made = await api.createProject({ spaceId: account.spaces[0].id, label: '쇼핑몰', key: 'shop-final', templateId: '_template', copyFrom: null });
    expect(made).toMatchObject({ key: 'shop-final', myRole: 'owner' });
  });
});

describe('계정', () => {
  test('개인 공간 하나와 CSRF 값을 주고, 서버 명령으로 만든 game은 공간이 없다', async () => {
    const api = createServiceMock({ scenario: 'owner', delayMs: 0 });
    const account = (await api.account())!;
    expect(account.spaces).toEqual([{ id: expect.stringMatching(/^s-\d+$/), kind: 'personal', name: '개인 공간' }]);
    expect(account.csrf).toBe('test-csrf-mock');
    expect(account.projects.find((p) => p.key === 'game')?.spaceId).toBeNull();
    expect(account.projects.find((p) => p.key === 'order')?.spaceId).toBe(account.spaces[0].id);
  });
});

describe('초대', () => {
  test('초대하면 링크를 한 번 주고, 같은 메일을 다시 초대하면 409(invited_already)다', async () => {
    const api = createServiceMock({ scenario: 'owner', delayMs: 0 });
    const invited = await api.invite('game', 'New@Example.com', 'approver');
    expect(invited.person).toMatchObject({ email: 'new@example.com', name: 'new@example.com', status: 'invited', role: 'approver' });
    expect(invited.inviteUrl).toBe(`${window.location.origin}/invite?mock=invited`);
    await expect(api.invite('game', 'new@example.com', 'member')).rejects.toMatchObject({ status: 409, code: 'invited_already' });
    await expect(api.invite('game', 'park@example.com', 'member')).rejects.toMatchObject({ status: 409, code: 'already_in' });
  });

  test('다른 메일로는 수락하지 못하고(403 other_email), 초대한 메일로 수락하면 그 자리로 들어간다', async () => {
    const api = createServiceMock({ scenario: 'stranger', delayMs: 0 });
    expect(await api.invitation()).toMatchObject({ project: 'game', role: 'approver', email: 'j***@example.com', forMe: false });
    await expect(api.acceptInvite()).rejects.toMatchObject({ status: 403, code: 'other_email' });

    await api.signOut();
    await api.fakeSignIn();
    expect(await api.invitation()).toMatchObject({ email: 'jung@example.com', forMe: true });
    expect(await api.acceptInvite()).toMatchObject({ key: 'game', myRole: 'approver' });
    await expect(api.invitation()).rejects.toMatchObject({ status: 404 });
  });

  test('주인은 프로젝트 키를 그대로 적어야 넘기고, 넘기면 승인자가 된다', async () => {
    const api = createServiceMock({ scenario: 'owner', delayMs: 0 });
    await expect(api.transferOwner('game', 3, 'Game')).rejects.toMatchObject({ status: 400 });
    expect(await api.transferOwner('game', 3, 'game')).toMatchObject({ key: 'game', myRole: 'approver' });
    await expect(api.transferOwner('game', 1, 'game')).rejects.toMatchObject({ status: 403, code: 'owner_only' });
  });
});

describe('설정 저장', () => {
  test('있던 파트는 지우지 못한다(400)', async () => {
    const api = createServiceMock({ scenario: 'owner', delayMs: 0 });
    const game = await api.project('game');
    await expect(
      api.saveProject('game', { label: game.label, roles: game.roles.slice(1), kinds: game.kinds, updatedAt: game.updatedAt }),
    ).rejects.toMatchObject({ status: 400, message: `파트 ${game.roles[0].key}를 지울 수 없어요. 끄기만 해요.` });
  });

  test('읽은 뒤에 다른 사람이 바꿨으면 저장하지 않는다(409)', async () => {
    const api = createServiceMock({ scenario: 'owner', delayMs: 0 });
    const game = await api.project('game');
    await expect(
      api.saveProject('game', { label: '새 이름', roles: game.roles, kinds: game.kinds, updatedAt: game.updatedAt - 1 }),
    ).rejects.toMatchObject({ status: 409 });
  });

  test('주인이 아니면 저장하지 못한다(403)', async () => {
    const api = createServiceMock({ scenario: 'member', delayMs: 0 });
    const game = await api.project('game');
    await expect(api.saveProject('game', { ...game, label: '새 이름' })).rejects.toMatchObject({ status: 403 });
  });
});

describe('에이전트 토큰', () => {
  test('발급한 토큰은 한눈에 가짜인 값이고, 두 번째 확인부터 연결된 것으로 나온다', async () => {
    const api = createServiceMock({ scenario: 'owner', delayMs: 0 });
    const issued = await api.issueAgentToken('game', 'lee의 노트북');
    expect(issued.token).toMatch(/^garlic_fake_[0-9a-f]{24}$/);
    expect((await api.connection('game', issued.id)).state).toBe('waiting');
    expect(await api.connection('game', issued.id)).toEqual({ state: 'connected', lastCallAt: expect.any(Number), tool: null });
  });

  test('이름표는 1~40자다', async () => {
    const api = createServiceMock({ scenario: 'owner', delayMs: 0 });
    await expect(api.issueAgentToken('game', ' ')).rejects.toMatchObject({ status: 400 });
    await expect(api.issueAgentToken('game', 'a'.repeat(41))).rejects.toMatchObject({ status: 400 });
  });
});

describe('서버에 있는 기능만', () => {
  test('serverGaps를 켜면 서버에 없는 기능을 진짜 구현과 같이 501로 거절한다', async () => {
    const api = createServiceMock({ scenario: 'owner', delayMs: 0, serverGaps: true });
    expect([...api.missing].sort()).toEqual(['copyFrom', 'weekly']);
    await expect(api.weekly('game')).rejects.toMatchObject({ status: 501, code: 'not_on_server' });
  });
});

describe('닫기, 되살리기, 탈퇴', () => {
  test('닫은 프로젝트는 팀원에게 없는 프로젝트이고 주인 목록에만 닫힘으로 남으며, 주인만 되살린다', async () => {
    const owner = createServiceMock({ scenario: 'owner', delayMs: 0 });
    await expect(owner.closeProject('game', 'gam')).rejects.toMatchObject({ status: 400 });
    await owner.closeProject('game', 'game');
    await expect(owner.project('game')).rejects.toMatchObject({ status: 404 });
    expect((await owner.account())?.projects.find((p) => p.key === 'game')?.closed).toBe(true);
    expect((await owner.reopenProject('game')).closed).toBe(false);
    await expect(owner.reopenProject('game')).rejects.toMatchObject({ status: 409, code: 'not_closed' });

    const member = createServiceMock({ scenario: 'member', delayMs: 0 });
    await expect(member.reopenProject('game')).rejects.toMatchObject({ status: 404 });
  });

  test('닫지 않은 프로젝트의 주인은 탈퇴하지 못하고, 팀원은 탈퇴하면 로그인이 풀리고 자리가 없어진다', async () => {
    const owner = createServiceMock({ scenario: 'owner', delayMs: 0 });
    await expect(owner.leave()).rejects.toMatchObject({ status: 409, code: 'owner_of_projects' });

    const member = createServiceMock({ scenario: 'member', delayMs: 0 });
    await member.leave();
    expect(await member.account()).toBeNull();
    await member.fakeSignIn();
    expect((await member.account())?.projects).toEqual([]);
  });
});

describe('팀원 자리', () => {
  test('승인, 팀 지식, 작업 기록, 작업 중 표시는 읽고, 승인, 반려, 고치기, 강제 해제는 403(approver_only)이다', async () => {
    const member = createServiceMock({ scenario: 'member', delayMs: 0 });
    const waiting = await member.reviews('game');
    expect(waiting.waiting.count).toBe(4);
    await expect(member.items('game', {})).resolves.toMatchObject({ total: 10 });
    await expect(member.item('game', 12)).resolves.toMatchObject({ id: 12 });
    await expect(member.logs('game', {})).resolves.toMatchObject({ total: 4 });
    await expect(member.claims('game')).resolves.toMatchObject({ items: [{ id: 7 }, { id: 5 }] });

    const [first] = waiting.items;
    const refused = { status: 403, code: 'approver_only' };
    await expect(member.approveItem('game', first.id, first.updatedAt)).rejects.toMatchObject(refused);
    await expect(member.rejectItem('game', first.id, first.updatedAt)).rejects.toMatchObject(refused);
    await expect(
      member.editItem('game', first.id, { title: first.title, summary: first.summary, roles: first.roles, updatedAt: first.updatedAt }),
    ).rejects.toMatchObject(refused);
    await expect(member.releaseClaim('game', 7)).rejects.toMatchObject(refused);
    expect((await member.reviews('game')).waiting.count).toBe(4);
  });

  test('자리가 없는 프로젝트는 읽기도 404다', async () => {
    const member = createServiceMock({ scenario: 'member', delayMs: 0 });
    await expect(member.reviews('order')).rejects.toMatchObject({ status: 404, code: 'not_found' });
  });
});

describe('가짜 화면 도구', () => {
  test('다음 요청 실패시키기는 바로 다음 요청 하나만 503으로 거절한다', async () => {
    const api = createServiceMock({ scenario: 'owner', delayMs: 0 });
    api.controls.failNext = true;
    await expect(api.project('game')).rejects.toMatchObject({ status: 503 });
    await expect(api.project('game')).resolves.toMatchObject({ key: 'game' });
  });
});

describe('할 일 날짜', () => {
  test('없는 날짜와 마감보다 늦은 시작일은 서버처럼 거절한다', async () => {
    const api = createServiceMock({ scenario: 'owner', delayMs: 0 });
    const base = { title: '날짜', body: '', role: null };
    await expect(api.createTask('game', { ...base, startOn: null, dueOn: '2026-02-30' })).rejects.toMatchObject({ status: 400 });
    await expect(api.createTask('game', { ...base, startOn: '2026-12-10', dueOn: '2026-12-09' })).rejects.toMatchObject({ status: 400 });
    const made = await api.createTask('game', { ...base, startOn: '2026-12-08', dueOn: '2026-12-08' });
    expect(made).toMatchObject({ startOn: '2026-12-08', dueOn: '2026-12-08' });
  });
});
