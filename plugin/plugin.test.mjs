
import assert from 'node:assert/strict';
import fs from 'node:fs';
import path from 'node:path';
import { test } from 'node:test';
import { fileURLToPath } from 'node:url';

const PLUGIN = path.dirname(fileURLToPath(import.meta.url));
const REPO = path.dirname(PLUGIN);

const read = (...parts) => fs.readFileSync(path.join(...parts), 'utf8');
const json = (...parts) => JSON.parse(read(...parts));

function frontmatter(text) {
  const match = /^---\n([\s\S]*?)\n---\n/.exec(text);
  assert.ok(match, '머리말(---)이 없다');
  return Object.fromEntries(
    match[1].split('\n').map((line) => {
      const at = line.indexOf(':');
      return [line.slice(0, at).trim(), line.slice(at + 1).trim()];
    }),
  );
}

function files(dir) {
  return fs.readdirSync(dir, { withFileTypes: true }).flatMap((entry) => {
    const full = path.join(dir, entry.name);
    if (entry.isDirectory()) return files(full);
    return entry.name.endsWith('.test.mjs') ? [] : [full];
  });
}

test('마켓의 플러그인 이름과 플러그인 매니페스트의 이름이 같다', () => {
  const market = json(REPO, '.claude-plugin', 'marketplace.json');
  const manifest = json(PLUGIN, '.claude-plugin', 'plugin.json');

  assert.equal(market.plugins.length, 1);
  assert.equal(market.plugins[0].name, manifest.name);
  assert.equal(path.resolve(REPO, market.plugins[0].source), PLUGIN);
  assert.match(manifest.name, /^[a-z][a-z0-9-]*$/);
});

test('플러그인 폴더의 LICENSE는 저장소의 LICENSE와 같다', () => {
  assert.equal(read(PLUGIN, 'LICENSE'), read(REPO, 'LICENSE'));
});

test('버전을 적지 않아 커밋이 바뀔 때마다 팀원이 새 내용을 받는다', () => {
  const market = json(REPO, '.claude-plugin', 'marketplace.json');
  const manifest = json(PLUGIN, '.claude-plugin', 'plugin.json');

  assert.equal(manifest.version, undefined);
  assert.equal(market.plugins[0].version, undefined);
});

test('훅 설정은 플러그인 안의 파일만 부르고, 그 파일이 있다', () => {
  const { hooks } = json(PLUGIN, 'hooks', 'hooks.json');

  assert.deepEqual(Object.keys(hooks).sort(), ['PreToolUse', 'SessionStart', 'UserPromptSubmit']);
  assert.equal(hooks.PreToolUse[0].matcher, 'Edit|Write|NotebookEdit');
  for (const groups of Object.values(hooks)) {
    for (const group of groups) {
      for (const hook of group.hooks) {
        assert.equal(hook.type, 'command');
        assert.equal(hook.command, 'node');
        assert.equal(hook.args.length, 1);
        assert.match(hook.args[0], /^\$\{CLAUDE_PLUGIN_ROOT\}\/hooks\/[a-z-]+\.mjs$/);
        const file = hook.args[0].replace('${CLAUDE_PLUGIN_ROOT}', PLUGIN);
        assert.ok(fs.existsSync(file), `${hook.args[0]} 파일이 없다`);
      }
    }
  }
});

test('스킬마다 이름과 설명이 있고, 이름이 폴더 이름과 같다', () => {
  const names = fs.readdirSync(path.join(PLUGIN, 'skills')).sort();

  assert.deepEqual(names, ['brief', 'init-project', 'login', 'recommend-skills', 'setup-check', 'team-writing']);
  for (const name of names) {
    const meta = frontmatter(read(PLUGIN, 'skills', name, 'SKILL.md'));
    assert.equal(meta.name, name);
    assert.ok(meta.description.length >= 20, `${name}의 설명이 너무 짧다`);
    assert.ok(meta.description.length <= 1536, `${name}의 설명이 너무 길다`);
  }
  assert.equal(frontmatter(read(PLUGIN, 'skills', 'init-project', 'SKILL.md'))['disable-model-invocation'], 'true');
});

