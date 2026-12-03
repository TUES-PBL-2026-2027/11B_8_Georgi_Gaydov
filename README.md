# SetForge — Smart Progressive Overload & Workout Engine

> Integrated Course Project — Software Development (РС), Object-Oriented Programming (ООП), Databases (БД), and Virtualization & Cloud Technologies (ВОТ)

---

## 1. Project Concept, Scope & Subject Alignment

**SetForge** is a web application for building strength-training templates, logging live workout sessions set by set, and automatically calculating progressive overload targets and personal-record milestones upon completion.

To keep the scope realistic for a single developer and focused on clean architecture, domain logic, and relational SQL, the application runs as an **open single-workspace platform without user accounts, passwords, or authentication**.

### Course Alignment Across the Four Subjects

| Subject                          | Concrete Deliverables in SetForge                                                                                                                                                                                                                                              |
| -------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------ |
| **ООП (Java 25)**                | Encapsulated domain model, composition over inheritance (`WorkoutSession` → `SessionState`), interfaces, polymorphism (`ProgressionStrategy`, `SessionCompletedObserver`), constructor injection, and explicit `BigDecimal` arithmetic.                                        |
| **РС (Architecture & Patterns)** | Strict one-way layered architecture (`web` → `service` → `domain` ← `data`), Repository behind interfaces, Strategy + State + Observer, fail-fast input validation, JUnit 5 unit suite, and incremental Git history.                                                           |
| **БД (PostgreSQL 18)**           | 3NF relational schema (`db/setup.sql`), composite PK, `CHECK` constraints, `ON DELETE CASCADE / RESTRICT / SET NULL`, parameterized JDBC `PreparedStatement`, transactions, CTEs, `CROSS JOIN` / `LEFT JOIN`, and SQL `VIEW`s with `RANK()` / `ROW_NUMBER()` window functions. |
| **ВОТ (Docker & VM)**            | 3-container Docker Compose stack (`frontend` Nginx Alpine, `backend` Java 25, `db` PostgreSQL 18 with `pg_isready` healthcheck and persistent volume `setforge_pgdata`) deployed on a Rocky Linux VM with `firewalld` (ports `22/SSH`, `80/HTTP`).                             |

---

## 2. Requirements Specification

### 2.1 Functional Requirements (Use Cases)

#### UC-1: Exercise Catalog & Workout Templates

- **Exercises:** Create, edit, list, and delete exercises (unique name, muscle group, equipment type). Deletion is rejected (`409 Conflict`) if the exercise is referenced in any template or logged set (`ExerciseService` pre-check + SQL `ON DELETE RESTRICT`).
- **Templates:** Create workout templates (e.g., _Push Day A_) with ordered exercises (rejecting duplicate `exerciseId` entries with `400 Bad Request`), `target_sets`, rep range (`min_reps–max_reps`), current `working_weight_kg`, and a configured `ProgressionType` (`LINEAR`, `DOUBLE_PROGRESSION`, or `RPE_DELOAD`). Templates can also be edited (transactional item replacement) or deleted (`ON DELETE CASCADE` to template items, `ON DELETE SET NULL` on past sessions).

#### UC-2: Live Workout Session & Set Logging

- Create a workout session (blank or from a template) in `PLANNED` status, then transition it via `start`, `complete`, or `cancel`.
- When linked to a template, `GET /api/sessions/{id}` also returns `templateTargets` (`sortOrder`, `targetSets`, `minReps`, `maxReps`, `workingWeightKg`) so the UI can pre-fill targets before any sets are logged.
- Log sets (`exerciseId`, `weightKg`, `reps`, required `rpe` `1.0–10.0`) and delete mistyped sets while the session is `IN_PROGRESS`. Logging an extra exercise not present in the template is permitted (ignored by progression, still eligible for 1RM PRs).
- `DELETE /api/sessions/{id}/sets/{setId}` verifies that `setId` belongs to `sessionId` (`404 Not Found` otherwise).
- `setNumber` is computed automatically by the backend (`maxExistingSetNumberForExercise + 1`) so deleting an earlier set never causes numbering collisions.

#### UC-3: Automatic Progressive Overload & Milestone Detection

Completing an `IN_PROGRESS` session transitions it to `COMPLETED` (locking edits) and triggers two independent post-workout reactions, returning both the updated session and newly created milestones:

1. **Progression Target Update** _(when linked to a template)_: Evaluates each template exercise that has **at least 1 logged set** in the session using the template's `ProgressionStrategy`. Updates `TemplateExercise.workingWeightKg` and records `TARGET_WEIGHT_UP` only when `nextWeight > current`, or `DELOAD_TRIGGERED` only when `nextWeight < current`. Template exercises with `0` logged sets are treated as skipped and left unchanged.
2. **PR Detection:** Compares the session's highest positive Estimated 1RM (`est_1rm > 0`) per exercise against all `COMPLETED` sessions **excluding the current session**, recording at most one `NEW_EST_1RM_PR` milestone per exercise when a new record (or initial positive baseline) is achieved.

