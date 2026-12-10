import { useState } from "react";
import {
  ArrowRight,
  CalendarDays,
  CircleCheck,
  CircleHelp,
  CircleX,
  Clock3,
  MapPin,
  RefreshCw,
  SlidersHorizontal,
  UsersRound,
} from "lucide-react";
import { Link, useSearchParams } from "react-router";
import { useSchedule, useSchedules } from "../../shared/api/queries";
import type { Assignment } from "../../shared/api/types";
import { SeasonSelect } from "../../shared/ui/SeasonSelect";
import { Button, Card, ErrorState, LoadingState, PageHeading, SectionHeading, StatusPill } from "../../shared/ui/primitives";
import { formatDateRange, formatDuration, formatKickoff } from "../../shared/utils/format";
import { useSelectedSeason } from "../../shared/utils/useSelectedSeason";

export function SchedulePage() {
  const { seasonsQuery, seasons, season, selectSeason } = useSelectedSeason();
  const seasonId = season?.competitionSeasonId ?? "";
  const schedulesQuery = useSchedules(seasonId);
  const [searchParams, setSearchParams] = useSearchParams();
  const requestedScheduleId = searchParams.get("schedule");
  const summaries = schedulesQuery.data ?? [];
  const activeSummary =
    summaries.find((summary) => summary.scheduleId === requestedScheduleId) ?? summaries[0];
  const scheduleQuery = useSchedule(activeSummary?.scheduleId ?? "");
  const [teamFilter, setTeamFilter] = useState("");
  const [venueFilter, setVenueFilter] = useState("");
  const [roundFilter, setRoundFilter] = useState("");
  const [timeFilter, setTimeFilter] = useState("");

  const chooseSchedule = (scheduleId: string) => {
    const next = new URLSearchParams(searchParams);
    next.set("schedule", scheduleId);
    setSearchParams(next);
    setTeamFilter("");
    setVenueFilter("");
    setRoundFilter("");
    setTimeFilter("");
  };

  if (seasonsQuery.isLoading) return <LoadingState label="Wczytywanie sezonów…" />;
  if (seasonsQuery.error) {
    return <ErrorState error={seasonsQuery.error} onRetry={() => void seasonsQuery.refetch()} />;
  }

  if (!season) {
    return (
      <div className="page-stack">
        <PageHeading eyebrow="HISTORIA" title="Terminarz" description="Zapisane wyniki są odczytywane z API." />
        <div className="empty-state">
          <div className="empty-state__icon"><CircleHelp size={20} aria-hidden="true" /></div>
          <div><strong>Brak sezonu do wyświetlenia</strong><p>W katalogu nie ma sezonu dostępnego w tym workspace.</p></div>
          <Link className="text-link" to="/competitions">Zobacz rozgrywki <ArrowRight size={15} aria-hidden="true" /></Link>
        </div>
      </div>
    );
  }

  const schedule = scheduleQuery.data;
  const assignments = schedule?.assignments ?? [];
  const teams = [...new Set(assignments.flatMap((item) => [item.homeTeamName, item.awayTeamName]))]
    .sort((a, b) => a.localeCompare(b, "pl"));
  const venues = [...new Map(assignments.map((item) => [item.venueId, item.venueName])).entries()];
  const rounds = [...new Set(assignments.map((item) => item.roundNumber))].sort((a, b) => a - b);
  const filteredAssignments = assignments.filter(
    (assignment) =>
      (!teamFilter || assignment.homeTeamName === teamFilter || assignment.awayTeamName === teamFilter) &&
      (!venueFilter || assignment.venueId === venueFilter) &&
      (!roundFilter || assignment.roundNumber === Number(roundFilter)) &&
      (!timeFilter || formatKickoff(assignment.kickoffAt).includes(timeFilter)),
  );

  const resetFilters = () => {
    setTeamFilter("");
    setVenueFilter("");
    setRoundFilter("");
    setTimeFilter("");
  };

  return (
    <div className="page-stack">
      <PageHeading
        eyebrow="HISTORIA ZAPISÓW"
        title="Terminarz"
        description="Wyniki są ponownie pobierane z API po odświeżeniu strony."
        actions={<SeasonSelect seasons={seasons} value={seasonId} onChange={selectSeason} />}
      />

      <div className="schedule-workspace">
        <aside className="schedule-history surface-card" aria-label="Lista zapisanych terminarzy">
          <div className="schedule-history__header">
            <div><p className="eyebrow">{season.competitionName}</p><h2>Zapisane wyniki</h2></div>
            <span className="history-count">{summaries.length}</span>
          </div>

          {schedulesQuery.isLoading ? (
            <LoadingState label="Odczyt historii…" />
          ) : schedulesQuery.error ? (
            <ErrorState error={schedulesQuery.error} onRetry={() => void schedulesQuery.refetch()} compact />
          ) : summaries.length === 0 ? (
            <div className="history-empty">
              <CalendarDays size={20} aria-hidden="true" />
              <strong>Brak zapisanych wyników</strong>
              <p>Wygeneruj terminarz, aby dodać pierwszy poprawny wynik.</p>
              <Link className="text-link" to={`/planning?season=${encodeURIComponent(seasonId)}`}>
                Przejdź do planowania <ArrowRight size={15} aria-hidden="true" />
              </Link>
            </div>
          ) : (
            <div className="history-list">
              {summaries.map((summary, index) => {
                const active = summary.scheduleId === activeSummary?.scheduleId;
                return (
                  <button
                    aria-current={active ? "true" : undefined}
                    className={`history-item${active ? " history-item--active" : ""}`}
                    key={summary.scheduleId}
                    onClick={() => chooseSchedule(summary.scheduleId)}
                    type="button"
                  >
                    <span className="history-item__index">{String(summaries.length - index).padStart(2, "0")}</span>
                    <span className="history-item__copy">
                      <strong>{summary.fixtureCount} spotkań</strong>
                      <span>{formatKickoff(summary.createdAt)}</span>
                      <small>{summary.candidateCount.toLocaleString("pl-PL")} kandydatów · {formatDuration(summary.solverDurationMillis)}</small>
                    </span>
                    <StatusPill status={summary.solverStatus} />
                  </button>
                );
              })}
            </div>
          )}
          <div className="history-footer">
            <Button
              variant="quiet"
              onClick={() => void schedulesQuery.refetch()}
              disabled={schedulesQuery.isFetching}
              leadingIcon={<RefreshCw size={15} aria-hidden="true" />}
            >
              Odśwież historię
            </Button>
          </div>
        </aside>

        <section className="schedule-detail-column" aria-label="Szczegóły terminarza">
          {schedulesQuery.isLoading ? (
            <LoadingState label="Wczytywanie historii terminarzy…" />
          ) : schedulesQuery.error ? (
            <ErrorState error={schedulesQuery.error} onRetry={() => void schedulesQuery.refetch()} />
          ) : summaries.length === 0 ? null : scheduleQuery.isLoading ? (
            <LoadingState label="Wczytywanie zapisanych spotkań…" />
          ) : scheduleQuery.error ? (
            <ErrorState error={scheduleQuery.error} onRetry={() => void scheduleQuery.refetch()} />
          ) : schedule ? (
            <>
              <Card className="schedule-summary-card">
                <div className="schedule-summary-card__title">
                  <div>
                    <p className="eyebrow">{season.seasonName} · {formatDateRange(season.startsOn, season.endsOn)}</p>
                    <h2>Terminarz rozgrywek</h2>
                    <p className="schedule-created">Zapisano {formatKickoff(schedule.createdAt)} · Europe/Warsaw</p>
                  </div>
                  <StatusPill status={schedule.solverStatus} />
                </div>
                <div className="schedule-metric-row">
                  <div><span>Spotkania</span><strong>{schedule.fixtureCount}</strong></div>
                  <div><span>Wygenerowane kandydatury</span><strong>{schedule.candidateCount.toLocaleString("pl-PL")}</strong></div>
                  <div><span>Czas solvera</span><strong>{formatDuration(schedule.solverDurationMillis)}</strong></div>
                </div>
              </Card>

              <Card className="validation-card">
                <div className="validation-card__header">
                  <span className={`validation-card__icon${schedule.validationReport.valid ? " validation-card__icon--valid" : " validation-card__icon--invalid"}`}>
                    {schedule.validationReport.valid ? <CircleCheck size={18} aria-hidden="true" /> : <CircleX size={18} aria-hidden="true" />}
                  </span>
                  <div>
                    <p className="eyebrow">NIEZALEŻNA WALIDACJA</p>
                    <h3>{schedule.validationReport.valid ? "Wynik poprawny" : "Wykryto naruszenia"}</h3>
                  </div>
                  <span className="validation-count">{schedule.validationReport.violationCount} naruszeń</span>
                </div>
                {schedule.validationReport.violations.length > 0 && (
                  <ul className="validation-violations">
                    {schedule.validationReport.violations.map((violation, index) => (
                      <li key={`${violation.ruleCode}-${violation.fixtureId ?? index}`}>
                        <strong>{violation.ruleCode}</strong><span>{violation.message}</span>
                      </li>
                    ))}
                  </ul>
                )}
                <div className="team-metrics">
                  <div className="team-metrics__heading"><UsersRound size={15} aria-hidden="true" /> Bilans spotkań drużyn</div>
                  <div className="team-metrics__grid">
                    {schedule.validationReport.teamMetrics.map((metric) => (
                      <div className="team-metric" key={metric.teamId}>
                        <strong>{metric.teamName}</strong>
                        <span><b>{metric.homeMatches}</b> dom · <b>{metric.awayMatches}</b> wyjazd</span>
                      </div>
                    ))}
                  </div>
                </div>
              </Card>

              <Card className="matches-card">
                <SectionHeading
                  title="Spotkania"
                  detail={`${filteredAssignments.length} z ${schedule.assignments.length} spotkań`}
                  action={<span className="match-zone-badge"><Clock3 size={14} aria-hidden="true" /> Europe/Warsaw</span>}
                />
                <div className="match-filters" aria-label="Filtry terminarza">
                  <div className="match-filters__title"><SlidersHorizontal size={15} aria-hidden="true" /><span>Filtruj</span></div>
                  <label className="field field--filter">
                    <span className="sr-only">Drużyna</span>
                    <select aria-label="Filtruj według drużyny" value={teamFilter} onChange={(event) => setTeamFilter(event.target.value)}>
                      <option value="">Wszystkie drużyny</option>
                      {teams.map((team) => <option key={team} value={team}>{team}</option>)}
                    </select>
                  </label>
                  <label className="field field--filter">
                    <span className="sr-only">Stadion</span>
                    <select aria-label="Filtruj według stadionu" value={venueFilter} onChange={(event) => setVenueFilter(event.target.value)}>
                      <option value="">Wszystkie stadiony</option>
                      {venues.map(([id, name]) => <option key={id} value={id}>{name}</option>)}
                    </select>
                  </label>
                  <label className="field field--filter">
                    <span className="sr-only">Kolejka</span>
                    <select aria-label="Filtruj według kolejki" value={roundFilter} onChange={(event) => setRoundFilter(event.target.value)}>
                      <option value="">Wszystkie kolejki</option>
                      {rounds.map((round) => <option key={round} value={round}>Kolejka {round}</option>)}
                    </select>
                  </label>
                  <label className="field field--filter field--time">
                    <span className="sr-only">Godzina kickoffu</span>
                    <input
                      aria-label="Filtruj według godziny"
                      type="time"
                      value={timeFilter}
                      onChange={(event) => setTimeFilter(event.target.value)}
                    />
                  </label>
                  {(teamFilter || venueFilter || roundFilter || timeFilter) && (
                    <button className="filter-reset" onClick={resetFilters} type="button">Wyczyść</button>
                  )}
                </div>

                {filteredAssignments.length === 0 ? (
                  <div className="filtered-empty">
                    <CircleHelp size={18} aria-hidden="true" />
                    <span>Brak spotkań spełniających wybrane filtry.</span>
                    <button className="text-link" onClick={resetFilters} type="button">Wyczyść filtry</button>
                  </div>
                ) : (
                  <MatchList assignments={filteredAssignments} />
                )}
              </Card>
            </>
          ) : null}
        </section>
      </div>
    </div>
  );
}

