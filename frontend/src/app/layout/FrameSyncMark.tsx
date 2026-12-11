export function FrameSyncMark({ compact = false }: { compact?: boolean }) {
  return (
    <span className={`brand${compact ? " brand--compact" : ""}`}>
      <svg
        className="brand__symbol"
        viewBox="0 0 42 42"
        fill="none"
        aria-hidden="true"
      >
        <rect x="1" y="1" width="40" height="40" rx="13" fill="currentColor" />
        <path
          d="M12 13.5h17M12 20.5h11M12 27.5h7"
          stroke="white"
          strokeWidth="2.4"
          strokeLinecap="round"
        />
        <path
          d="m25 26 3.2 3.2 6.1-7.4"
          stroke="#b6f1d2"
          strokeWidth="2.7"
          strokeLinecap="round"
          strokeLinejoin="round"
        />
      </svg>
      {!compact && (
        <span className="brand__wordmark">
          Frame<span>Sync</span>
        </span>
      )}
    </span>
  );
}