#### UC-4: Analytics & Leaderboards

- View per-exercise **Personal Record Leaderboards** (best set per session ranked by Estimated 1RM via `RANK() OVER`) and **Weekly Muscle-Group Volume** (working sets & tonnage across all 6 muscle groups per active week, including unworked groups with `0` sets), queried cleanly via `AnalyticsRepository` from PostgreSQL `VIEW`s.

```mermaid
flowchart LR
    Athlete((Athlete))
    subgraph SetForge System
        UC1([UC1: Manage Exercises & Templates])
        UC2([UC2: Run Session & Log/Delete Sets])
        UC3([UC3: Complete Session & Auto-Progress])
        UC4([UC4: View PRs & Weekly Volume])
        UC3_1([Update Next Working Weight])
        UC3_2([Detect Est. 1RM PRs])
        UC4_1([Query SQL Views: RANK / CROSS JOIN])
    end

    Athlete --> UC1
    Athlete --> UC2
    Athlete --> UC3
    Athlete --> UC4
    UC3 -.->|include| UC3_1
    UC3 -.->|include| UC3_2
    UC4 -.->|include| UC4_1
```

### 2.2 Non-Functional Requirements (NFR)

- **NFR-1 — Offline Testability:** Business logic (`domain` and `service`) must run cleanly in isolation via `mvn test` using `InMemory*Repository` with zero dependency on Docker or PostgreSQL.
- **NFR-2 — Relational Data Integrity:** All persistent invariants (`CHECK`, `UNIQUE`, `NOT NULL`, `FK` actions) are enforced by PostgreSQL 18 in 3NF, with zero calculated totals stored as redundant table columns.
- **NFR-3 — Fail-Fast Security & Error Hygiene:** Parameterized `PreparedStatement` queries eliminate SQL injection; malformed inputs fail fast at API boundaries (`400 Bad Request`); exceptions are mapped centrally without leaking stack traces or DB credentials.
- **NFR-4 — Reproducible Deployment & Clean UI Separation:** A fresh clone builds and launches via `.env.example` + `docker compose up --build` behind Nginx reverse proxy, and the frontend contains zero SQL and zero progression/1RM business rules.

---

## 3. Business Logic Rules & Edge Cases

### 3.1 Progression Strategy Rules

Let `targetSets = target.getTargetSets()`, `minReps = target.getMinReps()`, `maxReps = target.getMaxReps()`, and `current = target.getWorkingWeightKg()`.

**Skipped-exercise rule:** Progression is evaluated **only** when `performed.size() >= 1`. If `performed.isEmpty()` (the athlete skipped that template exercise), `ProgressionTargetObserver` leaves `workingWeightKg` unchanged and creates no milestone.

| Strategy                                      | Increase Condition                                                                                       | Hold Condition                                                                                        | Deload Condition                                                                                                            |
| --------------------------------------------- | -------------------------------------------------------------------------------------------------------- | ----------------------------------------------------------------------------------------------------- | --------------------------------------------------------------------------------------------------------------------------- |
| **Linear** (`LINEAR`)                         | `performed.size() >= targetSets`, every set `reps >= minReps`, avg RPE `<= 9.0` → **`current + 2.5 kg`** | Partial sets (`1 <= size < targetSets`), any set `reps < minReps`, or avg RPE `> 9.0` → **unchanged** | _(none — holds weight)_                                                                                                     |
| **Double Progression** (`DOUBLE_PROGRESSION`) | `performed.size() >= targetSets` and **every** set `reps >= maxReps` → **`current + 2.5 kg`**            | Partial sets (`1 <= size < targetSets`), or any set `reps < maxReps` → **unchanged**                  | _(none — holds weight)_                                                                                                     |
| **RPE Auto-Regulation** (`RPE_DELOAD`)        | `performed.size() >= targetSets`, every set `>= minReps`, avg RPE `<= 8.0` → **`current + 2.5 kg`**      | `performed.size() >= targetSets`, every set `>= minReps`, `8.0 < avg RPE < 9.5` → **unchanged**       | Partial sets (`1 <= size < targetSets`), any set `reps < minReps`, or avg RPE `>= 9.5` → **`current * 0.90` (-10% deload)** |

### 3.2 Rounding, `BigDecimal`, Bodyweight Sets, and Epley 1RM Consistency

