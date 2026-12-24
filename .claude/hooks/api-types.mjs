// 서버가 주고받는 record와 화면의 타입(web/src/service/data/api.ts)이 같은 필드 이름을 쓰는지 대 본다.
// 두 파일을 글로 읽는다. 타입은 글자, 숫자, 참거짓, 목록, 객체까지만 견주고 null인지는 보지 않는다.

const SCALAR = {
  string: 'string',
  number: 'number',
  boolean: 'boolean',
  true: 'boolean',
  false: 'boolean',
  String: 'string',
  int: 'number',
  long: 'number',
  double: 'number',
  Integer: 'number',
  Long: 'number',
  Double: 'number',
  Boolean: 'boolean',
};

/** 괄호 안에 든 구분자는 건너뛰고 나눈다. */
function split(text, separators) {
  const parts = [''];
  let depth = 0;
  for (const letter of text) {
    if ('<({['.includes(letter)) depth += 1;
    if ('>)}]'.includes(letter)) depth -= 1;
    if (depth === 0 && separators.includes(letter)) parts.push('');
    else parts[parts.length - 1] += letter;
  }
  return parts.map((part) => part.trim()).filter(Boolean);
}

/** open 자리의 괄호부터 짝이 맞는 괄호까지의 안쪽 글. */
function inside(source, open) {
  let depth = 0;
  for (let i = open; i < source.length; i += 1) {
    if ('({'.includes(source[i])) depth += 1;
    if (')}'.includes(source[i])) depth -= 1;
    if (depth === 0) return source.slice(open + 1, i);
  }
  throw new Error('괄호가 닫히지 않았다');
}

