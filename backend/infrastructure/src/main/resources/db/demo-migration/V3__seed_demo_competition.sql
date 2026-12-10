INSERT INTO framesync.competitions (competition_id, code, name, competition_type, data_status)
VALUES
    ('competition:ekstraklasa', 'EKSTRAKLASA', 'Ekstraklasa', 'OFFICIAL_LEAGUE', 'NO_SEASON_DATA'),
    ('competition:first-league', 'FIRST_LEAGUE', '1. Liga', 'OFFICIAL_LEAGUE', 'NO_SEASON_DATA'),
    ('competition:second-league', 'SECOND_LEAGUE', '2. Liga', 'OFFICIAL_LEAGUE', 'NO_SEASON_DATA'),
    ('competition:demo', 'DEMO_LEAGUE', 'FrameSync Demo League', 'DEMONSTRATION', 'SIMULATED_SEASON_AVAILABLE')
ON CONFLICT (competition_id) DO NOTHING;

INSERT INTO framesync.seasons
    (season_id, name, starts_on, ends_on, business_zone, provenance)
VALUES
    ('season:demo-2027', 'Demo Season 2027', DATE '2027-04-10', DATE '2027-05-16', 'Europe/Warsaw', 'DEMO_SIMULATED')
ON CONFLICT (season_id) DO NOTHING;

INSERT INTO framesync.competition_seasons (competition_season_id, competition_id, season_id)
VALUES ('edition:demo-2027', 'competition:demo', 'season:demo-2027')
ON CONFLICT (competition_season_id) DO NOTHING;

INSERT INTO framesync.clubs (club_id, name, provenance)
VALUES
    ('club:latarnicy', 'Latarnicy Gdańsk', 'DEMO_SIMULATED'),
    ('club:wilki', 'Szare Wilki Poznań', 'DEMO_SIMULATED'),
    ('club:rycerze', 'Leśni Rycerze Kraków', 'DEMO_SIMULATED'),
    ('club:jeziorni', 'Jeziorni Białystok', 'DEMO_SIMULATED')
ON CONFLICT (club_id) DO NOTHING;

INSERT INTO framesync.teams (team_id, club_id, name, category)
VALUES
    ('team:latarnicy', 'club:latarnicy', 'Latarnicy Gdańsk', 'FIRST_TEAM'),
    ('team:wilki', 'club:wilki', 'Szare Wilki Poznań', 'FIRST_TEAM'),
    ('team:rycerze', 'club:rycerze', 'Leśni Rycerze Kraków', 'FIRST_TEAM'),
    ('team:jeziorni', 'club:jeziorni', 'Jeziorni Białystok', 'FIRST_TEAM')
ON CONFLICT (team_id) DO NOTHING;

INSERT INTO framesync.participations (participation_id, competition_season_id, team_id)
VALUES
    ('participation:demo-2027:latarnicy', 'edition:demo-2027', 'team:latarnicy'),
    ('participation:demo-2027:wilki', 'edition:demo-2027', 'team:wilki'),
    ('participation:demo-2027:rycerze', 'edition:demo-2027', 'team:rycerze'),
    ('participation:demo-2027:jeziorni', 'edition:demo-2027', 'team:jeziorni')
ON CONFLICT (participation_id) DO NOTHING;

INSERT INTO framesync.venues (venue_id, name, time_zone)
VALUES
    ('venue:bursztyn', 'Bursztyn Arena', 'Europe/Warsaw'),
    ('venue:wiatr', 'Stadion Północnego Wiatru', 'Europe/Warsaw'),
    ('venue:lesny', 'Leśny Park Sportowy', 'Europe/Warsaw'),
    ('venue:jezioro', 'Stadion Nad Jeziorem', 'Europe/Warsaw')
ON CONFLICT (venue_id) DO NOTHING;

INSERT INTO framesync.team_venues
    (team_venue_id, competition_season_id, team_id, venue_id, role)
