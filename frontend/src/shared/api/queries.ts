import {
  useMutation,
  useQuery,
  useQueryClient,
} from "@tanstack/react-query";
import {
  generateSchedule,
  getCompetitionSeasons,
  getCompetitions,
  getPlanningInput,
  getSchedule,
  getSchedules,
} from "./client";

export const queryKeys = {
  competitions: ["competitions"] as const,
  seasons: ["competition-seasons"] as const,
  planningInput: (seasonId: string) => ["planning-input", seasonId] as const,
  schedules: (seasonId: string) => ["schedules", seasonId] as const,
  schedule: (scheduleId: string) => ["schedule", scheduleId] as const,
};

export function useCompetitions() {
  return useQuery({ queryKey: queryKeys.competitions, queryFn: getCompetitions });
}

export function useCompetitionSeasons() {
  return useQuery({ queryKey: queryKeys.seasons, queryFn: getCompetitionSeasons });
}

export function usePlanningInput(seasonId: string) {
  return useQuery({
    queryKey: queryKeys.planningInput(seasonId),
    queryFn: () => getPlanningInput(seasonId),
    enabled: seasonId.length > 0,
  });
}

export function useSchedules(seasonId: string) {
  return useQuery({
    queryKey: queryKeys.schedules(seasonId),
    queryFn: () => getSchedules(seasonId),
    enabled: seasonId.length > 0,
  });
}

export function useSchedule(scheduleId: string) {
  return useQuery({
    queryKey: queryKeys.schedule(scheduleId),
    queryFn: () => getSchedule(scheduleId),
    enabled: scheduleId.length > 0,
  });
}

export function useGenerateSchedule() {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: generateSchedule,
    retry: false,
    onSuccess: async (_result, request) => {
      await queryClient.invalidateQueries({
        queryKey: queryKeys.schedules(request.competitionSeasonId),
      });
    },
  });
}
