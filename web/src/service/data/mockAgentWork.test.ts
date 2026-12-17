import { describe, expect, test } from 'vitest';
import type { ReviewItem } from './api';
import { createServiceMock, type ServiceMock } from './mock';

const owner = () => createServiceMock({ scenario: 'owner', delayMs: 0 });

async function proposal(api: ServiceMock, id: number): Promise<ReviewItem> {
  const found = (await api.reviews('game')).items.find((x) => x.id === id);
  if (!found) throw new Error(`검토 필요 목록에 항목(#${id})이 없다`);
  return found;
}

describe('검토 필요', () => {
  test('기다리는 건수와 가장 오래된 시각을 준다', async () => {
    const reviews = await owner().reviews('game');
    expect(reviews.waiting.count).toBe(4);
    expect(reviews.waiting.oldestCreatedAt).toBe(Math.min(...reviews.items.map((x) => x.createdAt)));
    expect(reviews.items.map((x) => x.id)).toEqual([14, 15, 12, 16]);
  });

  test('기다리는 것이 없으면 oldestCreatedAt은 null이다', async () => {
    const api = owner();
    for (const each of (await api.reviews('game')).items) {
      await api.rejectItem('game', each.id, each.updatedAt);
    }
    expect(await api.reviews('game')).toEqual({ waiting: { count: 0, oldestCreatedAt: null }, items: [] });
  });

  test('대체 제안에는 바꾸려는 항목이 붙어 온다', async () => {
    expect((await proposal(owner(), 14)).replaces).toEqual({
      id: 3,
      title: '목록 API는 한 번에 20건씩 준다',
      summary: '목록을 주는 모든 API는 한 번에 20건을 주고 다음 쪽 번호를 같이 준다.',
      status: 'valid',
      approvedBy: 'lead',
    });
  });

  test('에이전트가 붙기 전 프로젝트는 빈 목록을 준다', async () => {
    const api = owner();
    expect(await api.reviews('order')).toEqual({ waiting: { count: 0, oldestCreatedAt: null }, items: [] });
    expect(await api.items('order', {})).toMatchObject({ total: 0, items: [] });
    expect(await api.logs('order', {})).toMatchObject({ total: 0, items: [] });
    expect(await api.claims('order')).toEqual({ items: [] });
  });
});

describe('승인', () => {
  test('승인하면 따르는 중이 되고 목록에서 빠지며, 승인한 사람이 남는다', async () => {
    const api = owner();
    await api.approveItem('game', 12, (await proposal(api, 12)).updatedAt);
    expect((await api.reviews('game')).items.map((x) => x.id)).toEqual([14, 15, 16]);
    expect(await api.item('game', 12)).toMatchObject({ status: 'valid', approvedBy: 'lee' });
  });

  test('대체 제안을 승인하면 옛 항목이 폐기되고, 같은 항목을 바꾸자던 다른 제안은 막힌다', async () => {
    const api = owner();
    const first = await proposal(api, 14);
    const second = await proposal(api, 15);

    await api.approveItem('game', 14, first.updatedAt);

    expect((await proposal(api, 15)).replaces?.status).toBe('retired');
    await expect(api.approveItem('game', 15, second.updatedAt)).rejects.toMatchObject({ status: 409, code: 'replaced_already' });
    await api.rejectItem('game', 15, second.updatedAt);
    expect((await api.item('game', 15)).status).toBe('retired');
  });

  test('읽은 뒤에 바뀐 항목은 409 changed', async () => {
    const api = owner();
    const before = await proposal(api, 12);
    await api.editItem('game', 12, { title: '주문 번호는 서버가 발급한다', summary: before.summary, roles: before.roles, updatedAt: before.updatedAt });

    await expect(api.approveItem('game', 12, before.updatedAt)).rejects.toMatchObject({ status: 409, code: 'changed' });
    await expect(api.rejectItem('game', 12, before.updatedAt)).rejects.toMatchObject({ status: 409, code: 'changed' });
    await expect(
      api.editItem('game', 12, { title: '다른 제목', summary: before.summary, roles: before.roles, updatedAt: before.updatedAt }),
    ).rejects.toMatchObject({ status: 409, code: 'changed' });
    expect((await api.reviews('game')).waiting.count).toBe(4);
  });

  test('이미 처리된 항목을 다시 누르면 409 changed', async () => {
    const api = owner();
    const before = await proposal(api, 16);
    await api.approveItem('game', 16, before.updatedAt);
    await expect(api.approveItem('game', 16, before.updatedAt)).rejects.toMatchObject({ status: 409, code: 'changed' });
  });

  test('제목이 같은 유효 항목이 있으면 409 title_taken', async () => {
    const api = owner();
    const before = await proposal(api, 12);
    await api.editItem('game', 12, { title: '목록 API는 한 번에 20건씩 준다', summary: before.summary, roles: before.roles, updatedAt: before.updatedAt });

    await expect(api.approveItem('game', 12, (await proposal(api, 12)).updatedAt)).rejects.toMatchObject({ status: 409, code: 'title_taken' });
  });

  test('없는 항목은 404 not_found', async () => {
    await expect(owner().approveItem('game', 999, 0)).rejects.toMatchObject({ status: 404, code: 'not_found' });
  });
});

