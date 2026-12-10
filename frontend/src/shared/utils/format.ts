const warsawDateTime = new Intl.DateTimeFormat("pl-PL", {
  timeZone: "Europe/Warsaw",
  day: "numeric",
  month: "short",
  year: "numeric",
  hour: "2-digit",
  minute: "2-digit",
});

const warsawTime = new Intl.DateTimeFormat("pl-PL", {
  timeZone: "Europe/Warsaw",
  hour: "2-digit",
  minute: "2-digit",
});

const civilDate = new Intl.DateTimeFormat("pl-PL", {
  timeZone: "UTC",
  day: "numeric",
  month: "long",
  year: "numeric",
});

export function formatKickoff(value: string): string {
  return warsawDateTime.format(new Date(value));
}

export function formatClock(value: string): string {
  return warsawTime.format(new Date(value));
}

export function formatCivilDate(value: string): string {
  return civilDate.format(new Date(`${value}T00:00:00Z`));
}

export function formatDateRange(start: string, end: string): string {
  return `${formatCivilDate(start)} – ${formatCivilDate(end)}`;
}

export function formatDuration(milliseconds: number): string {
  if (milliseconds < 1_000) {
    return `${Math.round(milliseconds)} ms`;
  }
  return `${(milliseconds / 1_000).toLocaleString("pl-PL", { maximumFractionDigits: 2 })} s`;
}

export function formatOffsetEnd(start: string, durationSeconds: number): string {
  const instant = Date.parse(start) + durationSeconds * 1_000;
  const offsetMatch = /([+-])(\d{2}):(\d{2})$/.exec(start);
  if (!offsetMatch) {
    return new Date(instant).toISOString();
  }

  const [, sign, hourText, minuteText] = offsetMatch;
  const offsetMinutes = (Number(hourText) * 60 + Number(minuteText)) * (sign === "+" ? 1 : -1);
  const localClock = new Date(instant + offsetMinutes * 60_000).toISOString().slice(0, 19);
  return `${localClock}${sign}${hourText}:${minuteText}`;
}

export function solverStatusLabel(status: string): string {
  switch (status) {
    case "OPTIMAL":
      return "Optymalny";
    case "FEASIBLE":
      return "Poprawny";
    case "INFEASIBLE":
      return "Brak rozwiązania";
    case "UNKNOWN":
      return "Nie rozstrzygnięto";
    default:
      return status;
  }
}