function withoutComments(source) {
  return source.replace(/\/\*[\s\S]*?\*\//g, '').replace(/^\s*\/\/.*$/gm, '');
}

function members(body) {
  const fields = new Map();
  for (const line of split(body, ';')) {
    const found = /^(?:readonly\s+)?(\w+)\??\s*:\s*([\s\S]+)$/.exec(line);
    if (found) fields.set(found[1], found[2]);
  }
  return fields;
}

/** api.ts에서 interface, 타입 별칭, ServiceApi 메서드의 답 타입을 읽는다. */
export function webTypes(source) {
  const text = withoutComments(source);
  const interfaces = new Map();
  for (const found of text.matchAll(/interface (\w+)(?:<(\w+)>)?(?: extends ([^{]+))?\s*\{/g)) {
    const body = inside(text, found.index + found[0].length - 1);
    interfaces.set(found[1], { param: found[2], parents: split(found[3] ?? '', ','), fields: members(body), body });
  }
  const aliases = new Map(
    [...text.matchAll(/type (\w+)\s*=/g)].map((found) => [found[1], split(text.slice(found.index + found[0].length), ';')[0]]),
  );
  const answers = new Map();
  for (const line of split(interfaces.get('ServiceApi')?.body ?? '', ';')) {
    const found = /^(\w+)\([\s\S]*\):\s*Promise<([\s\S]+)>$/.exec(line);
    if (found) answers.set(found[1], found[2]);
  }
  return { interfaces, aliases, answers };
}

/** 자바 파일들에서 record 이름마다 구성 요소의 이름과 타입을 읽는다. */
export function serverRecords(sources) {
  const records = new Map();
  for (const source of sources) {
    const text = withoutComments(source);
    for (const found of text.matchAll(/\brecord (\w+)(?:<[^(]*>)?\s*\(/g)) {
      const fields = new Map();
      for (const component of split(inside(text, found.index + found[0].length - 1), ',')) {
        const [, type, name] = /^([\s\S]+?)\s+(\w+)$/.exec(component.replace(/@\w+(?:\([^)]*\))?\s*/g, ''));
        fields.set(name, type);
      }
      // 이름이 같은 record가 둘이면 어느 것인지 알 수 없어 비워 둔다. 견줄 때 드러난다.
      records.set(found[1], records.has(found[1]) ? null : fields);
    }
  }
  return records;
}

/** 컨트롤러 메서드가 답하는 타입. ResponseEntity는 벗긴다. 메서드가 없으면 undefined. */
export function answerType(source, method) {
  const type = new RegExp(`public (\\S.*?) ${method}\\(`).exec(withoutComments(source))?.[1];
  return type && (/^ResponseEntity<(.+)>$/.exec(type)?.[1] ?? type);
}

/** 화면 타입의 모양. { list }, { fields, name }, { scalar } 가운데 하나다. */
function webShape(type, web, bound = {}) {
  const parts = split(type, '|').filter((part) => part !== 'null' && part !== 'undefined');
  if (parts.length > 1) {
    const shapes = parts.map((part) => webShape(part, web, bound));
    if (shapes.every((shape) => shape.fields)) return { fields: new Map(shapes.flatMap((shape) => [...shape.fields])), bound };
    return shapes[0];
  }
  const [one] = parts;
  if (one.endsWith('[]')) return { list: one.slice(0, -2), bound };
  if (one.startsWith('{')) return { fields: members(one.slice(1, -1)), bound };
  if (/^['"]/.test(one)) return { scalar: 'string' };
  if (SCALAR[one]) return { scalar: SCALAR[one] };
  if (bound[one]) return webShape(bound[one], web);
  if (web.aliases.has(one)) return webShape(web.aliases.get(one), web);
  const [, name, args] = /^(\w+)(?:<([\s\S]+)>)?$/.exec(one) ?? [];
  if (name === 'Omit') {
    const [from, dropped] = split(args, ',');
    const shape = webShape(from, web, bound);
    const gone = new Set([...dropped.matchAll(/'(\w+)'/g)].map((found) => found[1]));
    return { ...shape, fields: new Map([...shape.fields].filter(([field]) => !gone.has(field))) };
  }
  const found = web.interfaces.get(name);
  if (!found) throw new Error(`화면 타입 ${one} 을 읽지 못했다`);
  const inner = found.param ? { [found.param]: args } : {};
  const inherited = found.parents.flatMap((parent) => [...webShape(parent, web).fields]);
  return { name, fields: new Map([...inherited, ...found.fields]), bound: inner };
}

/**
 * 화면 타입 하나와 서버 타입 하나를 안쪽까지 대 본다. 어긋난 곳의 문장을 돌려준다.
 * webOnly는 서버에 없다고 이미 아는 화면 필드("타입.필드")다.
 */
export function typeProblems(webType, serverType, web, records, webOnly = [], bound = {}, at = '') {
  const shape = webShape(webType, web, bound);
  const here = shape.name ?? at;
  const list = /^List<(.+)>$/.exec(serverType)?.[1];
  if (shape.list || list) {
    if (!shape.list || !list) return [`${here}: 화면은 ${webType}, 서버는 ${serverType}`];
    return typeProblems(shape.list, list, web, records, webOnly, shape.bound, here);
  }
  if (shape.scalar) {
    return shape.scalar === SCALAR[serverType] ? [] : [`${here}: 화면은 ${webType}, 서버는 ${serverType}`];
  }
  const fields = records.get(serverType);
  if (!fields) return [`${here}: 서버의 record ${serverType} 를 하나로 찾지 못했다`];
  const problems = [];
  for (const [name, type] of shape.fields) {
    if (webOnly.includes(`${here}.${name}`)) continue;
    if (fields.has(name)) problems.push(...typeProblems(type, fields.get(name), web, records, webOnly, shape.bound, `${here}.${name}`));
    else problems.push(`${here}.${name}: 서버의 ${serverType} 에 없다`);
  }
  for (const name of fields.keys()) {
    if (!shape.fields.has(name)) problems.push(`${serverType}.${name}: 화면의 ${here} 에 없다`);
  }
  return problems;
}
