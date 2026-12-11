import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { describe, expect, it, vi } from "vitest";
import type { PlanningInput } from "../../shared/api/types";
import { PlanningForm } from "./PlanningForm";

const testPlanningInput: PlanningInput = {
  competitionSeasonId: "edition:test-season",
  competitionCode: "TEST_DEMO",
  competitionName: "Testowe demo",
  seasonName: "Sezon testowy",
  provenance: "DEMO_SIMULATED",
  demo: true,
  businessZone: "Europe/Warsaw",
  roundCount: 1,
  fixtureCount: 2,
  matchDurationSeconds: 5_400,
  teams: [],
  venues: [{ venueId: "venue:test", venueName: "Stadion testowy", timeZone: "Europe/Warsaw" }],
  rounds: [
    {
      roundId: "round:test-1",
      number: 1,
      startsAt: "2027-01-09T00:00:00Z",
      endsAt: "2027-01-10T00:00:00Z",
      kickoffSlots: [
        {
          localDateTime: "2027-01-09T14:30:00",
          zoneId: "Europe/Warsaw",
          offset: "+01:00",
          kickoffAt: "2027-01-09T14:30:00+01:00",
        },
      ],
    },
  ],
};

describe("PlanningForm", () => {
  it("keeps adding a block disabled until a venue and kickoff are selected", () => {
    render(<PlanningForm input={testPlanningInput} isGenerating={false} onGenerate={vi.fn()} />);

    expect(screen.getByRole("button", { name: "Dodaj blokadę" })).toBeDisabled();
    expect(screen.getByRole("button", { name: "Generuj terminarz" })).toBeEnabled();
  });

  it("submits selected venue blocks with the correct offset and duration", async () => {
    const user = userEvent.setup();
    const onGenerate = vi.fn();
    render(<PlanningForm input={testPlanningInput} isGenerating={false} onGenerate={onGenerate} />);

    await user.selectOptions(screen.getByRole("combobox", { name: "Stadion" }), "venue:test");
    await user.selectOptions(
      screen.getByRole("combobox", { name: "Termin do zablokowania" }),
      "round:test-1|2027-01-09T14:30:00+01:00",
    );
    await user.click(screen.getByRole("button", { name: "Dodaj blokadę" }));
    expect(screen.getAllByText("Stadion testowy")).toHaveLength(2);

    await user.click(screen.getByRole("button", { name: "Generuj terminarz" }));

    expect(onGenerate).toHaveBeenCalledWith({
      competitionSeasonId: "edition:test-season",
      venueUnavailability: [
        {
          venueId: "venue:test",
          start: "2027-01-09T14:30:00+01:00",
          end: "2027-01-09T16:00:00+01:00",
        },
      ],
    });
  });

  it("disables planning controls while a generation request is pending", () => {
    render(<PlanningForm input={testPlanningInput} isGenerating onGenerate={vi.fn()} />);

    expect(screen.getByRole("button", { name: "Solver układa terminarz…" })).toBeDisabled();
    expect(screen.getByRole("combobox", { name: "Stadion" })).toBeDisabled();
    expect(screen.getByRole("combobox", { name: "Termin do zablokowania" })).toBeDisabled();
  });
});