describe('고치기', () => {
  const valid = { title: '제목', summary: '요약', roles: ['backend'] };

  test('고치면 제목, 요약, 파트가 바뀌고 updatedAt이 커지며 바뀐 기록에 남는다', async () => {
    const api = owner();
    const before = await proposal(api, 12);

    await api.editItem('game', 12, { ...valid, updatedAt: before.updatedAt });

    const after = await proposal(api, 12);
    expect(after).toMatchObject({ id: 12, title: '제목', summary: '요약', roles: ['backend'], createdAt: before.createdAt });
    expect(after.updatedAt).toBeGreaterThan(before.updatedAt);
    expect((await api.item('game', 12)).history.map((x) => x.change)).toEqual(['create', 'edit']);
  });

  test.each([
    ['빈 제목', { title: '' }],
    ['121자 제목', { title: '가'.repeat(121) }],
    ['빈 요약', { summary: '   ' }],
    ['301자 요약', { summary: '가'.repeat(301) }],
    ['파트 없음', { roles: [] }],
    ['없는 파트', { roles: ['ghost'] }],
  ])('%s은 400 invalid', async (_name, wrong) => {
    const api = owner();
    const before = await proposal(api, 12);

    await expect(api.editItem('game', 12, { ...valid, ...wrong, updatedAt: before.updatedAt })).rejects.toMatchObject({
      status: 400,
      code: 'invalid',
    });
    expect(await proposal(api, 12)).toEqual(before);
  });

  test('글자 수는 코드 포인트로 센다', async () => {
    const api = owner();
    const before = await proposal(api, 12);
    await api.editItem('game', 12, { ...valid, title: '𠀀'.repeat(120), updatedAt: before.updatedAt });
    expect((await proposal(api, 12)).title).toBe('𠀀'.repeat(120));
  });
});

describe('작업 중 표시', () => {
  test('살아 있는 표시를 준다', async () => {
    const claims = await owner().claims('game');
    expect(claims.items.map((x) => x.id)).toEqual([7, 5]);
    expect(claims.items[0]).toMatchObject({ owner: 'kim', role: 'backend', branch: 'feat/order-api', areas: ['src/server/order'] });
    expect(claims.items[0]).not.toHaveProperty('status');
  });

  test('강제 해제하면 목록에서 빠지고, 다시 하면 409 released_already', async () => {
    const api = owner();
    await api.releaseClaim('game', 7);
    expect((await api.claims('game')).items.map((x) => x.id)).toEqual([5]);
    await expect(api.releaseClaim('game', 7)).rejects.toMatchObject({ status: 409, code: 'released_already' });
  });

  test('없는 표시는 404 not_found', async () => {
    await expect(owner().releaseClaim('game', 999)).rejects.toMatchObject({ status: 404, code: 'not_found' });
  });
});

