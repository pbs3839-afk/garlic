import {
  ApiError,
  SERVER_MISSING,
  type Account,
  type LoginRefusal,
  type MissingFeature,
  type ProjectDetail,
  type ProjectSummary,
  type ServiceApi,
  type TaskFilter,
} from './api';
import { notifyLoginRequired } from './changes';

const UNREACHABLE = '서버에 닿지 못했어요. 서버가 떠 있는지, 인터넷이 이어졌는지 확인하고 다시 해 주세요.';

const project = (key: string) => `/api/projects/${encodeURIComponent(key)}`;
const loginRequest = (id: string) => `/api/agent-login/requests/${encodeURIComponent(id)}`;

function queryString(values: object): string {
  const params = new URLSearchParams();
  for (const [key, value] of Object.entries(values)) {
    if (value !== undefined && value !== null && value !== '') params.set(key, String(value));
  }
  const text = params.toString();
  return text === '' ? '' : `?${text}`;
}

/** 할 일 목록의 조건. 담당자는 이름마다 assignee를 한 번씩 적는다. */
function taskQuery(filter?: TaskFilter): string {
  if (!filter) return '';
  const parts: string[] = [];
  if (filter.status.length > 0) parts.push(`status=${filter.status.join(',')}`);
  for (const name of filter.assignees) parts.push(`assignee=${encodeURIComponent(name)}`);
  if (filter.unassigned) parts.push('unassigned=true');
  return parts.length === 0 ? '' : `?${parts.join('&')}`;
}

function isErrorBody(data: unknown): data is { error: string; message: string } {
  if (typeof data !== 'object' || data === null) return false;
  const body = data as Record<string, unknown>;
  return typeof body.error === 'string' && typeof body.message === 'string';
}

interface SendInit {
  method: string;
  headers: Record<string, string>;
  body?: unknown;
  credentials: RequestCredentials;
  unreachable: string;
}

async function sendJson<T>(url: string, init: SendInit): Promise<T> {
  const headers = { ...init.headers };
  if (init.body !== undefined) headers['Content-Type'] = 'application/json';

  let response: Response;
  try {
    response = await fetch(url, {
      method: init.method,
      headers,
      body: init.body === undefined ? undefined : JSON.stringify(init.body),
      credentials: init.credentials,
      cache: 'no-store',
    });
  } catch {
    throw new ApiError(0, 'unreachable', init.unreachable);
  }

  if (response.status === 204) return undefined as T;

  let data: unknown = null;
  try {
    data = await response.json();
  } catch {
    data = null;
  }

  if (!response.ok) {
    if (isErrorBody(data)) throw new ApiError(response.status, data.error, data.message);
    throw new ApiError(
      response.status,
      'unknown',
      `서버가 이유를 주지 않고 거절했어요(HTTP ${response.status}). 서버가 떠 있는지 확인하고 다시 해 주세요.`,
    );
  }
  if (data === null) {
    throw new ApiError(response.status, 'unknown', '서버의 답을 읽지 못했어요. 서버 로그를 확인해 주세요.');
  }
  return data as T;
}

function notOnServer(feature: MissingFeature): Promise<never> {
  return Promise.reject(
    new ApiError(501, 'not_on_server', `서버에 아직 없는 기능이에요(${feature}). 화면이 이 기능을 부르지 않게 고쳐 주세요.`),
  );
}

