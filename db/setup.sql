-- SetForge — PostgreSQL 18 schema (3NF), indexes, and analytics views

CREATE TABLE exercises (
    exercise_id  INTEGER      GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    name         VARCHAR(120) NOT NULL UNIQUE CHECK (LENGTH(BTRIM(name)) > 0),
    muscle_group VARCHAR(20)  NOT NULL CHECK (muscle_group IN ('CHEST', 'BACK', 'LEGS', 'SHOULDERS', 'ARMS', 'CORE')),
    equipment    VARCHAR(20)  NOT NULL CHECK (equipment IN ('BARBELL', 'DUMBBELL', 'MACHINE', 'CABLE', 'BODYWEIGHT')),
    created_at   TIMESTAMPTZ  NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE workout_templates (
    template_id      INTEGER      GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    name             VARCHAR(120) NOT NULL UNIQUE CHECK (LENGTH(BTRIM(name)) > 0),
    progression_type VARCHAR(24)  NOT NULL DEFAULT 'LINEAR'
                                  CHECK (progression_type IN ('LINEAR', 'DOUBLE_PROGRESSION', 'RPE_DELOAD')),
    created_at       TIMESTAMPTZ  NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE template_exercises (
    template_id       INTEGER      NOT NULL REFERENCES workout_templates(template_id) ON DELETE CASCADE,
    exercise_id       INTEGER      NOT NULL REFERENCES exercises(exercise_id)         ON DELETE RESTRICT,
    sort_order        INTEGER      NOT NULL CHECK (sort_order >= 1),
    target_sets       INTEGER      NOT NULL CHECK (target_sets >= 1),
    min_reps          INTEGER      NOT NULL CHECK (min_reps >= 1),
    max_reps          INTEGER      NOT NULL CHECK (max_reps >= min_reps),
    working_weight_kg NUMERIC(6,2) NOT NULL DEFAULT 0.00 CHECK (working_weight_kg >= 0),
    PRIMARY KEY (template_id, exercise_id),
    UNIQUE (template_id, sort_order)
);

CREATE TABLE workout_sessions (
    session_id   INTEGER      GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    template_id  INTEGER      NULL DEFAULT NULL REFERENCES workout_templates(template_id) ON DELETE SET NULL,
    session_name VARCHAR(120) NOT NULL CHECK (LENGTH(BTRIM(session_name)) > 0),
    status       VARCHAR(16)  NOT NULL DEFAULT 'PLANNED'
                              CHECK (status IN ('PLANNED', 'IN_PROGRESS', 'COMPLETED', 'CANCELLED')),
    created_at   TIMESTAMPTZ  NOT NULL DEFAULT CURRENT_TIMESTAMP,
    started_at   TIMESTAMPTZ  NULL DEFAULT NULL,
    completed_at TIMESTAMPTZ  NULL DEFAULT NULL,
    CHECK (completed_at IS NULL OR (started_at IS NOT NULL AND completed_at >= started_at)),
    -- Keeps DB timestamps aligned with SessionState transitions
    CHECK (
        (status = 'PLANNED'     AND started_at IS NULL     AND completed_at IS NULL) OR
        (status = 'IN_PROGRESS' AND started_at IS NOT NULL AND completed_at IS NULL) OR
        (status = 'COMPLETED'   AND started_at IS NOT NULL AND completed_at IS NOT NULL
                                AND completed_at >= started_at) OR
        (status = 'CANCELLED'   AND completed_at IS NULL)
    )
);

CREATE TABLE set_logs (
    set_id      INTEGER      GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    session_id  INTEGER      NOT NULL REFERENCES workout_sessions(session_id) ON DELETE CASCADE,
    exercise_id INTEGER      NOT NULL REFERENCES exercises(exercise_id)       ON DELETE RESTRICT,
    set_number  INTEGER      NOT NULL CHECK (set_number >= 1),
    weight_kg   NUMERIC(6,2) NOT NULL CHECK (weight_kg >= 0),
    reps        INTEGER      NOT NULL CHECK (reps >= 1),
    rpe         NUMERIC(3,1) NOT NULL CHECK (rpe >= 1.0 AND rpe <= 10.0),
    logged_at   TIMESTAMPTZ  NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE (session_id, exercise_id, set_number)
);

CREATE TABLE session_milestones (
    milestone_id   INTEGER      GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    session_id     INTEGER      NOT NULL REFERENCES workout_sessions(session_id) ON DELETE CASCADE,
    exercise_id    INTEGER      NOT NULL REFERENCES exercises(exercise_id)       ON DELETE RESTRICT,
    milestone_type VARCHAR(24)  NOT NULL
                                CHECK (milestone_type IN ('NEW_EST_1RM_PR', 'TARGET_WEIGHT_UP', 'DELOAD_TRIGGERED')),
    message        VARCHAR(255) NOT NULL CHECK (LENGTH(BTRIM(message)) > 0),
    created_at     TIMESTAMPTZ  NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE (session_id, exercise_id, milestone_type)
);

-- Explicit B-tree indexes for FKs and core query paths
CREATE INDEX idx_template_exercises_exercise_id     ON template_exercises (exercise_id);
CREATE INDEX idx_workout_sessions_template_id       ON workout_sessions (template_id);
CREATE INDEX idx_workout_sessions_status_created_at ON workout_sessions (status, created_at DESC);
CREATE INDEX idx_set_logs_session_id_logged_at      ON set_logs (session_id, logged_at);
CREATE INDEX idx_set_logs_exercise_id_session_id    ON set_logs (exercise_id, session_id);
CREATE INDEX idx_set_logs_logged_at                 ON set_logs (logged_at);
CREATE INDEX idx_session_milestones_session_id      ON session_milestones (session_id, created_at);
CREATE INDEX idx_session_milestones_exercise_id     ON session_milestones (exercise_id);

-- View 1: Best set per (session, exercise) ranked by Epley Estimated 1RM
CREATE OR REPLACE VIEW v_exercise_pr_leaderboard AS
WITH scored_sets AS (
    SELECT
        s.set_id,
        s.session_id,
        ws.session_name,
        s.exercise_id,
        e.name AS exercise_name,
        e.muscle_group,
        s.weight_kg,
        s.reps,
        s.rpe,
        s.logged_at,
        CASE
            WHEN s.reps = 1 THEN s.weight_kg
            ELSE ROUND(s.weight_kg * (30 + s.reps) / 30.0, 2)
        END AS est_1rm
    FROM set_logs s
    JOIN workout_sessions ws ON ws.session_id = s.session_id
    JOIN exercises e ON e.exercise_id = s.exercise_id
    WHERE ws.status = 'COMPLETED'
      AND s.weight_kg > 0
),
best_per_session AS (
    SELECT
        *,
        ROW_NUMBER() OVER (
            PARTITION BY session_id, exercise_id
            ORDER BY est_1rm DESC, logged_at ASC, set_id ASC
        ) AS rn
    FROM scored_sets
)
SELECT
    RANK() OVER (
        PARTITION BY exercise_id
        ORDER BY est_1rm DESC, logged_at ASC
    ) AS pr_rank,
    exercise_id,
    exercise_name,
    muscle_group,
    session_id,
    session_name,
    weight_kg,
    reps,
    rpe,
    est_1rm,
    logged_at
FROM best_per_session
WHERE rn = 1;

-- View 2: Weekly volume across all 6 muscle groups (including 0-set groups)
CREATE OR REPLACE VIEW v_weekly_muscle_volume AS
WITH muscle_groups(muscle_group) AS (
    VALUES
        ('CHEST'),
        ('BACK'),
        ('LEGS'),
        ('SHOULDERS'),
        ('ARMS'),
        ('CORE')
),
completed_sets AS (
    SELECT
        DATE_TRUNC('week', s.logged_at) AS week_start,
        e.muscle_group,
        s.set_id,
        s.weight_kg,
        s.reps
    FROM set_logs s
    JOIN workout_sessions ws ON ws.session_id = s.session_id
    JOIN exercises e ON e.exercise_id = s.exercise_id
    WHERE ws.status = 'COMPLETED'
),
active_weeks AS (
    SELECT DISTINCT week_start FROM completed_sets
    UNION
    SELECT DATE_TRUNC('week', CURRENT_TIMESTAMP) AS week_start
)
SELECT
    aw.week_start,
    mg.muscle_group,
    COUNT(cs.set_id) AS working_sets,
    COALESCE(SUM(cs.weight_kg * cs.reps), 0.00)::NUMERIC(12,2) AS total_volume_kg
FROM active_weeks aw
CROSS JOIN muscle_groups mg
LEFT JOIN completed_sets cs
       ON cs.week_start = aw.week_start
      AND cs.muscle_group = mg.muscle_group
GROUP BY aw.week_start, mg.muscle_group
ORDER BY aw.week_start DESC, mg.muscle_group ASC;