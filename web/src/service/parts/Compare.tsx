interface Side {
  label: string;
  title: string;
  text?: string;
}

/** 지금 따르는 것과 승인하면 바뀌는 것을 나란히 둔다. 오른쪽(승인하면)은 연두색이다. 좁으면 위아래로 쌓인다. */
export function Compare({ before, after }: { before: Side; after: Side }) {
  return (
    <div className="compare">
      {[before, after].map((side, index) => (
        <div key={index} className={index === 1 ? 'after' : undefined}>
          <p className="compare-label">{side.label}</p>
          <b>{side.title}</b>
          {side.text !== undefined && <p>{side.text}</p>}
        </div>
      ))}
    </div>
  );
}