- **Plate Rounding:** Calculated weights are rounded to the nearest `WEIGHT_ROUNDING_STEP_KG = 2.5` (with floor `>= 0`) using `RoundingMode.HALF_UP` (e.g., `62.5 * 0.90 = 56.25 → 57.5 kg`).
- **Minimum-Weight / `0 kg` Deload Guard:** If `current` is `0.0 kg` (bodyweight) or `2.5 kg` (where `2.5 * 0.90 = 2.25` rounds back to `2.5 kg`), `nextWeight.compareTo(current) == 0`, so `ProgressionTargetObserver` does **not** emit a `DELOAD_TRIGGERED` or `TARGET_WEIGHT_UP` milestone.
- **Safe Division & Java/SQL Epley Parity:** Every `BigDecimal.divide(...)` explicitly specifies scale and `RoundingMode.HALF_UP`. To match PostgreSQL `ROUND(weight_kg * (1 + reps / 30.0), 2)` down to `0.01`, Java avoids pre-rounding `reps / 30` and computes:
  - If `weightKg <= 0`: `est_1rm = 0.00` (excluded from `NEW_EST_1RM_PR` milestones)
  - If `reps == 1`: `est_1rm = weightKg.setScale(2, RoundingMode.HALF_UP)`
  - If `reps > 1`: `est_1rm = weightKg.multiply(BigDecimal.valueOf(EPLEY_DIVISOR + reps)).divide(BigDecimal.valueOf(EPLEY_DIVISOR), 2, RoundingMode.HALF_UP)`
- **PR Deduplication & Baseline:** `MilestoneDetectionObserver` queries the highest prior Estimated 1RM across all `COMPLETED` sessions where `session_id <> currentSessionId` (so completing an older `PLANNED` session out of creation order still compares accurately against already-completed workouts). If the session's highest positive Estimated 1RM (`> 0`) beats the prior record (or establishes the first positive baseline), exactly one `NEW_EST_1RM_PR` milestone is recorded for that exercise.

---

## 4. Tech Stack

| Layer / Subject           | Chosen Technology                                                           | Purpose                                                                                                                                                             |
| ------------------------- | --------------------------------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| **Frontend (UI)**         | HTML5, CSS3, Bootstrap 5, Vanilla JS (`Fetch API`)                          | Visualizes workouts/analytics and sends JSON requests. Contains **no business logic and no SQL**.                                                                   |
| **Backend (ООП / РС)**    | **Java 25 (LTS)**, JDK `HttpServer`, `JDBC`, `Jackson`, Maven, `JUnit 5`    | Framework-free layered OOP architecture with constructor injection, parameterized `PreparedStatement` SQL, and fast in-memory tests.                                |
| **Database (БД)**         | PostgreSQL 18 + raw SQL (`db/setup.sql`)                                    | 3NF schema, composite PK, `CHECK` constraints, `ON DELETE CASCADE/RESTRICT/SET NULL`, `CTE`, `CROSS JOIN`, `LEFT JOIN`, and `VIEW`s with `ROW_NUMBER()` / `RANK()`. |
| **Containers & VM (ВОТ)** | Docker Engine, Docker Compose, Nginx (Alpine), Rocky Linux VM (`firewalld`) | 3 isolated containers (`frontend`, `backend`, `db` with `pg_isready` healthcheck) and persistent volume `setforge_pgdata`.                                          |

---

## 5. System Architecture & Deployment

### 5.1 One-Way Code Layer Dependencies

All dependencies point strictly inward/downward toward `domain`:  
`web (HTTP/JSON) → service (Use Cases & Observers) → domain (Models, Patterns, Repository Interfaces) ← data (JDBC / In-Memory)`

- **`web/`:** `BaseApiHandler` / `JsonHttpHelper` (instantiated and passed via constructor—not a bag of `static` utilities) centralizes JSON parsing, response headers, path ID extraction, and exception-to-HTTP mapping (`400 Bad Request`, `404 Not Found`, `409 Conflict`, `500 Internal Server Error` without leaking stack traces). Handlers (`ExerciseHandler`, `TemplateHandler`, `SessionHandler`, `AnalyticsHandler`) stay thin and contain zero SQL or business rules.
- **`service/` & `domain/`:** Contain domain entities, stateless `SessionState`, `ProgressionStrategy` implementations, `SessionCompletedObserver`s, and repository interfaces. **Zero `java.sql.*` imports.**
  - `ExerciseService.deleteExercise(id)` explicitly checks `templateRepo.existsByExerciseId(id)` and `sessionRepo.existsByExerciseId(id)` before calling `exerciseRepo.deleteById(id)`, ensuring `InMemory` tests match PostgreSQL `ON DELETE RESTRICT` (`409 Conflict`).
  - `WorkoutSessionService.completeSession(id)` runs post-completion updates cleanly (using a lightweight `TransactionRunner` in PostgreSQL mode so session status, template weight updates, and milestones commit atomically, with a no-op runner in `InMemory` tests).
