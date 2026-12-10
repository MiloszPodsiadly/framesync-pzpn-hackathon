ALTER TABLE framesync.kickoff_slots
    ADD CONSTRAINT uq_kickoff_slots_round_and_id UNIQUE (round_id, kickoff_slot_id);

CREATE TABLE framesync.schedules (
    schedule_id VARCHAR(180) PRIMARY KEY,
    schedule_order BIGINT GENERATED ALWAYS AS IDENTITY UNIQUE,
    competition_season_id VARCHAR(120) NOT NULL
        REFERENCES framesync.competition_seasons (competition_season_id),
    created_at TIMESTAMPTZ NOT NULL,
    UNIQUE (schedule_id, competition_season_id)
);

CREATE INDEX ix_schedules_latest_by_edition
    ON framesync.schedules (competition_season_id, schedule_order DESC);

CREATE TABLE framesync.schedule_assignments (
    schedule_id VARCHAR(180) NOT NULL,
    competition_season_id VARCHAR(120) NOT NULL,
    fixture_id VARCHAR(360) NOT NULL,
    round_id VARCHAR(120) NOT NULL,
    kickoff_slot_id VARCHAR(160) NOT NULL,
    venue_id VARCHAR(120) NOT NULL REFERENCES framesync.venues (venue_id),
    occupied_duration_seconds BIGINT NOT NULL CHECK (occupied_duration_seconds > 0),
    PRIMARY KEY (schedule_id, fixture_id),
    FOREIGN KEY (schedule_id, competition_season_id)
        REFERENCES framesync.schedules (schedule_id, competition_season_id),
    FOREIGN KEY (competition_season_id, fixture_id)
        REFERENCES framesync.fixtures (competition_season_id, fixture_id),
    FOREIGN KEY (competition_season_id, round_id)
        REFERENCES framesync.rounds (competition_season_id, round_id),
    FOREIGN KEY (round_id, kickoff_slot_id)
        REFERENCES framesync.kickoff_slots (round_id, kickoff_slot_id)
);

CREATE INDEX ix_schedule_assignments_edition_round
    ON framesync.schedule_assignments (competition_season_id, round_id, schedule_id);
