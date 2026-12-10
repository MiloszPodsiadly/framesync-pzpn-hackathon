import { ArrowRight, CircleCheck, CircleHelp, CircleX, ShieldCheck } from "lucide-react";
import { Link } from "react-router";
import type { GenerateScheduleResponse } from "../../shared/api/types";
import { formatDuration } from "../../shared/utils/format";
import { StatusPill } from "../../shared/ui/primitives";

export function GenerationOutcome({
  result,
  seasonId,
}: {
  result: GenerateScheduleResponse;
  seasonId: string;
}) {
  const success = result.scheduleCreated;
  const Icon = success ? CircleCheck : result.status === "UNKNOWN" ? CircleHelp : CircleX;

  return (
    <section
      className={`generation-outcome${success ? " generation-outcome--success" : " generation-outcome--unresolved"}`}
      role="status"
      aria-live="polite"
    >
      <div className="generation-outcome__icon"><Icon size={20} aria-hidden="true" /></div>
      <div className="generation-outcome__body">
        <div className="generation-outcome__heading">
          <h3>{success ? "Terminarz zapisany" : result.status === "UNKNOWN" ? "Solver nie rozstrzygnął problemu" : "Nie znaleziono rozwiązania"}</h3>
          <StatusPill status={result.status} />
        </div>
        <p>
          {success
            ? "Wynik przeszedł niezależną walidację i został zapisany w historii."
            : result.status === "UNKNOWN"
              ? "Brak rozwiązania nie został dowiedziony. Żaden nowy terminarz nie został zapisany."
              : "Dla tych ograniczeń nie ma pełnego terminarza. Ostatni zapisany wynik pozostał bez zmian."}
        </p>
        <div className="generation-outcome__metrics">
          <span>{result.fixtureCount} spotkań</span>
          <span>{result.candidateCount.toLocaleString("pl-PL")} kandydatów</span>
          <span>{formatDuration(result.solverDurationMillis)}</span>
          {result.validationReport && (
            <span><ShieldCheck size={14} aria-hidden="true" /> {result.validationReport.violationCount} naruszeń</span>
          )}
        </div>
        {result.diagnostics.length > 0 && (
          <ul className="diagnostic-list">
            {result.diagnostics.map((diagnostic) => <li key={diagnostic}>{diagnostic}</li>)}
          </ul>
        )}
        {success && result.scheduleId && (
          <Link className="text-link generation-outcome__link" to={`/schedules?season=${encodeURIComponent(seasonId)}&schedule=${encodeURIComponent(result.scheduleId)}`}>
            Otwórz terminarz <ArrowRight size={15} aria-hidden="true" />
          </Link>
        )}
      </div>
    </section>
  );
}
