ALTER TABLE framesync.schedules
    ADD COLUMN solver_status VARCHAR(16) NOT NULL DEFAULT 'OPTIMAL'
        CHECK (solver_status IN ('OPTIMAL', 'FEASIBLE')),
    ADD COLUMN candidate_count INTEGER NOT NULL DEFAULT 0
        CHECK (candidate_count >= 0),
    ADD COLUMN solver_duration_nanos BIGINT NOT NULL DEFAULT 0
        CHECK (solver_duration_nanos >= 0);