- **`data.postgres/` & `data.memory/`:** Implement repository interfaces (`Postgres*Repository` via JDBC, `InMemory*Repository` for isolated JUnit 5 tests). Multi-statement writes such as replacing `template_exercises` in `PostgresTemplateRepository.update(...)` run inside an explicit JDBC transaction (`setAutoCommit(false)` / `commit()` / `rollback()`). `AppMain` acts as the single Composition Root wiring everything via constructor injection.

```mermaid
flowchart TB
    AppMain["AppMain (Composition Root — Constructor Injection)"]

    subgraph Presentation["Presentation Layer (web/)"]
        Handlers["ExerciseHandler · TemplateHandler · SessionHandler · AnalyticsHandler"]
        Helper["BaseApiHandler · JsonHttpHelper (Central Error Mapping)"]
    end

    subgraph Logic["Business Logic Layer (service/ + domain/)"]
        Services["ExerciseService · TemplateService · WorkoutSessionService · AnalyticsService"]
        Observers["ProgressionTargetObserver · MilestoneDetectionObserver"]
        Domain["Models · SessionState · ProgressionStrategy · Repository Interfaces"]
    end

    subgraph Data["Data Access Layer (data/)"]
        PG["data.postgres (JDBC): PostgresExerciseRepo · PostgresTemplateRepo · PostgresSessionRepo · PostgresMilestoneRepo · PostgresAnalyticsRepo"]
        MEM["data.memory (Tests): InMemoryExerciseRepo · InMemoryTemplateRepo · InMemorySessionRepo · InMemoryMilestoneRepo · InMemoryAnalyticsRepo"]
    end

    AppMain -.->|wires| Handlers
    AppMain -.->|wires| Services
    AppMain -.->|wires| PG
    Handlers --> Services
    Handlers --> Helper
    Services --> Domain
    Services --> Observers
    Observers --> Domain
    PG -->|implements| Domain
    MEM -->|implements| Domain
```

### 5.2 Container & VM Deployment Diagram

```mermaid
flowchart TB
    Browser["Client Browser (HTML5 + Bootstrap 5 + Vanilla JS)"] -->|HTTP :80| Frontend

    subgraph VM["Rocky Linux VM (firewalld: 22/SSH, 80/HTTP)"]
        subgraph Net["Docker Compose Network (setforge-net)"]
            Frontend["Container: frontend (Nginx :80)<br/>Static UI + Reverse Proxy /api/*"]
            Backend["Container: backend (Java 25 :8080)<br/>Env vars via .env (no hardcoded secrets)"]
            DB[("Container: db (PostgreSQL 18 :5432)<br/>Auto-init: /docker-entrypoint-initdb.d/01_setup.sql<br/>pg_isready healthcheck")]
            Vol[("Named Volume:<br/>setforge_pgdata (/var/lib/postgresql)")]

            Frontend -->|Proxy :8080| Backend
            Backend -->|JDBC PreparedStatement :5432| DB
            DB --- Vol
        end
    end
```

---

## 6. OOP Principles, SOLID & Patterns

### Applied Principles (Lessons 01 & 07 + SOLID)

- **Single Responsibility (SRP):** Separate services (`ExerciseService`, `TemplateService`, `WorkoutSessionService`, `AnalyticsService`), focused observers, and `JsonHttpHelper`.
- **Open/Closed & Liskov Substitution (OCP / LSP):** Adding a new `ProgressionStrategy`, `SessionCompletedObserver`, or `*Repository` requires creating one new class implementing the existing interface—zero edits to `WorkoutSessionService` or `ProgressionTargetObserver`. Every implementation is safely substitutable behind its interface.
- **Interface Segregation & Dependency Inversion (ISP / DIP):** Five narrow aggregate repository interfaces instead of one god-repository; `ProgressionTargetObserver` receives `Map<ProgressionType, ProgressionStrategy>` via constructor injection (wired once in `AppMain`), never instantiating strategies with `new` inside methods.
- **Composition over Inheritance:** `WorkoutSession` composes a stateless `SessionState` (`SessionStateFactory` maps DB `SessionStatus` enums back to `SessionState` instances).
- **Clean Code & DRY:** Named constants (`LINEAR_INCREMENT_KG = 2.5`, `DELOAD_FACTOR = 0.90`, `WEIGHT_ROUNDING_STEP_KG = 2.5`, `EPLEY_DIVISOR = 30`), fail-fast validation, default throwing methods on `SessionState` so terminal states (`CompletedState`, `CancelledState`) avoid duplicated error boilerplate, and zero empty `catch` blocks.