describe('항목 목록', () => {
  test('최근에 바뀐 것부터 주고, 본문과 이유는 싣지 않는다', async () => {
    const page = await owner().items('game', {});

    expect(page).toMatchObject({ total: 11, offset: 0, limit: 30 });
    const stamps = page.items.map((x) => x.updatedAt);
    expect(stamps).toEqual([...stamps].sort((a, b) => b - a));
    expect(page.items[0]).not.toHaveProperty('body');
    expect(page.items[0]).not.toHaveProperty('reason');
  });

  test('상태, 분류, 파트, 찾는 말로 거른다', async () => {
    const api = owner();
    const ids = async (query: Parameters<ServiceMock['items']>[1]) => (await api.items('game', query)).items.map((x) => x.id);

    expect(await ids({ status: 'valid' })).toEqual([10, 9, 8, 2, 3, 11]);
    expect(await ids({ status: 'retired' })).toEqual([1]);
    expect((await ids({ kind: 'decision' })).sort()).toEqual([12, 8]);
    expect(await ids({ status: 'valid', role: 'frontend' })).toEqual([3]);
    expect(await ids({ q: '화면에 보이는' })).toEqual([2]);
    expect(await ids({ q: ' 보이는   화면에 ' })).toEqual([2]);
    expect(await ids({ q: '보이는 없는낱말' })).toEqual([]);
    expect((await ids({ q: 'HP' })).sort()).toEqual([1, 2]);
  });

  test('나눠서 주고, 건수는 1에서 100 사이로 맞춘다', async () => {
    const api = owner();

    const first = await api.items('game', { status: 'valid', limit: 2 });
    expect(first.items.map((x) => x.id)).toEqual([10, 9]);
    expect(first.total).toBe(6);
    expect((await api.items('game', { status: 'valid', limit: 2, offset: 4 })).items.map((x) => x.id)).toEqual([3, 11]);
    expect(await api.items('game', { limit: 1000, offset: -3 })).toMatchObject({ limit: 100, offset: 0 });
  });

  test('없는 상태, 분류, 파트는 400 invalid', async () => {
    const api = owner();

    await expect(api.items('game', { status: 'done' as never })).rejects.toMatchObject({ status: 400, code: 'invalid' });
    await expect(api.items('game', { kind: 'memo' })).rejects.toMatchObject({ status: 400, code: 'invalid' });
    await expect(api.items('game', { role: 'devops' })).rejects.toMatchObject({ status: 400, code: 'invalid' });
  });
});

describe('항목 하나', () => {
  test('본문, 이유, 대체 관계, 바뀐 기록을 준다', async () => {
    const api = owner();

    const next = await api.item('game', 2);
    expect(next.body).toContain('체력');
    expect(next.replaces).toEqual({ id: 1, title: '체력은 HP로 적는다', status: 'retired' });
    expect(next.replacedBy).toBeNull();
    expect((await api.item('game', 1)).replacedBy).toEqual({ id: 2, title: '체력은 hp로 적는다', status: 'valid' });
    const decision = await api.item('game', 8);
    expect(decision.reason).toContain('크레딧');
    expect(decision.approvedBy).toBe('lee');
    expect(decision.approvedAt).not.toBeNull();
    expect(decision.history.map((x) => x.change)).toEqual(['create', 'approve']);
  });

  test('대체 제안을 승인하면 두 항목의 바뀐 기록에 남는다', async () => {
    const api = owner();
    await api.approveItem('game', 14, (await proposal(api, 14)).updatedAt);

    const approved = await api.item('game', 14);
    expect(approved.status).toBe('valid');
    expect(approved.history.map((x) => x.change)).toEqual(['create', 'approve']);
    expect(approved.history[1]).toMatchObject({ changedBy: 'lee', via: 'human' });
    const old = await api.item('game', 3);
    expect(old.status).toBe('retired');
    expect(old.replacedBy?.id).toBe(14);
    expect(old.history.map((x) => x.change)).toEqual(['create', 'approve', 'retire']);
  });

  test('없는 항목은 404 not_found', async () => {
    await expect(owner().item('game', 999)).rejects.toMatchObject({ status: 404, code: 'not_found' });
  });
});

describe('작업 기록 목록', () => {
  test('최근 것부터 주고, 근거로 쓴 항목을 같이 준다', async () => {
    const page = await owner().logs('game', {});

    expect(page.total).toBe(4);
    expect(page.items.map((x) => x.id)).toEqual([21, 20, 19, 18]);
    expect(page.items[0].items).toEqual([{ id: 3, title: '목록 API는 한 번에 20건씩 준다', status: 'valid' }]);
    expect(page.items[1]).toMatchObject({ nextRole: 'backend', branch: 'feat/login', pr: '12' });
  });

  test('파트를 적으면 그 파트가 한 일과 그 파트에 넘긴 일을 준다', async () => {
    const api = owner();
    const ids = async (query: Parameters<ServiceMock['logs']>[1]) => (await api.logs('game', query)).items.map((x) => x.id);

    expect(await ids({ role: 'backend' })).toEqual([21, 20]);
    expect(await ids({ role: 'frontend' })).toEqual([20, 18]);
    expect(await ids({ q: 'feat/hud' })).toEqual([18]);
    expect(await ids({ q: 'park' })).toEqual([19]);
    expect(await ids({ limit: 1, offset: 1 })).toEqual([20]);
    await expect(api.logs('game', { role: 'devops' })).rejects.toMatchObject({ status: 400, code: 'invalid' });
  });
});
