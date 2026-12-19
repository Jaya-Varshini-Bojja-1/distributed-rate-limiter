export default function Problem({ error }) {
  if (!error) {
    return null;
  }
  return (
    <div className="problem" role="alert">
      <p>{error.detail || error.message}</p>
      {error.code ? <p className="code">{error.code}</p> : null}
      {error.status === 403 ? <p>Reload the page and try again.</p> : null}
      {error.errors?.length > 0 ? (
        <ul>
          {error.errors.map((item) => (
            <li key={`${item.field}:${item.message}`}>
              {item.field}: {item.message}
            </li>
          ))}
        </ul>
      ) : null}
    </div>
  );
}
