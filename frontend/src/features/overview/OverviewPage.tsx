import {
  ArrowRight,
  CalendarCheck2,
  CalendarRange,
  CircleHelp,
  MapPin,
  ShieldCheck,
  UsersRound,
} from "lucide-react";
import { Link } from "react-router";
import {
  useCompetitionSeasons,
  useCompetitions,
  usePlanningInput,
  useSchedule,
  useSchedules,
} from "../../shared/api/queries";
import { formatDateRange, formatDuration, formatKickoff } from "../../shared/utils/format";
import { Card, ErrorState, LoadingState, PageHeading, SectionHeading, StatusPill } from "../../shared/ui/primitives";

export function OverviewPage() {
  const competitionsQuery = useCompetitions();
  const seasonsQuery = useCompetitionSeasons();
  const season = seasonsQuery.data?.[0];
  const seasonId = season?.competitionSeasonId ?? "";
  const inputQuery = usePlanningInput(seasonId);
  const schedulesQuery = useSchedules(seasonId);
  const latestSchedule = schedulesQuery.data?.[0];
  const latestDetailsQuery = useSchedule(latestSchedule?.scheduleId ?? "");

  const retryAll = () => {
    void competitionsQuery.refetch();
    void seasonsQuery.refetch();
    if (seasonId) {
      void inputQuery.refetch();
      void schedulesQuery.refetch();
    }
  };

  if (competitionsQuery.isLoading || seasonsQuery.isLoading) {
    return <LoadingState label="Wczytywanie danych workspace…" />;
  }
  if (competitionsQuery.error || seasonsQuery.error) {
    return <ErrorState error={competitionsQuery.error ?? seasonsQuery.error} onRetry={retryAll} />;
  }

  const competitionCount = competitionsQuery.data?.length ?? 0;
  const officialCount = competitionsQuery.data?.filter((item) => item.type === "OFFICIAL_LEAGUE").length ?? 0;
  const localSeasonPath = seasonId ? `?season=${encodeURIComponent(seasonId)}` : "";

  return (
    <div className="page-stack">
      <PageHeading
        eyebrow="OBSZAR ROBOCZY"
        title="Przegląd sezonu"
        description="Jedno miejsce do sprawdzenia danych, zaplanowania i odczytu terminarza demonstracyjnego."
        actions={
          <Link className="button button--primary" to={`/planning${localSeasonPath}`}>
            <CalendarCheck2 size={17} aria-hidden="true" />
            <span>Planuj terminarz</span>
            <ArrowRight size={16} aria-hidden="true" />
          </Link>
        }
      />

      <section className="overview-intro" aria-label="Aktywny sezon demonstracyjny">
        <div className="overview-intro__copy">
          <span className="kicker"><span aria-hidden="true" /> ŚRODOWISKO DEMONSTRACYJNE</span>
          <h2>{season?.seasonName ?? "Dane sezonu niedostępne"}</h2>
          <p>
            {season
              ? `${season.competitionName} · ${formatDateRange(season.startsOn, season.endsOn)}`
              : "W katalogu nie ma obecnie dostępnego sezonu do planowania."}
          </p>
        </div>
        <div className="overview-intro__facts">
          <div>
            <span><UsersRound size={15} aria-hidden="true" /> Drużyny</span>
            {inputQuery.isLoading ? <i className="inline-skeleton" aria-label="Wczytywanie" /> : <strong>{inputQuery.data?.teams.length ?? "—"}</strong>}
          </div>
          <div>
            <span><CalendarRange size={15} aria-hidden="true" /> Kolejki</span>
            {inputQuery.isLoading ? <i className="inline-skeleton" aria-label="Wczytywanie" /> : <strong>{inputQuery.data?.roundCount ?? "—"}</strong>}
          </div>
          <div>
            <span><MapPin size={15} aria-hidden="true" /> Spotkania</span>
            {inputQuery.isLoading ? <i className="inline-skeleton" aria-label="Wczytywanie" /> : <strong>{inputQuery.data?.fixtureCount ?? "—"}</strong>}
          </div>
        </div>
      </section>

      {inputQuery.error && (
        <ErrorState error={inputQuery.error} onRetry={() => void inputQuery.refetch()} compact />
      )}

      <div className="overview-grid">
        <Card className="overview-last">
          <SectionHeading
            title="Ostatni zapisany terminarz"
            detail="Wynik pobrany z API i historii PostgreSQL."
            action={
              <Link className="text-link" to={`/schedules${localSeasonPath}`}>
                Historia <ArrowRight size={15} aria-hidden="true" />
              </Link>
            }
          />
          {schedulesQuery.isLoading ? (
            <LoadingState label="Odczyt historii…" />
          ) : schedulesQuery.error ? (
            <ErrorState error={schedulesQuery.error} onRetry={() => void schedulesQuery.refetch()} compact />
          ) : latestSchedule ? (
            <div className="latest-result">
              <div className="latest-result__top">
                <div className="result-icon"><CalendarCheck2 size={20} aria-hidden="true" /></div>
                <StatusPill status={latestSchedule.solverStatus} />
              </div>
              <div className="latest-result__number">{latestSchedule.fixtureCount}</div>
              <p>spotkań w zapisanym terminarzu</p>
              <div className="latest-result__meta">
                <span>{formatKickoff(latestSchedule.createdAt)} · Europe/Warsaw</span>
                <span>{formatDuration(latestSchedule.solverDurationMillis)} obliczeń</span>
              </div>
              {latestDetailsQuery.error && (
                <ErrorState error={latestDetailsQuery.error} onRetry={() => void latestDetailsQuery.refetch()} compact />
              )}
              {latestDetailsQuery.data && (
                <div className="validation-inline">
                  <ShieldCheck size={16} aria-hidden="true" />
                  {latestDetailsQuery.data.validationReport.valid
                    ? "Niezależna walidacja: poprawny wynik"
                    : `Walidacja wykryła ${latestDetailsQuery.data.validationReport.violationCount} naruszeń`}
                </div>
              )}
            </div>
          ) : (
            <div className="empty-state empty-state--small">
              <div className="empty-state__icon"><CircleHelp size={20} aria-hidden="true" /></div>
              <div>
                <strong>Nie ma jeszcze zapisanego wyniku</strong>
                <p>Po wygenerowaniu poprawny terminarz pojawi się tutaj i w historii.</p>
              </div>
              <Link className="text-link" to={`/planning${localSeasonPath}`}>
                Rozpocznij <ArrowRight size={15} aria-hidden="true" />
              </Link>
            </div>
          )}
        </Card>

        <Card className="overview-catalog">
          <SectionHeading title="Katalog rozgrywek" detail="Dostępność odczytana z lokalnego API." />
          <div className="catalog-summary">
            <div className="catalog-summary__count">{competitionCount}</div>
            <div>
              <strong>pozycji w katalogu</strong>
              <p>{officialCount} ligi bez danych sezonu · osobna rozgrywka demo</p>
            </div>
          </div>
          <Link className="card-link" to="/competitions">
            Zobacz rozgrywki <ArrowRight size={16} aria-hidden="true" />
          </Link>
        </Card>
      </div>

      <div className="overview-footer-note">
        <ShieldCheck size={16} aria-hidden="true" />
        Dane drużyn i terminarz w tym workspace są symulowane. Nie oznaczają integracji ani zgodności z PZPN.
      </div>
    </div>
  );
}