test('로그인 스킬은 동의를 기다릴 수 있는 명령마다 Bash 도구의 timeout을 6분으로 주게 한다', () => {
  // GARLIC_SERVER가 있으면 --server 없이 돌려도 5분까지 기다린다. Bash 도구의 기본 제한은 2분이다.
  const steps = fs.readFileSync(path.join(PLUGIN, 'skills', 'login', 'SKILL.md'), 'utf8').split(/^(?=\d+\. )/m);
  const waiting = steps.filter((step) => /login\.mjs"(?! --status)/.test(step));

  assert.equal(waiting.length, 2);
  for (const step of waiting) {
    assert.match(step, /timeout을 360000/);
  }
});

test('에이전트 파일의 틀에 든 지침 문구는 docs/prompts/agent.md 의 것과 같다', () => {
  const prompt = /```\n([\s\S]*?)\n```/.exec(read(REPO, 'docs', 'prompts', 'agent.md'))[1];
  const template = read(PLUGIN, 'skills', 'init-project', 'templates', 'agent.md');

  assert.ok(prompt.startsWith('너는 이 팀의 [역할] 에이전트다.'));
  assert.equal(template.replace(/^---\n[\s\S]*?\n---\n\n/, '').trimEnd(), prompt);
  assert.equal(frontmatter(template).name, '[역할]');
});

test('초기 세팅의 틀은 토큰 없이 로그인으로 붙고, 이 플러그인을 켠다', () => {
  const mcp = json(PLUGIN, 'skills', 'init-project', 'templates', 'mcp.json');
  const settings = json(PLUGIN, 'skills', 'init-project', 'templates', 'settings.json');
  const market = json(REPO, '.claude-plugin', 'marketplace.json');
  const manifest = json(PLUGIN, '.claude-plugin', 'plugin.json');

  assert.equal(mcp.mcpServers.garlic.type, 'http');
  assert.equal(mcp.mcpServers.garlic.url, '[서버 주소]/p/[프로젝트 키]/mcp');
  assert.equal(mcp.mcpServers.garlic.headers, undefined);
  assert.deepEqual(Object.keys(settings.extraKnownMarketplaces), [market.name]);
  assert.deepEqual(settings.enabledPlugins, { [`${manifest.name}@${market.name}`]: true });
});

test('플러그인 파일에 토큰처럼 보이는 값이 없다', () => {
  for (const file of files(PLUGIN)) {
    const text = fs.readFileSync(file, 'utf8');
    for (const match of text.matchAll(/Bearer\s+([^\s"'`]+)/g)) {
      assert.ok(
        match[1].startsWith('${') || match[1] === '개인' || match[1] === '관리',
        `${path.relative(REPO, file)} 에 Bearer 뒤의 값이 그대로 적혀 있다`,
      );
    }
    assert.doesNotMatch(text, /\b(sk|ghp|gho|xox[abp])[-_][A-Za-z0-9_-]{16,}/, path.relative(REPO, file));
  }
});

test('Claude Code, Codex, Gemini CLI, Cursor의 설정은 같은 서버를 쓰고 토큰 없이 로그인으로 붙는다', () => {
  const claude = json(REPO, '.mcp.json').mcpServers.garlic;
  const url = claude.url;
  const toml = read(REPO, '.codex', 'config.toml');
  const section = /^\[mcp_servers\.garlic\]\n([\s\S]*?)(?=\n\[|(?![\s\S]))/m.exec(toml)?.[1] ?? '';
  const value = (key) => new RegExp(`^${key} = "([^"]*)"$`, 'm').exec(section)?.[1];
  const gemini = json(REPO, '.gemini', 'settings.json').mcpServers.garlic;
  const cursor = json(REPO, '.cursor', 'mcp.json').mcpServers.garlic;

  assert.equal(claude.headers, undefined);
  assert.deepEqual(cursor, { url });
  assert.equal(value('url'), url);
  assert.doesNotMatch(toml, /bearer_token|http_headers|env_http_headers|Authorization/);
  assert.equal(gemini.httpUrl, url);
  assert.equal(gemini.headers, undefined);
});

test('Codex와 Gemini CLI의 훅 설정은 플러그인의 훅 연결 파일을 부르고, 그 파일이 있다', () => {
  const codex = json(REPO, '.codex', 'hooks.json').hooks;
  const gemini = json(REPO, '.gemini', 'settings.json').hooks;
  const commands = (groups) => groups.flatMap((group) => group.hooks.map((hook) => hook.command));

  assert.deepEqual(Object.keys(codex).sort(), ['PreToolUse', 'SessionStart', 'UserPromptSubmit']);
  assert.equal(codex.PreToolUse[0].matcher, 'apply_patch');
  assert.deepEqual(Object.keys(gemini).sort(), ['BeforeAgent', 'BeforeTool', 'SessionStart']);
  assert.equal(gemini.BeforeTool[0].matcher, 'write_file|replace');

  const cases = [
    [commands(codex.SessionStart), 'codex.mjs', 'session-start'],
    [commands(codex.PreToolUse), 'codex.mjs', 'claim-check'],
    [commands(codex.UserPromptSubmit), 'codex.mjs', 'news'],
    [commands(gemini.SessionStart), 'gemini.mjs', 'session-start'],
    [commands(gemini.BeforeTool), 'gemini.mjs', 'claim-check'],
    [commands(gemini.BeforeAgent), 'gemini.mjs', 'news'],
  ];
  for (const [list, file, kind] of cases) {
    assert.equal(list.length, 1);
    assert.match(list[0], new RegExp(`^node "[^"]+/plugin/hooks/${file.replace('.', '\\.')}" ${kind}$`));
    assert.ok(fs.existsSync(path.join(PLUGIN, 'hooks', file)), `${file} 파일이 없다`);
  }
});

test('GEMINI.md는 AGENTS.md만 불러온다', () => {
  const imports = read(REPO, 'GEMINI.md').match(/^@\S+$/gm);
  assert.deepEqual(imports, ['@./AGENTS.md']);
});
