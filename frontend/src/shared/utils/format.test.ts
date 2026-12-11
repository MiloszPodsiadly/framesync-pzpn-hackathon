import { describe, expect, it } from "vitest";
import { formatClock, formatDuration, formatOffsetEnd } from "./format";

describe("business-time formatting", () => {
  it("shows kickoff in Europe/Warsaw regardless of the browser timezone", () => {
    expect(formatClock("2027-01-09T14:00:00Z")).toBe("15:00");
  });

  it("keeps the supplied offset when building an availability interval", () => {
    expect(formatOffsetEnd("2027-01-09T14:30:00+01:00", 5_400)).toBe(
      "2027-01-09T16:00:00+01:00",
    );
  });

  it("formats solver time in milliseconds and seconds", () => {
    expect(formatDuration(384)).toBe("384 ms");
    expect(formatDuration(1_250)).toBe("1,25 s");
  });
});
