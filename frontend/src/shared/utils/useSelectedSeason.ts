import { useCallback } from "react";
import { useSearchParams } from "react-router";
import { useCompetitionSeasons } from "../api/queries";

export function useSelectedSeason() {
  const seasonsQuery = useCompetitionSeasons();
  const [searchParams, setSearchParams] = useSearchParams();
  const seasons = seasonsQuery.data ?? [];
  const requestedSeasonId = searchParams.get("season");
  const season =
    seasons.find((item) => item.competitionSeasonId === requestedSeasonId) ?? seasons[0];

  const selectSeason = useCallback(
    (seasonId: string) => {
      const next = new URLSearchParams(searchParams);
      next.set("season", seasonId);
      next.delete("schedule");
      setSearchParams(next);
    },
    [searchParams, setSearchParams],
  );

  return { seasonsQuery, seasons, season, selectSeason };
}
