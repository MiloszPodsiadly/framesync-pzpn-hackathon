CREATE TABLE framesync.competitions (
    competition_id VARCHAR(120) PRIMARY KEY,
    code VARCHAR(40) NOT NULL UNIQUE,
    name VARCHAR(160) NOT NULL,
    competition_type VARCHAR(32) NOT NULL
        CHECK (competition_type IN ('OFFICIAL_LEAGUE', 'DEMONSTRATION')),
    data_status VARCHAR(40) NOT NULL
        CHECK (data_status IN ('NO_SEASON_DATA', 'SIMULATED_SEASON_AVAILABLE', 'REAL_SEASON_DATA_AVAILABLE')),
    CHECK (competition_type <> 'DEMONSTRATION' OR data_status <> 'REAL_SEASON_DATA_AVAILABLE')
);

CREATE TABLE framesync.seasons (
    season_id VARCHAR(120) PRIMARY KEY,
    name VARCHAR(120) NOT NULL,
    starts_on DATE NOT NULL,
    ends_on DATE NOT NULL,
    business_zone VARCHAR(64) NOT NULL,
    provenance VARCHAR(24) NOT NULL CHECK (provenance IN ('REAL', 'DEMO_SIMULATED')),
    CHECK (ends_on >= starts_on)
);

CREATE TABLE framesync.competition_seasons (
    competition_season_id VARCHAR(120) PRIMARY KEY,
    competition_id VARCHAR(120) NOT NULL REFERENCES framesync.competitions (competition_id),
    season_id VARCHAR(120) NOT NULL REFERENCES framesync.seasons (season_id),
    UNIQUE (competition_id, season_id),
    UNIQUE (competition_season_id, competition_id)
);

CREATE TABLE framesync.clubs (
    club_id VARCHAR(120) PRIMARY KEY,
    name VARCHAR(160) NOT NULL,
    provenance VARCHAR(24) NOT NULL CHECK (provenance IN ('REAL', 'DEMO_SIMULATED'))
);

CREATE TABLE framesync.teams (
    team_id VARCHAR(120) PRIMARY KEY,
    club_id VARCHAR(120) NOT NULL REFERENCES framesync.clubs (club_id),
    name VARCHAR(160) NOT NULL,
    category VARCHAR(24) NOT NULL CHECK (category IN ('FIRST_TEAM', 'RESERVE_TEAM', 'OTHER')),
    UNIQUE (club_id, name),
    UNIQUE (team_id, club_id)
);

CREATE TABLE framesync.participations (
    participation_id VARCHAR(120) PRIMARY KEY,
    competition_season_id VARCHAR(120) NOT NULL
        REFERENCES framesync.competition_seasons (competition_season_id),
    team_id VARCHAR(120) NOT NULL REFERENCES framesync.teams (team_id),
    UNIQUE (competition_season_id, team_id),
    UNIQUE (competition_season_id, participation_id),
    UNIQUE (competition_season_id, team_id, participation_id)
);

CREATE INDEX ix_participations_team ON framesync.participations (team_id, competition_season_id);

CREATE TABLE framesync.venues (
    venue_id VARCHAR(120) PRIMARY KEY,
    name VARCHAR(160) NOT NULL,
    time_zone VARCHAR(64) NOT NULL
);

CREATE TABLE framesync.team_venues (
    team_venue_id VARCHAR(120) PRIMARY KEY,
    competition_season_id VARCHAR(120) NOT NULL,
    team_id VARCHAR(120) NOT NULL,
    venue_id VARCHAR(120) NOT NULL REFERENCES framesync.venues (venue_id),
    role VARCHAR(24) NOT NULL CHECK (role IN ('NOMINAL_HOME', 'ALTERNATE')),
    FOREIGN KEY (competition_season_id, team_id)
        REFERENCES framesync.participations (competition_season_id, team_id),
    UNIQUE (competition_season_id, team_id, venue_id, role)
);

CREATE UNIQUE INDEX ux_team_venues_one_nominal_home
    ON framesync.team_venues (competition_season_id, team_id)
    WHERE role = 'NOMINAL_HOME';

CREATE INDEX ix_team_venues_venue ON framesync.team_venues (competition_season_id, venue_id);

CREATE TABLE framesync.planning_configuration (
    competition_season_id VARCHAR(120) PRIMARY KEY
        REFERENCES framesync.competition_seasons (competition_season_id),
    match_duration_minutes SMALLINT NOT NULL CHECK (match_duration_minutes > 0)
);

CREATE TABLE framesync.rounds (
    round_id VARCHAR(120) PRIMARY KEY,
    competition_season_id VARCHAR(120) NOT NULL
        REFERENCES framesync.competition_seasons (competition_season_id),
    round_number SMALLINT NOT NULL CHECK (round_number > 0),
    UNIQUE (competition_season_id, round_number),
    UNIQUE (competition_season_id, round_id)
);

CREATE TABLE framesync.round_windows (
    round_id VARCHAR(120) PRIMARY KEY REFERENCES framesync.rounds (round_id),
    starts_at TIMESTAMPTZ NOT NULL,
    ends_at TIMESTAMPTZ NOT NULL,
    business_zone VARCHAR(64) NOT NULL,
    CHECK (ends_at > starts_at)
);

CREATE TABLE framesync.kickoff_slots (
    kickoff_slot_id VARCHAR(160) PRIMARY KEY,
    round_id VARCHAR(120) NOT NULL REFERENCES framesync.rounds (round_id),
    kickoff_at TIMESTAMPTZ NOT NULL,
    local_date DATE NOT NULL,
    local_time TIME NOT NULL,
    time_zone VARCHAR(64) NOT NULL,
    offset_seconds INTEGER NOT NULL CHECK (offset_seconds BETWEEN -64800 AND 64800),
    UNIQUE (round_id, kickoff_at)
);

CREATE INDEX ix_kickoff_slots_round_local_time
    ON framesync.kickoff_slots (round_id, local_date, local_time);

CREATE TABLE framesync.fixtures (
    fixture_id VARCHAR(360) PRIMARY KEY,
    competition_season_id VARCHAR(120) NOT NULL,
    home_team_id VARCHAR(120) NOT NULL,
    away_team_id VARCHAR(120) NOT NULL,
    CHECK (home_team_id <> away_team_id),
    UNIQUE (competition_season_id, home_team_id, away_team_id),
    UNIQUE (competition_season_id, fixture_id),
    FOREIGN KEY (competition_season_id, home_team_id)
        REFERENCES framesync.participations (competition_season_id, team_id),
    FOREIGN KEY (competition_season_id, away_team_id)
        REFERENCES framesync.participations (competition_season_id, team_id)
);

CREATE INDEX ix_fixtures_edition_away_team
    ON framesync.fixtures (competition_season_id, away_team_id);

CREATE TABLE framesync.venue_unavailabilities (
    venue_unavailability_id VARCHAR(120) PRIMARY KEY,
    venue_id VARCHAR(120) NOT NULL REFERENCES framesync.venues (venue_id),
    starts_at TIMESTAMPTZ NOT NULL,
    ends_at TIMESTAMPTZ NOT NULL,
    CHECK (ends_at > starts_at)
);

CREATE INDEX ix_venue_unavailabilities_venue_interval
    ON framesync.venue_unavailabilities (venue_id, starts_at, ends_at);
