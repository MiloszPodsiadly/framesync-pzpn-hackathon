import { ChevronDown } from "lucide-react";
import type { CompetitionSeason } from "../api/types";
import { formatDateRange } from "../utils/format";

export function SeasonSelect({
  seasons,
  value,
  onChange,
  id = "season-select",
}: {
  seasons: CompetitionSeason[];
  value: string;
  onChange: (value: string) => void;
  id?: string;
}) {
  return (
    <div className="field season-select">
      <label className="field__label" htmlFor={id}>Sezon</label>
      <span className="select-wrap">
        <select
          id={id}
          value={value}
          onChange={(event) => onChange(event.target.value)}
          disabled={seasons.length === 0}
        >
          {seasons.length === 0 && <option value="">Brak dostępnych sezonów</option>}
          {seasons.map((season) => (
            <option key={season.competitionSeasonId} value={season.competitionSeasonId}>
              {season.competitionName} · {season.seasonName} · {formatDateRange(season.startsOn, season.endsOn)}
            </option>
          ))}
        </select>
        <ChevronDown size={16} aria-hidden="true" />
      </span>
    </div>
  );
}
