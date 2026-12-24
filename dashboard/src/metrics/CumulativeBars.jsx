export default function CumulativeBars({ allowed, denied, failOpen }) {
  const rows = [
    ["Allowed", allowed, "allowed"],
    ["Denied", denied, "denied"],
    ["Fail-open", failOpen, "fail-open"],
  ];
  const max = Math.max(allowed, denied, failOpen, 1);
  const text = `Cumulative counters. Allowed ${allowed}. Denied ${denied}. Fail-open ${failOpen}. No historical time series is stored.`;

  return (
    <figure className="bars" role="img" aria-label={text}>
      <figcaption>{text}</figcaption>
      {rows.map(([name, value, tone]) => (
        <div className="bar-row" key={name}>
          <span className="bar-name">{name}</span>
          <span className="bar-track" aria-hidden="true">
            <span className={`bar-fill ${tone}`} style={{ width: `${(value / max) * 100}%` }} />
          </span>
          <span className="bar-value">{value}</span>
        </div>
      ))}
    </figure>
  );
}