VALUES
    ('team-venue:demo-2027:latarnicy', 'edition:demo-2027', 'team:latarnicy', 'venue:bursztyn', 'NOMINAL_HOME'),
    ('team-venue:demo-2027:wilki', 'edition:demo-2027', 'team:wilki', 'venue:wiatr', 'NOMINAL_HOME'),
    ('team-venue:demo-2027:rycerze', 'edition:demo-2027', 'team:rycerze', 'venue:lesny', 'NOMINAL_HOME'),
    ('team-venue:demo-2027:jeziorni', 'edition:demo-2027', 'team:jeziorni', 'venue:jezioro', 'NOMINAL_HOME')
ON CONFLICT (team_venue_id) DO NOTHING;

INSERT INTO framesync.planning_configuration (competition_season_id, match_duration_minutes)
VALUES ('edition:demo-2027', 120)
ON CONFLICT (competition_season_id) DO NOTHING;

INSERT INTO framesync.rounds (round_id, competition_season_id, round_number)
VALUES
    ('round:demo-2027:01', 'edition:demo-2027', 1),
    ('round:demo-2027:02', 'edition:demo-2027', 2),
    ('round:demo-2027:03', 'edition:demo-2027', 3),
    ('round:demo-2027:04', 'edition:demo-2027', 4),
    ('round:demo-2027:05', 'edition:demo-2027', 5),
    ('round:demo-2027:06', 'edition:demo-2027', 6)
ON CONFLICT (round_id) DO NOTHING;

WITH round_seed(round_id, round_date) AS (
    VALUES
        ('round:demo-2027:01', DATE '2027-04-10'),
        ('round:demo-2027:02', DATE '2027-04-17'),
        ('round:demo-2027:03', DATE '2027-04-24'),
        ('round:demo-2027:04', DATE '2027-05-01'),
        ('round:demo-2027:05', DATE '2027-05-08'),
        ('round:demo-2027:06', DATE '2027-05-15')
)
INSERT INTO framesync.round_windows (round_id, starts_at, ends_at, business_zone)
SELECT
    round_id,
    (round_date + TIME '12:00') AT TIME ZONE 'Europe/Warsaw',
    ((round_date + 2) + TIME '00:00') AT TIME ZONE 'Europe/Warsaw',
    'Europe/Warsaw'
FROM round_seed
ON CONFLICT (round_id) DO NOTHING;

WITH round_seed(round_id, round_date) AS (
    VALUES
        ('round:demo-2027:01', DATE '2027-04-10'),
        ('round:demo-2027:02', DATE '2027-04-17'),
        ('round:demo-2027:03', DATE '2027-04-24'),
        ('round:demo-2027:04', DATE '2027-05-01'),
        ('round:demo-2027:05', DATE '2027-05-08'),
        ('round:demo-2027:06', DATE '2027-05-15')
), slot_seed(day_offset, local_time) AS (
    VALUES (0, TIME '15:00'), (0, TIME '18:00'), (1, TIME '15:00'), (1, TIME '18:00')
)
INSERT INTO framesync.kickoff_slots
    (kickoff_slot_id, round_id, kickoff_at, local_date, local_time, time_zone, offset_seconds)
SELECT
    'slot:demo-2027:' || right(round_seed.round_id, 2) || ':'
        || to_char(round_seed.round_date + slot_seed.day_offset, 'YYYY-MM-DD') || ':'
        || to_char(slot_seed.local_time, 'HH24-MI'),
    round_seed.round_id,
    ((round_seed.round_date + slot_seed.day_offset) + slot_seed.local_time) AT TIME ZONE 'Europe/Warsaw',
    round_seed.round_date + slot_seed.day_offset,
    slot_seed.local_time,
    'Europe/Warsaw',
    7200
FROM round_seed CROSS JOIN slot_seed
ON CONFLICT (kickoff_slot_id) DO NOTHING;

INSERT INTO framesync.fixtures
    (fixture_id, competition_season_id, home_team_id, away_team_id)
SELECT
    'fixture:edition:demo-2027:' || home.team_id || ':' || away.team_id,
    home.competition_season_id,
    home.team_id,
    away.team_id
FROM framesync.participations home
JOIN framesync.participations away
    ON away.competition_season_id = home.competition_season_id
    AND away.team_id <> home.team_id
WHERE home.competition_season_id = 'edition:demo-2027'
ON CONFLICT (fixture_id) DO NOTHING;