### Design Patterns Used

| Pattern        | Real Problem Solved                                                                                                                                             | Classes                                                                                                        |
| -------------- | --------------------------------------------------------------------------------------------------------------------------------------------------------------- | -------------------------------------------------------------------------------------------------------------- |
| **Strategy**   | Encapsulates interchangeable progression algorithms and eliminates nested `if/else` chains; new methodologies require 1 new class and 0 service edits (OCP).    | `ProgressionStrategy` (`LinearProgressionStrategy`, `DoubleProgressionStrategy`, `RpeDeloadStrategy`)          |
| **State**      | Enforces valid session lifecycle operations (`start`, `ensureCanModifySets`, `complete`, `cancel`) per status without duplicating status checks across methods. | `SessionState` (`PlannedState`, `InProgressState`, `CompletedState`, `CancelledState`) + `SessionStateFactory` |
| **Observer**   | Decouples session completion from independent side effects: updating template weights vs. detecting all-time 1RM PRs.                                           | `SessionCompletedObserver` (`ProgressionTargetObserver`, `MilestoneDetectionObserver`)                         |
| **Repository** | Abstracts SQL/JDBC and SQL `VIEW` queries behind interfaces so business logic runs identically on PostgreSQL and in-memory unit tests.                          | `ExerciseRepository`, `TemplateRepository`, `SessionRepository`, `MilestoneRepository`, `AnalyticsRepository`  |

### 6.1A Domain Model Class Diagram

```mermaid
classDiagram
    class Exercise {
        -int exerciseId
        -String name
        -MuscleGroup muscleGroup
        -Equipment equipment
    }

    class WorkoutTemplate {
        -int templateId
        -String name
        -ProgressionType progressionType
        -List~TemplateExercise~ exercises
    }

    class TemplateExercise {
        -int templateId
        -int exerciseId
        -int sortOrder
        -int targetSets
        -int minReps
        -int maxReps
        -BigDecimal workingWeightKg
        +updateTargetWeight(BigDecimal newWeight) void
    }

    class WorkoutSession {
        -int sessionId
        -Integer templateId
        -String sessionName
        -SessionState state
        -OffsetDateTime startedAt
        -OffsetDateTime completedAt
        -List~SetLog~ sets
        +getStatus() SessionStatus
        +start() void
        +logSet(SetLog set) void
        +ensureCanModifySets() void
        +complete() void
        +cancel() void
    }

    class SetLog {
        -int setId
        -int sessionId
        -int exerciseId
        -int setNumber
        -BigDecimal weightKg
        -int reps
        -BigDecimal rpe
        +estimateOneRepMax() BigDecimal
    }

    class SessionMilestone {
        -int milestoneId
        -int sessionId
        -int exerciseId
        -MilestoneType type
        -String message
    }

    WorkoutTemplate *-- TemplateExercise
    TemplateExercise --> Exercise
    WorkoutSession *-- SetLog
    SetLog --> Exercise
    SessionMilestone --> WorkoutSession
```

### 6.1B Observer & Progression Strategy

```mermaid
classDiagram
    class SessionCompletedObserver {
        <<interface>>
        +onSessionCompleted(WorkoutSession s) void
    }
    class ProgressionTargetObserver {
        -TemplateRepository templateRepo
        -MilestoneRepository milestoneRepo
        -Map~ProgressionType, ProgressionStrategy~ strategies
    }
    class MilestoneDetectionObserver {
        -SessionRepository sessionRepo
        -MilestoneRepository milestoneRepo
    }

    class ProgressionStrategy {
        <<interface>>
        +calculateNextWeight(TemplateExercise, List~SetLog~) BigDecimal
    }
    class LinearProgressionStrategy
    class DoubleProgressionStrategy
    class RpeDeloadStrategy

    SessionCompletedObserver <|.. ProgressionTargetObserver
    SessionCompletedObserver <|.. MilestoneDetectionObserver
    ProgressionTargetObserver --> ProgressionStrategy
    ProgressionStrategy <|.. LinearProgressionStrategy
    ProgressionStrategy <|.. DoubleProgressionStrategy
    ProgressionStrategy <|.. RpeDeloadStrategy
```

### 6.1C Session State & Analytics Interfaces