function MatchList({ assignments }: { assignments: Assignment[] }) {
  const ordered = [...assignments].sort(
    (first, second) => first.roundNumber - second.roundNumber || first.kickoffAt.localeCompare(second.kickoffAt),
  );

  return (
    <>
      <div className="match-table-wrap">
        <table className="match-table">
          <thead>
            <tr><th scope="col">Kolejka</th><th scope="col">Kickoff · Europe/Warsaw</th><th scope="col">Spotkanie</th><th scope="col">Stadion</th></tr>
          </thead>
          <tbody>
            {ordered.map((assignment) => (
              <tr key={assignment.fixtureId}>
                <td><span className="round-number">{String(assignment.roundNumber).padStart(2, "0")}</span></td>
                <td><time dateTime={assignment.kickoffAt}>{formatKickoff(assignment.kickoffAt)}</time></td>
                <td>
                  <div className="matchup-cell">
                    <span><strong>{assignment.homeTeamName}</strong><small>{assignment.homeClubName}</small></span>
                    <b aria-label="przeciwko">—</b>
                    <span><strong>{assignment.awayTeamName}</strong><small>{assignment.awayClubName}</small></span>
                  </div>
                </td>
                <td><span className="venue-cell"><MapPin size={14} aria-hidden="true" />{assignment.venueName}</span></td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
      <div className="match-mobile-list">
        {ordered.map((assignment) => <MobileMatchCard assignment={assignment} key={assignment.fixtureId} />)}
      </div>
    </>
  );
}

function MobileMatchCard({ assignment }: { assignment: Assignment }) {
  return (
    <article className="mobile-match-card">
      <div className="mobile-match-card__meta"><span>Kolejka {assignment.roundNumber}</span><time dateTime={assignment.kickoffAt}>{formatKickoff(assignment.kickoffAt)}</time></div>
      <div className="mobile-match-card__teams">
        <span><strong>{assignment.homeTeamName}</strong><small>{assignment.homeClubName}</small></span>
        <b aria-label="przeciwko">—</b>
        <span><strong>{assignment.awayTeamName}</strong><small>{assignment.awayClubName}</small></span>
      </div>
      <div className="mobile-match-card__venue"><MapPin size={14} aria-hidden="true" />{assignment.venueName}</div>
    </article>
  );
}
