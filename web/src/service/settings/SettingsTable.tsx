import { useState } from 'react';
import { LIST_KEY } from '../data/api';
import { Chip } from '../parts/Chips';
import { ErrorText } from '../parts/Feedback';
import { Switch } from '../parts/Switch';

interface EditRow {
  key: string;
  label: string;
}

/** 켜고 끄는 칸 하나. field는 줄의 boolean 값 이름이다. */
interface Flag<T> {
  field: keyof T & string;
  head: string;
}

interface SettingsTableProps<T extends EditRow> {
  /** "파트"나 "분류". 라벨과 문장에 들어간다. */
  what: string;
  /** id의 앞머리. roles나 kinds. */
  idPrefix: string;
  owner: boolean;
  rows: T[];
  /** 서버에 이미 있는 줄의 키. 없는 줄은 저장하지 않은 새 줄이라 뺄 수 있다. */
  saved: Set<string>;
  flags: Flag<T>[];
  /** 지금 저장하는 스위치. "키/칸" 모양이다. 그동안 다른 스위치는 누를 수 없다. */
  savingFlag: string | null;
  onLabel: (key: string, label: string) => void;
  onFlag: (key: string, field: keyof T & string, value: boolean) => void;
  onRemove: (key: string) => void;
  onAdd: (key: string, label: string) => void;
}

/** 줄의 키를 모은다. 새로 더한 줄인지, 키가 겹치는지 볼 때 쓴다. */
export function keysOf(rows: { key: string }[]) {
  return new Set(rows.map((row) => row.key));
}

/**
 * 서버에서 새로 받은 줄(next) 위에 여기서 고친 이름과 저장하지 않은 새 줄만 얹는다. before는 고치기 시작할 때의 서버 값이다.
 * 켜고 끈 값은 서버 것을 쓴다. 그래야 다시 저장해도 그 사이 다른 사람이 바꾼 스위치를 되돌리지 않는다.
 */
export function rebaseRows<T extends EditRow>(draft: T[], before: T[], next: T[]): T[] {
  const old = new Map(before.map((row) => [row.key, row.label]));
  const mine = new Map(draft.map((row) => [row.key, row.label]));
  const known = keysOf([...before, ...next]);
  return [
    ...next.map((row) => {
      const label = mine.get(row.key);
      return old.has(row.key) && label !== undefined && label !== old.get(row.key) ? { ...row, label } : row;
    }),
    ...draft.filter((row) => !known.has(row.key)),
  ];
}

/**
 * 파트와 분류가 같이 쓰는 표. 이름은 고칠 수 있고 키는 읽기만 한다.
 * 켜고 끄는 칸은 스위치다. 저장한 줄의 스위치는 누르면 바로 저장되고(onFlag), 이름은 상자의 저장 단추로 저장한다.
 */
export function SettingsTable<T extends EditRow>(props: SettingsTableProps<T>) {
  const { what, idPrefix, owner, rows, saved, flags, savingFlag } = props;
  const captionId = `${idPrefix}-caption`;
  return (
    <>
      <table className="data-table settings-table">
        <caption className="sr-only" id={captionId}>
          {what}
        </caption>
        <thead>
          <tr>
            <th scope="col">이름</th>
            <th scope="col">키</th>
            {flags.map((flag) => (
              <th scope="col" key={flag.field} id={`${idPrefix}-head-${flag.field}`}>
                {flag.head}
              </th>
            ))}
            {owner && (
              <th scope="col">
                <span className="sr-only">줄 빼기</span>
              </th>
            )}
          </tr>
        </thead>
        <tbody>
          {rows.map((row) => {
            const fresh = !saved.has(row.key);
            const keyId = `${idPrefix}-key-${row.key}`;
            return (
              <tr key={row.key}>
                <td data-label="이름">
                  <input
                    type="text"
                    aria-label={`${what} ${row.key}의 이름`}
                    value={row.label}
                    maxLength={200}
                    readOnly={!owner}
                    onChange={(event) => props.onLabel(row.key, event.target.value)}
                  />
                </td>
                <td data-label="키">
                  <code id={keyId}>{row.key}</code>
                  {fresh && <Chip className="settings-new">새 줄</Chip>}
                </td>
                {flags.map((flag) => (
                  <td data-label={flag.head} key={flag.field}>
                    <Switch
                      checked={Boolean(row[flag.field])}
                      labelledBy={`${captionId} ${keyId} ${idPrefix}-head-${flag.field}`}
                      disabled={!owner || (savingFlag !== null && savingFlag !== `${row.key}/${flag.field}`)}
                      busy={savingFlag === `${row.key}/${flag.field}`}
                      onChange={(value) => props.onFlag(row.key, flag.field, value)}
                    />
                  </td>
                ))}
                {owner && (
                  <td data-label="">
                    {fresh && (
                      <button type="button" className="ghost-button" aria-label={`${what} ${row.key} 빼기`} onClick={() => props.onRemove(row.key)}>
                        빼기
                      </button>
                    )}
                  </td>
                )}
              </tr>
            );
          })}
        </tbody>
      </table>
      {owner && <AddRow what={what} idPrefix={idPrefix} taken={keysOf(rows)} onAdd={props.onAdd} />}
    </>
  );
}

/** 키와 이름을 적어 줄을 더한다. 키는 LIST_KEY 규칙을 지키고 겹치지 않아야 한다. 저장은 상자의 저장 단추로 한다. */
function AddRow({ what, idPrefix, taken, onAdd }: { what: string; idPrefix: string; taken: Set<string>; onAdd: (key: string, label: string) => void }) {
  const [key, setKey] = useState('');
  const [name, setName] = useState('');
  const [problem, setProblem] = useState('');
  const base = `add-${idPrefix}`;

  function add() {
    const k = key.trim();
    const n = name.trim();
    if (!LIST_KEY.test(k)) {
      setProblem(`${what} 키는 영어 소문자로 시작하고 소문자, 숫자, _만 써요. 40자까지예요. 예: game_design`);
      return;
    }
    if (taken.has(k)) {
      setProblem(`${k}는 이미 있는 ${what} 키예요. 다른 키를 적어 주세요.`);
      return;
    }
    if (n === '' || n.length > 200) {
      setProblem(`${what} 이름이 비었거나 200자를 넘어요. 1~200자로 적어 주세요.`);
      return;
    }
    onAdd(k, n);
    setKey('');
    setName('');
    setProblem('');
  }

  return (
    <div className="settings-add">
      <div className="settings-add-row">
        <div className="settings-field">
          <label htmlFor={`${base}-name`}>{what} 이름</label>
          <input id={`${base}-name`} type="text" value={name} autoComplete="off" onChange={(event) => setName(event.target.value)} />
        </div>
        <div className="settings-field">
          <label htmlFor={`${base}-key`}>{what} 키</label>
          <input id={`${base}-key`} type="text" value={key} autoComplete="off" onChange={(event) => setKey(event.target.value)} />
        </div>
        <button type="button" className="ghost-button" onClick={add}>
          {what} 더하기
        </button>
      </div>
      <ErrorText message={problem} />
    </div>
  );
}