export function createHttpServiceApi(): ServiceApi {
  let csrf: string | null = null;

  function loginRequired() {
    csrf = null;
    notifyLoginRequired();
  }

  async function send<T>(method: string, path: string, body?: unknown): Promise<T> {
    const headers: Record<string, string> = { Accept: 'application/json' };
    if (method !== 'GET' && csrf !== null) headers['X-Garlic-Csrf'] = csrf;
    try {
      return await sendJson<T>(path, { method, headers, body, credentials: 'same-origin', unreachable: UNREACHABLE });
    } catch (problem) {
      if (problem instanceof ApiError && problem.status === 401) loginRequired();
      throw problem;
    }
  }

  return {
    missing: SERVER_MISSING,

    async account() {
      try {
        const account = await sendJson<Account | undefined>('/api/me', {
          method: 'GET',
          headers: { Accept: 'application/json' },
          credentials: 'same-origin',
          unreachable: UNREACHABLE,
        });
        if (account === undefined) {
          csrf = null;
          return null;
        }
        csrf = account.csrf;
        return account;
      } catch (problem) {
        if (problem instanceof ApiError && problem.status === 401) {
          csrf = null;
          return null;
        }
        throw problem;
      }
    },

    signInUrl: (next) => `/auth/google?next=${encodeURIComponent(next)}`,

    async loginRefusal() {
      const refusal = await sendJson<LoginRefusal | undefined>('/auth/refusal', {
        method: 'GET',
        headers: { Accept: 'application/json' },
        credentials: 'same-origin',
        unreachable: UNREACHABLE,
      });
      return refusal ?? null;
    },

    async signOut() {
      await send<void>('POST', '/auth/logout');
      csrf = null;
    },

    async leave() {
      await send<void>('POST', '/api/me/leave');
      csrf = null;
    },

    templates: () => send('GET', '/api/templates'),
    checkKey: (key) => send('GET', `/api/project-keys/${encodeURIComponent(key)}`),

    createProject(input) {
      if (input.copyFrom !== null) return notOnServer('copyFrom');
      const { spaceId, label, key, templateId } = input;
      return send<ProjectSummary>('POST', '/api/projects', { spaceId, label, key, templateId });
    },

    project: (key) => send<ProjectDetail>('GET', project(key)),
    overview: (key) => send('GET', `${project(key)}/overview`),

    issueAgentToken: (key, label) => send('POST', `${project(key)}/agent-tokens`, { label }),
    connection: (key, tokenId) => send('GET', `${project(key)}/agent-tokens/${tokenId}/connection`),
    revokeAgentToken: async (key, tokenId) => {
      await send('POST', `${project(key)}/agent-tokens/${tokenId}/revoke`);
    },

    people: (key) => send('GET', `${project(key)}/people`),
    invite: (key, email, role) => send('POST', `${project(key)}/invites`, { email, role }),
    cancelInvite: async (key, inviteId) => {
      await send('POST', `${project(key)}/invites/${inviteId}/cancel`);
    },
    changeRole: (key, personId, role) => send('PATCH', `${project(key)}/people/${personId}`, { role }),
    removePerson: async (key, personId) => {
      await send('POST', `${project(key)}/people/${personId}/remove`);
    },
    transferOwner: (key, personId, typedKey) => send('POST', `${project(key)}/owner`, { personId, typedKey }),

    invitation: () => send('GET', '/api/invite'),
    acceptInvite: () => send('POST', '/api/invite/accept'),

    reviews: (key) => send('GET', `${project(key)}/reviews`),
    items: (key, query) => send('GET', `${project(key)}/items${queryString(query)}`),
    settingVersions: (key) => send('GET', `${project(key)}/setting-versions`),
    item: (key, id) => send('GET', `${project(key)}/items/${id}`),
    approveItem: async (key, id, updatedAt, setting) => {
      await send('POST', `${project(key)}/items/${id}/approve`, setting ? { updatedAt, setting } : { updatedAt });
    },
    settingChoices: (key) => send('GET', `${project(key)}/setting-choices`),
    pickSetting: (key, itemId, picked) => send('POST', `${project(key)}/setting-choices/items/${itemId}/pick`, { picked }),
    setSettingUse: (key, itemId, use) => send('POST', `${project(key)}/setting-choices/items/${itemId}/use`, use),
    createSettingGroup: (key, label, pick) => send('POST', `${project(key)}/setting-choices/groups`, { label, pick }),
    updateSettingGroup: (key, groupId, label, pick) =>
      send('PATCH', `${project(key)}/setting-choices/groups/${groupId}`, { label, pick }),
    rejectItem: async (key, id, updatedAt) => {
      await send('POST', `${project(key)}/items/${id}/reject`, { updatedAt });
    },
    editItem: async (key, id, edit) => {
      await send('PATCH', `${project(key)}/items/${id}`, edit);
    },
    claims: (key) => send('GET', `${project(key)}/claims`),
    releaseClaim: async (key, claimId) => {
      await send('POST', `${project(key)}/claims/${claimId}/release`);
    },
    logs: (key, query) => send('GET', `${project(key)}/logs${queryString(query)}`),

    tasks: (key, filter) => send('GET', `${project(key)}/tasks${taskQuery(filter)}`),
    createTask: (key, input) => send('POST', `${project(key)}/tasks`, input),
    takeTask: (key, id, updatedAt) => send('POST', `${project(key)}/tasks/${id}/take`, { updatedAt }),
    releaseTask: (key, id, updatedAt) => send('POST', `${project(key)}/tasks/${id}/release`, { updatedAt }),
    finishTask: (key, id, updatedAt) => send('POST', `${project(key)}/tasks/${id}/done`, { updatedAt }),
    dropTask: (key, id, updatedAt) => send('POST', `${project(key)}/tasks/${id}/drop`, { updatedAt }),
    changeTaskDates: (key, id, dates, updatedAt) => send('POST', `${project(key)}/tasks/${id}/dates`, { ...dates, updatedAt }),

    saveProject: (key, edit) => send<ProjectDetail>('PATCH', project(key), edit),
    closeProject: async (key, typedKey) => {
      await send('POST', `${project(key)}/close`, { typedKey });
    },
    reopenProject: (key) => send<ProjectSummary>('POST', `${project(key)}/reopen`),
    addItem: (key, input) => send('POST', `${project(key)}/items`, input),
    retireItem: async (key, id, updatedAt) => {
      await send('POST', `${project(key)}/items/${id}/retire`, { updatedAt });
    },
    setGuard: (key, id, guard, updatedAt) =>
      send('POST', `${project(key)}/items/${id}/guard`, { kind: guard?.kind ?? null, check: guard?.check ?? null, updatedAt }),
    slippedRules: (key) => send('GET', `${project(key)}/items/slipped`),
    unusedRules: (key) => send('GET', `${project(key)}/items/unused`),
    projectHistory: (key) => send('GET', `${project(key)}/history`),
    githubWebhook: (key) => send('GET', `${project(key)}/github-webhook`),
    renewGithubWebhook: (key) => send('POST', `${project(key)}/github-webhook`),
    offGithubWebhook: (key) => send('POST', `${project(key)}/github-webhook/off`),
    weekly: () => notOnServer('weekly'),

    agentLoginRequest: (id) => send('GET', loginRequest(id)),
    approveAgentLogin: (id) => send('POST', `${loginRequest(id)}/approve`),
    denyAgentLogin: (id) => send('POST', `${loginRequest(id)}/deny`),
    agentLogins: (key) => send('GET', `${project(key)}/agent-logins`),
    revokeAgentLogin: async (key, id) => {
      await send('POST', `${project(key)}/agent-logins/${id}/revoke`);
    },
    startHostedLogin: (key, service) => send('POST', `${project(key)}/agent-logins/hosted-start/${service}`),
  };
}