```mermaid
classDiagram
    class SessionState {
        <<interface>>
        +getStatus() SessionStatus
        +start(WorkoutSession s) void
        +ensureCanModifySets() void
        +complete(WorkoutSession s) void
        +cancel(WorkoutSession s) void
    }
    class PlannedState
    class InProgressState
    class CompletedState
    class CancelledState

    class AnalyticsService
    class AnalyticsRepository {
        <<interface>>
        +findExercisePrLeaderboard() List~ExercisePrRow~
        +findWeeklyMuscleVolume() List~WeeklyVolumeRow~
    }

    SessionState <|.. PlannedState
    SessionState <|.. InProgressState
    SessionState <|.. CompletedState
    SessionState <|.. CancelledState
    AnalyticsService --> AnalyticsRepository
```

### 6.2 State & Sequence Diagrams

```mermaid
stateDiagram-v2
    [*] --> PLANNED : create session
    PLANNED --> IN_PROGRESS : start()
    PLANNED --> CANCELLED : cancel()
    IN_PROGRESS --> IN_PROGRESS : logSet() / removeSet()
    IN_PROGRESS --> COMPLETED : complete()
    IN_PROGRESS --> CANCELLED : cancel()
    COMPLETED --> [*]
    CANCELLED --> [*]
```

```mermaid
sequenceDiagram
    autonumber
    participant Handler as SessionHandler<br/>(POST /complete)
    participant Service as WorkoutSession<br/>Service
    participant Session as WorkoutSession<br/>(State)
    participant ProgObs as Progression<br/>Observer
    participant PrObs as Milestone<br/>Observer
    participant Repo as Repositories

    Handler->>Service: completeSession(id)
    Service->>Repo: findByIdWithSets(id)
    Service->>Session: complete()
    Note over Session: 409 if not IN_PROGRESS
    Service->>Repo: save(session)
    Service->>ProgObs: onSessionCompleted(session)
    ProgObs->>Repo: updateWeight & saveMilestone
    Service->>PrObs: onSessionCompleted(session)
    PrObs->>Repo: findPrior1RM & savePR
    Service-->>Handler: 200 OK (session + milestones)
```

---

## 7. Database Schema (PostgreSQL 18 — 3NF)

- **3NF Compliance:** No calculated totals (`best_1rm`, `total_sets`, `total_volume`) are stored in tables; they are calculated dynamically by SQL `VIEW`s.
- **Data Integrity:** `set_logs` requires `rpe NOT NULL` (`1.0..10.0`) and `UNIQUE (session_id, exercise_id, set_number)`.
- **Planned SQL Views:**
  1. `v_exercise_pr_leaderboard`: Uses a `CTE` over `COMPLETED` sessions with `s.weight_kg > 0` computing `CASE WHEN s.reps = 1 THEN s.weight_kg ELSE ROUND(s.weight_kg * (1 + s.reps / 30.0), 2) END`, selects the **best set per `(session_id, exercise_id)`** via `ROW_NUMBER() OVER (PARTITION BY s.session_id, s.exercise_id ORDER BY est_1rm DESC, s.logged_at ASC) = 1`, and applies `RANK() OVER (PARTITION BY e.exercise_id ORDER BY est_1rm DESC, logged_at ASC)` so ranks `#1, #2, #3...` represent distinct workout performances rather than duplicate sets from the same session.
  2. `v_weekly_muscle_volume`: Uses CTEs for `muscle_groups` (`CHEST`, `BACK`, `LEGS`, `SHOULDERS`, `ARMS`, `CORE`) and `active_weeks` (distinct `DATE_TRUNC('week', s.logged_at)` from `COMPLETED` sessions, unioned with `DATE_TRUNC('week', CURRENT_TIMESTAMP)` so the current week is always present even on an empty database), `CROSS JOIN`s them, and `LEFT JOIN`s `COMPLETED` sets with `COUNT(set_id)` and `COALESCE(SUM(weight_kg * reps), 0)`—guaranteeing every week displays all 6 muscle groups with `0` sets/tonnage when unworked and eliminating `week_start = NULL`.

