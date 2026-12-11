import {
  ArrowRight,
  BadgeCheck,
  CalendarDays,
  CircleHelp,
  Clock3,
  ShieldCheck,
  UsersRound,
} from "lucide-react";
import { Link } from "react-router";
import { useState } from "react";
import { useGenerateSchedule, usePlanningInput, useSchedules } from "../../shared/api/queries";
import type { GenerateScheduleRequest, GenerateScheduleResponse } from "../../shared/api/types";
import { ErrorState, LoadingState, PageHeading, SectionHeading } from "../../shared/ui/primitives";
import { SeasonSelect } from "../../shared/ui/SeasonSelect";
import { formatDateRange } from "../../shared/utils/format";
import { useSelectedSeason } from "../../shared/utils/useSelectedSeason";
import { GenerationOutcome } from "./GenerationOutcome";
import { PlanningForm } from "./PlanningForm";

interface SeasonOutcome {
  seasonId: string;
  result: GenerateScheduleResponse;
}

export function PlanningPage() {
  const { seasonsQuery, seasons, season, selectSeason } = useSelectedSeason();
  const seasonId = season?.competitionSeasonId ?? "";
  const inputQuery = usePlanningInput(seasonId);
  const schedulesQuery = useSchedules(seasonId);
  const generateMutation = useGenerateSchedule();
  const [outcome, setOutcome] = useState<SeasonOutcome | null>(null);
  const [lastRequest, setLastRequest] = useState<GenerateScheduleRequest | null>(null);

  if (seasonsQuery.isLoading) return <LoadingState label="Wczytywanie dostępnych sezonów…" />;
  if (seasonsQuery.error) {
    return <ErrorState error={seasonsQuery.error} onRetry={() => void seasonsQuery.refetch()} />;
  }

  if (!season) {
    return (
      <div className="page-stack">
        <PageHeading eyebrow="PLANOWANIE" title="Nowy terminarz" description="Wybierz aktywny sezon demonstracyjny." />
        <div className="empty-state">
          <div className="empty-state__icon"><CircleHelp size={20} aria-hidden="true" /></div>
          <div><strong>Brak sezonu dostępnego do planowania</strong><p>Sprawdź katalog rozgrywek i dostępność danych.</p></div>
          <Link className="text-link" to="/competitions">Otwórz rozgrywki <ArrowRight size={15} aria-hidden="true" /></Link>
        </div>
      </div>
    );
  }

  const currentOutcome = outcome?.seasonId === seasonId ? outcome.result : null;
  const latestSchedule = schedulesQuery.data?.[0];
  const submitGeneration = (request: GenerateScheduleRequest) => {
    setLastRequest(request);
    generateMutation.mutate(request, {
      onSuccess: (result) => setOutcome({ seasonId, result }),
    });
  };

  return (
    <div className="page-stack">
      <PageHeading
        eyebrow="PLANOWANIE"
        title="Nowy terminarz"
        description="Ustaw dostępność stadionów i przekaż problem do rzeczywistego solvera."
        actions={<SeasonSelect seasons={seasons} value={seasonId} onChange={selectSeason} />}
      />

      <div className="planning-season-strip">
        <span className="planning-season-strip__marker" aria-hidden="true"><CalendarDays size={17} /></span>
        <div><strong>{season.competitionName}</strong><span>{season.seasonName} · {formatDateRange(season.startsOn, season.endsOn)}</span></div>
        <span className="competition-badge competition-badge--demo">DANE SYMULOWANE</span>
      </div>

      <div className="planning-layout">
        <section className="planning-main-column" aria-label="Ustawienia generowania">
          <div className="surface-card planning-card">
            <SectionHeading
              title="Dostępność stadionów"
              detail="Blokady są uwzględniane w obliczeniach i nie zmieniają zapisanych wyników."
            />
            {inputQuery.isLoading ? (
              <LoadingState label="Wczytywanie terminów i stadionów…" />
            ) : inputQuery.error ? (
              <ErrorState error={inputQuery.error} onRetry={() => void inputQuery.refetch()} />
            ) : inputQuery.data ? (
              <PlanningForm
                input={inputQuery.data}
                isGenerating={generateMutation.isPending}
                onGenerate={submitGeneration}
              />
            ) : null}
          </div>

          {generateMutation.error && (
            <div className="generation-error" role="alert">
              <ErrorState
                error={generateMutation.error}
                title="Nie udało się wygenerować terminarza"
                onRetry={() => {
                  if (lastRequest) submitGeneration(lastRequest);
                }}
                compact
              />
            </div>
          )}
          {currentOutcome && <GenerationOutcome result={currentOutcome} seasonId={seasonId} />}
        </section>

        <aside className="planning-side-column" aria-label="Informacje o planowaniu">
          <div className="surface-card rules-card">
            <div className="rules-card__heading">
              <span className="rules-card__icon"><BadgeCheck size={17} aria-hidden="true" /></span>
              <div><p className="eyebrow">ZASADY W TYM MVP</p><h2>Co uwzględnia solver</h2></div>
            </div>
            <ul className="rule-list">
              <li><span><UsersRound size={15} aria-hidden="true" /></span><div><strong>Dwumecz</strong><p>Każda para spotyka się u siebie i na wyjeździe.</p></div></li>
              <li><span><CalendarDays size={15} aria-hidden="true" /></span><div><strong>Jedno spotkanie na kolejkę</strong><p>Drużyna nie rozgrywa dwóch meczów w tej samej kolejce.</p></div></li>
              <li><span><Clock3 size={15} aria-hidden="true" /></span><div><strong>Sloty i blokady</strong><p>Kickoff mieści się w oknie kolejki i dostępności stadionu.</p></div></li>
              <li><span><ShieldCheck size={15} aria-hidden="true" /></span><div><strong>Niezależna walidacja</strong><p>Wynik jest sprawdzany przed zapisem w historii.</p></div></li>
            </ul>
            <div className="rules-card__note">Zakres dotyczy wyłącznie fikcyjnego sezonu. To nie jest pełna implementacja zasad PZPN.</div>
          </div>

          <div className="surface-card last-saved-card">
            <div className="last-saved-card__top">
              <div><p className="eyebrow">HISTORIA</p><h2>Ostatni poprawny wynik</h2></div>
              <CalendarDays size={17} aria-hidden="true" />
            </div>
            {schedulesQuery.isLoading ? (
              <LoadingState label="Odczyt historii…" />
            ) : schedulesQuery.error ? (
              <ErrorState error={schedulesQuery.error} onRetry={() => void schedulesQuery.refetch()} compact />
            ) : latestSchedule ? (
              <>
                <div className="saved-result-count">{latestSchedule.fixtureCount}<span> spotkań</span></div>
                <p className="saved-result-meta">Solver: {latestSchedule.solverStatus} · {latestSchedule.candidateCount.toLocaleString("pl-PL")} kandydatów</p>
                <Link className="text-link" to={`/schedules?season=${encodeURIComponent(seasonId)}&schedule=${encodeURIComponent(latestSchedule.scheduleId)}`}>
                  Otwórz zapisany terminarz <ArrowRight size={15} aria-hidden="true" />
                </Link>
              </>
            ) : (
              <div className="last-saved-empty">
                <CircleHelp size={17} aria-hidden="true" />
                <span>Po pierwszym poprawnym obliczeniu wynik będzie dostępny także po odświeżeniu.</span>
              </div>
            )}
          </div>
        </aside>
      </div>
    </div>
  );
}
