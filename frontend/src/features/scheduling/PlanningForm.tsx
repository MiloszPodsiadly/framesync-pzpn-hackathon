import { useMemo, useState } from "react";
import { CalendarClock, Plus, Sparkles, Trash2 } from "lucide-react";
import type { FormEvent } from "react";
import type { PlanningInput, VenueUnavailability } from "../../shared/api/types";
import { Button } from "../../shared/ui/primitives";
import { formatKickoff, formatOffsetEnd } from "../../shared/utils/format";

const blockLimit = 32;

interface DraftBlock extends VenueUnavailability {
  key: string;
}

export function PlanningForm({
  input,
  isGenerating,
  onGenerate,
}: {
  input: PlanningInput;
  isGenerating: boolean;
  onGenerate: (request: { competitionSeasonId: string; venueUnavailability: VenueUnavailability[] }) => void;
}) {
  const [venueId, setVenueId] = useState("");
  const [slotKey, setSlotKey] = useState("");
  const [blocks, setBlocks] = useState<DraftBlock[]>([]);
  const slots = useMemo(
    () =>
      input.rounds.flatMap((round) =>
        round.kickoffSlots.map((slot) => ({
          key: `${round.roundId}|${slot.kickoffAt}`,
          roundNumber: round.number,
          kickoffAt: slot.kickoffAt,
        })),
      ),
    [input.rounds],
  );

  const selectedSlot = slots.find((slot) => slot.key === slotKey);
  const selectedVenue = input.venues.find((venue) => venue.venueId === venueId);

  function addBlock() {
    if (!selectedSlot || !selectedVenue || blocks.length >= blockLimit) return;
    const block: DraftBlock = {
      key: `${selectedVenue.venueId}-${selectedSlot.kickoffAt}`,
      venueId: selectedVenue.venueId,
      start: selectedSlot.kickoffAt,
      end: formatOffsetEnd(selectedSlot.kickoffAt, input.matchDurationSeconds),
    };
    setBlocks((current) => [...current, block]);
    setSlotKey("");
  }

  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    onGenerate({
      competitionSeasonId: input.competitionSeasonId,
      venueUnavailability: blocks.map(({ venueId: blockedVenueId, start, end }) => ({
        venueId: blockedVenueId,
        start,
        end,
      })),
    });
  }

  return (
    <form className="planning-form" onSubmit={submit}>
      <div className="form-intro">
        <div className="form-intro__icon"><CalendarClock size={19} aria-hidden="true" /></div>
        <div>
          <strong>Ograniczenia dostępności stadionu</strong>
          <p>Dodaj przedziały z katalogu terminów. Godziny są wysyłane z offsetem dla Europe/Warsaw.</p>
        </div>
      </div>

      <div className="block-fields">
        <div className="field">
          <label className="field__label" htmlFor="venue-block-select">Stadion</label>
          <span className="select-wrap">
            <select
              aria-label="Stadion"
              id="venue-block-select"
              value={venueId}
              onChange={(event) => setVenueId(event.target.value)}
              disabled={isGenerating || input.venues.length === 0}
            >
              <option value="">Wybierz stadion</option>
              {input.venues.map((venue) => (
                <option key={venue.venueId} value={venue.venueId}>{venue.venueName}</option>
              ))}
            </select>
            <span className="select-chevron" aria-hidden="true">⌄</span>
          </span>
        </div>

        <div className="field">
          <label className="field__label" htmlFor="slot-block-select">Termin do zablokowania</label>
          <span className="select-wrap">
            <select
              aria-label="Termin do zablokowania"
              id="slot-block-select"
              value={slotKey}
              onChange={(event) => setSlotKey(event.target.value)}
              disabled={isGenerating || slots.length === 0}
            >
              <option value="">Wybierz kolejkę i kickoff</option>
              {slots.map((slot) => (
                <option key={slot.key} value={slot.key}>
                  Kolejka {slot.roundNumber} · {formatKickoff(slot.kickoffAt)}
                </option>
              ))}
            </select>
            <span className="select-chevron" aria-hidden="true">⌄</span>
          </span>
        </div>
        <Button
          className="add-block-button"
          disabled={!selectedSlot || !selectedVenue || blocks.length >= blockLimit || isGenerating}
          onClick={addBlock}
          type="button"
          variant="secondary"
          leadingIcon={<Plus size={16} aria-hidden="true" />}
        >
          Dodaj blokadę
        </Button>
      </div>

      <div className="block-list" aria-live="polite">
        <div className="block-list__heading">
          <span>Blokady w tym wywołaniu</span>
          <span>{blocks.length} / {blockLimit}</span>
        </div>
        {blocks.length === 0 ? (
          <p className="block-list__empty">Nie dodano ograniczeń. Możesz wygenerować terminarz bez blokad.</p>
        ) : (
          <ul>
            {blocks.map((block, index) => {
              const venue = input.venues.find((item) => item.venueId === block.venueId);
              return (
                <li className="block-chip" key={block.key}>
                  <span className="block-chip__index">{String(index + 1).padStart(2, "0")}</span>
                  <span className="block-chip__copy">
                    <strong>{venue?.venueName ?? block.venueId}</strong>
                    <small>{formatKickoff(block.start)} · {input.businessZone}</small>
                  </span>
                  <button
                    aria-label={`Usuń blokadę dla ${venue?.venueName ?? block.venueId}`}
                    className="icon-button icon-button--small"
                    disabled={isGenerating}
                    onClick={() => setBlocks((current) => current.filter((item) => item.key !== block.key))}
                    type="button"
                  >
                    <Trash2 size={15} aria-hidden="true" />
                  </button>
                </li>
              );
            })}
          </ul>
        )}
        {blocks.length > 0 && (
          <button
            className="clear-blocks"
            disabled={isGenerating}
            onClick={() => setBlocks([])}
            type="button"
          >
            Wyczyść wszystkie blokady
          </button>
        )}
      </div>

      <div className="form-footer">
        <p>Silnik otrzyma wyłącznie powyższe dane dostępności. Konfiguracja solvera pozostaje po stronie backendu.</p>
        <Button
          className="generate-button"
          disabled={isGenerating}
          type="submit"
          leadingIcon={isGenerating ? <span className="button-spinner" aria-hidden="true" /> : <Sparkles size={16} aria-hidden="true" />}
        >
          {isGenerating ? "Solver układa terminarz…" : "Generuj terminarz"}
        </Button>
      </div>
    </form>
  );
}