```mermaid
erDiagram
    EXERCISES ||--o{ TEMPLATE_EXERCISES : "included in"
    WORKOUT_TEMPLATES ||--o{ TEMPLATE_EXERCISES : "defines"
    WORKOUT_TEMPLATES ||--o{ WORKOUT_SESSIONS : "spawns"
    WORKOUT_SESSIONS ||--o{ SET_LOGS : "records"
    EXERCISES ||--o{ SET_LOGS : "performed in"
    WORKOUT_SESSIONS ||--o{ SESSION_MILESTONES : "triggers"
    EXERCISES ||--o{ SESSION_MILESTONES : "awarded for"

    EXERCISES {
        INT exercise_id PK
        TEXT name UK "NOT NULL"
        TEXT muscle_group "CHECK (CHEST, BACK, LEGS, SHOULDERS, ARMS, CORE)"
        TEXT equipment "CHECK (BARBELL, DUMBBELL, MACHINE, CABLE, BODYWEIGHT)"
        TIMESTAMPTZ created_at
    }

    WORKOUT_TEMPLATES {
        INT template_id PK
        TEXT name UK "NOT NULL"
        TEXT progression_type "CHECK (LINEAR, DOUBLE_PROGRESSION, RPE_DELOAD)"
        TIMESTAMPTZ created_at
    }

    TEMPLATE_EXERCISES {
        INT template_id PK, FK "ON DELETE CASCADE"
        INT exercise_id PK, FK "ON DELETE RESTRICT"
        INT sort_order "CHECK >= 1"
        INT target_sets "CHECK >= 1"
        INT min_reps "CHECK >= 1"
        INT max_reps "CHECK >= min_reps"
        NUMERIC working_weight_kg "CHECK >= 0"
    }

    WORKOUT_SESSIONS {
        INT session_id PK
        INT template_id FK "NULLABLE, ON DELETE SET NULL"
        TEXT session_name "NOT NULL"
        TEXT status "CHECK (PLANNED, IN_PROGRESS, COMPLETED, CANCELLED)"
        TIMESTAMPTZ started_at
        TIMESTAMPTZ completed_at
    }

    SET_LOGS {
        INT set_id PK
        INT session_id FK "ON DELETE CASCADE"
        INT exercise_id FK "ON DELETE RESTRICT"
        INT set_number "CHECK >= 1, UK(session_id, exercise_id, set_number)"
        NUMERIC weight_kg "CHECK >= 0"
        INT reps "CHECK >= 1"
        NUMERIC rpe "NOT NULL, CHECK 1.0..10.0"
        TIMESTAMPTZ logged_at
    }

    SESSION_MILESTONES {
        INT milestone_id PK
        INT session_id FK "ON DELETE CASCADE"
        INT exercise_id FK "ON DELETE RESTRICT"
        TEXT milestone_type "CHECK (NEW_EST_1RM_PR, TARGET_WEIGHT_UP, DELOAD_TRIGGERED)"
        TEXT message "NOT NULL"
        TIMESTAMPTZ created_at
    }
```

---

## 8. Planned REST API Endpoints

| Method               | Endpoint                          | Description                                                                                                                         |
| -------------------- | --------------------------------- | ----------------------------------------------------------------------------------------------------------------------------------- |
| `GET / POST`         | `/api/exercises`                  | List all exercises / create a new exercise                                                                                          |
| `PUT / DELETE`       | `/api/exercises/{id}`             | Edit exercise / delete exercise (`409 Conflict` if referenced in template or set — `RESTRICT`)                                      |
| `GET / POST`         | `/api/templates`                  | List templates / create a workout template with progression type & items (`400` on duplicate `exerciseId`)                          |
| `GET / PUT / DELETE` | `/api/templates/{id}`             | Inspect, replace template exercises (transactional, `400` on duplicates), or delete template (`CASCADE` items, `SET NULL` sessions) |
| `GET / POST`         | `/api/sessions`                   | List sessions / create a new session in `PLANNED` status                                                                            |
| `GET`                | `/api/sessions/{id}`              | Get session details, `templateTargets` (if linked), ordered `sets`, and associated `milestones`                                     |
| `POST`               | `/api/sessions/{id}/start`        | Transition `PLANNED → IN_PROGRESS`                                                                                                  |
| `POST`               | `/api/sessions/{id}/cancel`       | Transition `PLANNED` or `IN_PROGRESS → CANCELLED`                                                                                   |
| `POST`               | `/api/sessions/{id}/sets`         | Log a set (`weightKg`, `reps`, `rpe`; backend assigns `setNumber`) — `IN_PROGRESS` only                                             |
| `DELETE`             | `/api/sessions/{id}/sets/{setId}` | Delete a mistyped set belonging to `{id}` (`404` if mismatched) — `IN_PROGRESS` only                                                |
| `POST`               | `/api/sessions/{id}/complete`     | Complete session (`COMPLETED`), notify observers, return session + newly generated milestones                                       |
| `GET`                | `/api/analytics/prs`              | Return Estimated 1RM PR leaderboard via `AnalyticsService` (`v_exercise_pr_leaderboard`)                                            |
| `GET`                | `/api/analytics/volume`           | Return weekly muscle-group volume via `AnalyticsService` (`v_weekly_muscle_volume`)                                                 |

---

## 9. Testing Strategy, Build Setup, Documentation & Defence Readiness

### Unit Testing (`JUnit 5` + `InMemory*Repository`)

Business logic runs anywhere without Docker or PostgreSQL via one command:

