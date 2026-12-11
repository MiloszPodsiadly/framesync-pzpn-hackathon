import {
  ArrowRight,
  CalendarDays,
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
} from "../../shared/api/queries";
import { ErrorState, LoadingState, PageHeading, SectionHeading } from "../../shared/ui/primitives";
import { formatDateRange } from "../../shared/utils/format";

function OfficialCompetitionCard({ name, code }: { name: string; code: string }) {
  return (
    <article className="competition-card competition-card--official">
      <div className="competition-card__topline">
        <span className="competition-emblem" aria-hidden="true">{code.slice(0, 2)}</span>
        <span className="competition-badge competition-badge--quiet">KATALOG</span>
      </div>
      <div>
        <p className="eyebrow">ROZGRYWKI OFICJALNE</p>
        <h3>{name}</h3>
      </div>
      <div className="competition-card__availability">
        <CircleHelp size={16} aria-hidden="true" />
        <span>Dane sezonu jeszcze niedostępne</span>
      </div>
    </article>
  );
}

export function CompetitionsPage() {
  const competitionsQuery = useCompetitions();
  const seasonsQuery = useCompetitionSeasons();
  const season = seasonsQuery.data?.[0];
  const planningQuery = usePlanningInput(season?.competitionSeasonId ?? "");

  const retry = () => {
    void competitionsQuery.refetch();
    void seasonsQuery.refetch();
    if (season) void planningQuery.refetch();
  };

  if (competitionsQuery.isLoading || seasonsQuery.isLoading) {
    return <LoadingState label="Wczytywanie katalogu rozgrywek…" />;
  }
  if (competitionsQuery.error || seasonsQuery.error) {
    return <ErrorState error={competitionsQuery.error ?? seasonsQuery.error} onRetry={retry} />;
  }

  const official = competitionsQuery.data?.filter((item) => item.type === "OFFICIAL_LEAGUE") ?? [];
  const demo = competitionsQuery.data?.find((item) => item.type === "DEMONSTRATION");
  const seasonQuery = season?.competitionSeasonId
    ? `?season=${encodeURIComponent(season.competitionSeasonId)}`
    : "";

  return (
    <div className="page-stack">
      <PageHeading
        eyebrow="KATALOG"
        title="Rozgrywki"
        description="Oficjalne ligi są widoczne w katalogu. Planowanie jest dostępne dla osobnego, fikcyjnego sezonu demo."
      />

      <section className="competition-section" aria-labelledby="official-title">
        <SectionHeading
          title="Katalog lig"
          detail="Pozycje odczytane z bazy danych; brak danych sezonowych jest pokazany wprost."
        />
        <div className="official-grid" id="official-title">
          {official.map((competition) => (
            <OfficialCompetitionCard
              code={competition.code}
              key={competition.competitionId}
              name={competition.name}
            />
          ))}
        </div>
      </section>

      <section className="competition-section" aria-labelledby="demo-title">
        <SectionHeading
          title="Przestrzeń demonstracyjna"
          detail="Oddzielona od katalogu lig i oznaczona jako dane symulowane."
        />

        {planningQuery.isLoading ? (
          <LoadingState label="Wczytywanie sezonu demonstracyjnego…" />
        ) : planningQuery.error ? (
          <ErrorState error={planningQuery.error} onRetry={() => void planningQuery.refetch()} />
        ) : demo && season && planningQuery.data ? (
          <article className="demo-competition-card">
            <div className="demo-competition-card__header">
              <div className="demo-competition-card__identity">
                <div className="demo-competition-card__mark" aria-hidden="true">FS</div>
                <div>
                  <p className="eyebrow">DEMO · DANE SYMULOWANE</p>
                  <h3 id="demo-title">{demo.name}</h3>
                  <p>{season.seasonName} · {formatDateRange(season.startsOn, season.endsOn)}</p>
                </div>
              </div>
              <Link className="button button--secondary" to={`/planning${seasonQuery}`}>
                <CalendarDays size={16} aria-hidden="true" />
                <span>Przejdź do planowania</span>
                <ArrowRight size={15} aria-hidden="true" />
              </Link>
            </div>
            <div className="demo-competition-card__meta">
              <span><ShieldCheck size={15} aria-hidden="true" /> Sezon aktywny w lokalnym API</span>
              <span>{planningQuery.data.roundCount} kolejek · {planningQuery.data.fixtureCount} spotkań</span>
              <span>Strefa czasu: {planningQuery.data.businessZone}</span>
            </div>
            <div className="demo-roster-grid">
              <div>
                <div className="roster-heading">
                  <UsersRound size={16} aria-hidden="true" />
                  <h4>Drużyny i kluby</h4>
                  <span>{planningQuery.data.teams.length}</span>
                </div>
                <ul className="roster-list">
                  {planningQuery.data.teams.map((team) => (
                    <li key={team.teamId}>
                      <span className="roster-list__mark" aria-hidden="true">{team.teamName.slice(0, 1)}</span>
                      <span><strong>{team.teamName}</strong><small>{team.clubName}</small></span>
                      <span className="roster-list__category">{team.category === "FIRST_TEAM" ? "I zespół" : team.category}</span>
                    </li>
                  ))}
                </ul>
              </div>
              <div>
                <div className="roster-heading">
                  <MapPin size={16} aria-hidden="true" />
                  <h4>Stadiony</h4>
                  <span>{planningQuery.data.venues.length}</span>
                </div>
                <ul className="venue-list">
                  {planningQuery.data.venues.map((venue) => (
                    <li key={venue.venueId}>
                      <span className="venue-list__icon"><MapPin size={15} aria-hidden="true" /></span>
                      <span><strong>{venue.venueName}</strong><small>{venue.timeZone}</small></span>
                    </li>
                  ))}
                </ul>
              </div>
            </div>
          </article>
        ) : (
          <div className="empty-state">
            <div className="empty-state__icon"><CircleHelp size={20} aria-hidden="true" /></div>
            <div>
              <strong>Sezon demonstracyjny nie jest dostępny</strong>
              <p>API nie zwróciło aktywnej przestrzeni do planowania.</p>
            </div>
          </div>
        )}
      </section>
    </div>
  );
}
