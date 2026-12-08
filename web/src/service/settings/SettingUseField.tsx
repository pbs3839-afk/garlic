import { useId, useState } from 'react';
import type { GroupPick, SettingGroup, SettingUse } from '../data/api';
import { Switch } from '../parts/Switch';

export const PICK_LABEL: Record<GroupPick, string> = { one: '하나만 골라요', many: '여러 개 골라요' };

interface SettingUseFieldProps {
  groups: SettingGroup[];
  value: SettingUse;
  onChange: (use: SettingUse) => void;
  /** 있으면 새 묶음을 만드는 칸을 같이 보여요. 만든 묶음의 번호를 돌려줘요. */
  onCreateGroup?: (label: string, pick: GroupPick) => Promise<number | null>;
  busy?: boolean;
}

/** 세팅을 필수로 둘지 선택으로 둘지, 선택이면 어느 묶음에 넣을지 정해요. 승인 화면과 세팅·스킬 화면이 같이 써요. */
export function SettingUseField({ groups, value, onChange, onCreateGroup, busy }: SettingUseFieldProps) {
  const id = useId();
  const optional = value.mode === 'optional';
  return (
    <div className="setting-use">
      <Switch
        label="선택 세팅으로 두기"
        checked={optional}
        busy={busy}
        describedBy={`${id}-help`}
        onChange={(on) => onChange({ mode: on ? 'optional' : 'required', groupId: on ? value.groupId : null })}
      />
      <p className="help" id={`${id}-help`}>
        {optional ? '팀원이 각자 골라 써요. 고른 사람의 에이전트만 받아요.' : '필수예요. 받는 파트의 에이전트가 모두 받아요.'}
      </p>
      {optional && (
        <div className="setting-use-group">
          <label htmlFor={`${id}-group`}>묶음</label>
          <select
            id={`${id}-group`}
            value={value.groupId ?? ''}
            disabled={busy}
            onChange={(e) => onChange({ mode: 'optional', groupId: e.target.value === '' ? null : Number(e.target.value) })}
          >
            <option value="">묶음 없음</option>
            {groups.map((g) => (
              <option key={g.id} value={g.id}>
                {g.label} · {PICK_LABEL[g.pick]}
              </option>
            ))}
          </select>
          {onCreateGroup && (
            <NewGroup
              busy={busy}
              onCreate={async (label, pick) => {
                const made = await onCreateGroup(label, pick);
                if (made !== null) onChange({ mode: 'optional', groupId: made });
                return made !== null;
              }}
            />
          )}
        </div>
      )}
    </div>
  );
}

/** 새 묶음 만들기. 이름과 고르는 규칙만 받아요. */
export function NewGroup({ onCreate, busy }: { onCreate: (label: string, pick: GroupPick) => Promise<boolean>; busy?: boolean }) {
  const id = useId();
  const [label, setLabel] = useState('');
  const [one, setOne] = useState(true);
  return (
    <details className="new-group">
      <summary>새 묶음 만들기</summary>
      <label htmlFor={`${id}-label`}>묶음 이름</label>
      <input
        id={`${id}-label`}
        type="text"
        value={label}
        maxLength={60}
        placeholder="예: 화면 다듬기"
        onChange={(e) => setLabel(e.target.value)}
      />
      <Switch label="하나만 고르게 하기" checked={one} onChange={setOne} />
      <button
        type="button"
        className="ghost-button"
        disabled={busy || label.trim() === ''}
        onClick={async () => {
          if (await onCreate(label.trim(), one ? 'one' : 'many')) setLabel('');
        }}
      >
        묶음 만들기
      </button>
    </details>
  );
}