- `completeSession_linearTargetMet_increasesWorkingWeightAndCreatesMilestone()`
- `completeSession_linearWithMissedSetsOrHighRpe_keepsWeightUnchanged()`
- `completeSession_doubleProgressionPartialMaxReps_keepsWeightFixed()`
- `completeSession_rpeDeloadBands_increasesAtLowRpeHoldsAtMidDeloadsAndRoundsAtHighRpe()`
- `completeSession_skippedTemplateExerciseWithZeroSets_leavesWeightUnchangedAndNoDeloadMilestone()`
- `completeSession_zeroKgBodyweightOrMinimumPlateDeload_skipsPrAndNoOpDeloadMilestone()`
- `logOrDeleteSet_whenSessionCompletedOrCancelled_throwsInvalidSessionStateException()`
- `logSet_withNegativeWeightOrOutOfRangeRpe_throwsIllegalArgumentException()`
- `deleteSet_belongingToDifferentSession_throwsNotFoundException()`
- `updateTemplate_withDuplicateExerciseId_throwsIllegalArgumentException()`
- `completeSession_multipleBeatingSetsInSameSession_createsSingleBestPrMilestone()`
- `completeSession_outOfOrderSessionIds_comparesAgainstCompletedSessionsExcludingCurrent()`
- `deleteExercise_whenReferencedInTemplateOrSet_throwsConflictException()`

### Quick Start Commands (Fresh Clone)

- **Run unit tests (no database required):**
  ```bash
  mvn test
  ```
- **Run full application with PostgreSQL + Nginx (auto-initializes schema from `db/setup.sql`):**
  ```bash
  cp .env.example .env && docker compose up --build
  ```
- **Rocky Linux VM Firewall (ВОТ):**
  - Open only `22/tcp` (SSH) and `80/tcp` (HTTP via Nginx) in `firewalld`; PostgreSQL `:5432` and backend `:8080` stay isolated inside `setforge-net`.

### Repository Hygiene, `README.md` & Git Workflow

- `.gitignore` excludes `.env`, `target/`, `.idea/`, `*.iml`, `.vscode/`, and `.DS_Store`. `.env.example` provides non-secret local defaults; no DB passwords are committed in `docker-compose.yml` or Java code.
- `README.md` includes: project overview, exact build/run/test commands (including Rocky Linux deployment verification), both architecture diagrams (Layer Diagram + Deployment Diagram), and for every design pattern its **problem, pattern name, why it fits, and exact package/class location**.
- Commits follow incremental layer/feature steps (`docs:`, `feat(db):`, `feat(domain):`, `feat(service):`, `feat(web):`, `test:`).

### Chosen vs. Rejected Decisions

| Decision              | Chosen                                                                                          | Rejected & Why                                                                                                                                     |
| --------------------- | ----------------------------------------------------------------------------------------------- | -------------------------------------------------------------------------------------------------------------------------------------------------- |
| **Database Access**   | Repository interfaces (`Exercise`, `Template`, `Session`, `Milestone`, `Analytics`) + raw JDBC  | Direct SQL in handlers/services breaks layering and makes offline unit tests impossible.                                                           |
| **Analytics & Stats** | PostgreSQL `VIEW`s (`CTE`, `ROW_NUMBER()`, `RANK()`, `CROSS JOIN`) behind `AnalyticsRepository` | Duplicating `best_1rm` or `total_volume` columns breaks 3NF and causes update anomalies.                                                           |
| **Extensibility**     | Constructor-injected `Map<ProgressionType, ProgressionStrategy>` + `State` + `Observer`         | `new Strategy()` inside observers or giant `if/else` managers violates OCP & DI.                                                                   |
| **Web Stack**         | Plain Java 25 `HttpServer` + instantiable `JsonHttpHelper` + Vanilla JS                         | Heavy frameworks hide wiring; raw `HttpExchange` without a shared helper duplicates error handling, while static utility classes hurt testability. |

### "What If?" Requirement Change Readiness (Defence Prep)

- **What if we add a 4th progression method (e.g., Wave Loading / Percentage)?**  
  Add one enum value in `ProgressionType` and one new class implementing `ProgressionStrategy`, then register it in `AppMain`. `WorkoutSessionService` and `ProgressionTargetObserver` require **0 edits** (OCP).
- **What if we replace PostgreSQL with SQLite or JSON file storage?**  
  Implement the 5 `*Repository` interfaces in a new `data.sqlite` or `data.json` package and swap the constructors in `AppMain`. Zero changes in `web/`, `service/`, or `domain/`.
- **What if user accounts are added later?**  
  Add a `users` table and `user_id` FK on `exercises`, `workout_templates`, and `workout_sessions`, plus an auth filter/handler in `web/`. All progression math, session state transitions, and observers remain untouched.
