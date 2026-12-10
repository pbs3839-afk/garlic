import { createHash } from 'node:crypto';
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

export const REPO = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '../..');

const VERB = /@(Get|Post|Put|Delete|Patch)Mapping(?:\s*\(([^)]*)\))?/g;
const BANNED_TOOL_PARAMS = new Set(['member', 'project', 'user', 'user_id', 'userId', 'author', 'email']);

export function snake(name) {
  return name.replace(/[A-Z]/g, (letter) => `_${letter.toLowerCase()}`);
}

export function stripSqlComments(sql) {
  return sql.replace(/--[^\n]*/g, '');
}

export function grantTables(sql) {
  const tables = new Map();
  for (const match of stripSqlComments(sql).matchAll(/GRANT\s+([\s\S]*?)\s+ON\s+(\w+)\s+TO\s+/gi)) {
    const privileges = match[1];
    const update = /UPDATE\s*\(([^)]*)\)/i.exec(privileges);
    const bare = /UPDATE\b/i.test(privileges) && !update;
    tables.set(match[2], {
      all: bare,
      columns: new Set(update ? update[1].split(',').map((column) => column.trim()).filter(Boolean) : []),
    });
  }
  return tables;
}

export function createdTables(sql) {
  return [...stripSqlComments(sql).matchAll(/CREATE TABLE\s+(\w+)/gi)].map((match) => match[1]);
}

export function parseEntity(source) {
  const table = /@Table\(\s*name\s*=\s*"([^"]+)"\s*\)/.exec(source)?.[1];
  if (!table || !/@Entity\b/.test(source)) return null;
  const columns = [];
  let notes = [];
  let depth = 0;
  for (const line of source.split('\n')) {
    const trimmed = line.trim();
    if (trimmed.startsWith('@')) {
      notes.push(trimmed);
      depth += (trimmed.match(/\(/g) ?? []).length - (trimmed.match(/\)/g) ?? []).length;
      continue;
    }
    if (depth > 0) {
      notes.push(trimmed);
      depth += (trimmed.match(/\(/g) ?? []).length - (trimmed.match(/\)/g) ?? []).length;
      continue;
    }
    const field = /^\s*(?:private|protected)\s+(?!static\b)[\w<>, ?]+\s+(\w+)\s*;\s*$/.exec(line);
    if (!field) {
      if (trimmed !== '' && !trimmed.startsWith('//') && !trimmed.startsWith('*')) notes = [];
      continue;
    }
    const ann = notes.join(' ');
    notes = [];
    const named = /@Column\([^)]*name\s*=\s*"([^"]+)"/.exec(ann);
    columns.push({
      name: named ? named[1] : snake(field[1]),
      updatable: !/updatable\s*=\s*false/.test(ann),
      id: /@Id\b/.test(ann),
    });
  }
  return { table, immutable: /@Immutable\b/.test(source), columns };
}

export function columnMismatches(entity, grants) {
  const grant = grants.get(entity.table);
  if (!grant) return [`${entity.table}: 앱 권한 GRANT가 없다`];
  const problems = [];
  for (const column of entity.columns) {
    if (column.id) continue;
    const canUpdate = grant.all || grant.columns.has(column.name);
    if (entity.immutable) {
      if (canUpdate) problems.push(`${entity.table}.${column.name}: @Immutable인데 UPDATE 권한이 있다`);
      continue;
    }
    if (!canUpdate && column.updatable) {
      problems.push(`${entity.table}.${column.name}: 앱이 고치지 못하는 열인데 updatable=false가 없다`);
    }
  }
  return problems;
}

function classRequestMapping(source) {
  const head = source.split(/public\s+(?:class|record|interface)\s+/)[0] ?? '';
  const mapping = /@RequestMapping\(\s*"([^"]*)"\s*\)/.exec(head);
  return mapping ? mapping[1] : '';
}

function literals(args) {
  return [...(args ?? '').matchAll(/"([^"]*)"/g)].map((match) => match[1]);
}

export function apiPaths(source) {
  const root = classRequestMapping(source);
  const paths = [];
  for (const match of source.matchAll(VERB)) {
    const parts = literals(match[2]);
    const suffix = parts[0] ?? '';
    paths.push(`${root}${suffix}`);
  }
  return paths;
}

export function needsSeat(source) {
  return apiPaths(source).some((item) => item.startsWith('/api/projects/{key}'));
}

export function missingSignedIn(source) {
  const root = classRequestMapping(source);
  const missing = [];
  const pattern = /@(Get|Post|Put|Delete|Patch)Mapping(?:\s*\(([^)]*)\))?([\s\S]*?)\{/g;
  for (const match of source.matchAll(pattern)) {
    const suffix = literals(match[2])[0] ?? '';
    const full = `${root}${suffix}`;
    if (!full.startsWith('/api')) continue;
    if (!/@RequestAttribute\(\s*(?:name\s*=\s*)?SignedIn\.KEY\s*\)/.test(match[3]) && !/\bSignedIn\b/.test(match[3])) {
      missing.push(full);
    }
  }
  return missing;
}

export function toolParamNames(source) {
  const names = [];
  const pattern = /@McpToolParam\b[^;]*?\s(\w+)\s*[,)]/g;
  for (const match of source.matchAll(pattern)) names.push(match[1]);
  return names;
}

export function bannedToolParams(source) {
  return toolParamNames(source).filter((name) => BANNED_TOOL_PARAMS.has(name));
}

export function constructorTypes(source) {
  const found = /public\s+[A-Z]\w*\s*\(([^)]*)\)/.exec(source);
  if (!found) return [];
  return found[1]
    .split(',')
    .map((param) => param.trim().split(/\s+/).filter((part) => !part.startsWith('@')).at(-2))
    .filter((type) => type && /^[A-Z]/.test(type));
}

export function checksSeat(source) {
  return source.includes('requireSeat') || source.includes('.seat(');
}

export function hashLines(files) {
  return files
    .map((file) => `${createHash('sha256').update(fs.readFileSync(file)).digest('hex')}  ${path.basename(file)}`)
    .join('\n');
}

export function numberedMigrations(dir) {
  return fs
    .readdirSync(dir)
    .filter((name) => /^\d+_.*\.sql$/.test(name))
    .sort();
}

export function migrationHoles(names) {
  const numbers = names.map((name) => Number(/^(\d+)_/.exec(name)[1]));
  const holes = [];
  for (let n = 1; n <= numbers.length; n += 1) {
    if (numbers[n - 1] !== n) holes.push(n);
  }
  return holes;
}

export function javaFeatureProblems(root) {
  const base = path.join(root, 'src/main/java/garlic');
  const problems = [];
  for (const entry of fs.readdirSync(base, { withFileTypes: true })) {
    if (entry.isFile() && entry.name !== 'GarlicApplication.java') problems.push(`src/main/java/garlic/${entry.name}`);
  }
  return problems;
}

export function webFeatureProblems(root) {
  const base = path.join(root, 'web/src');
  const allowed = new Set(['service', 'common', 'test']);
  const problems = [];
  for (const entry of fs.readdirSync(base, { withFileTypes: true })) {
    if (entry.isDirectory() && !allowed.has(entry.name)) problems.push(`web/src/${entry.name}`);
    if (entry.isFile() && entry.name !== 'vite-env.d.ts') problems.push(`web/src/${entry.name}`);
  }
  return problems;
}
